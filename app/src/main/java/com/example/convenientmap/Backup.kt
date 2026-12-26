package com.example.convenientmap

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object Backup {
    private val header = "TRIPBELL1".toByteArray()
    private const val LIMIT = 8 * 1024 * 1024

    private fun cipher(mode: Int, password: String, salt: ByteArray, iv: ByteArray): Cipher {
        val spec = PBEKeySpec(password.toCharArray(), salt, 600_000, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            updateAAD(header)
            key.fill(0)
        }
    }

    private fun encode(item: Itinerary): JSONObject {
        val trip = item.trip
        val plans = JSONArray()
        for (plan in item.plans) {
            val event = plan.event
            val reminders = JSONArray()
            for (r in plan.reminders) {
                reminders.put(JSONObject().put("id", r.id).put("important", r.important)
                    .put("lead", r.minutesBefore).put("time", r.fixedTime))
            }
            plans.put(JSONObject().put("id", event.id).put("kind", event.kind.name)
                .put("title", event.title).put("start", event.start).put("end", event.end)
                .put("address", event.address).put("link", event.link).put("from", event.fromStation)
                .put("to", event.toStation).put("notes", event.notes).put("ticket", event.ticketId)
                .put("completed", event.completed).put("reminders", reminders))
        }
        return JSONObject().put("id", trip.id).put("title", trip.title).put("city", trip.city)
            .put("start", trip.start).put("end", trip.end).put("plans", plans)
    }

    private fun decode(data: JSONObject, ids: MutableSet<String>): Itinerary {
        fun JSONObject.id() = getString("id").also { require(it.isNotBlank() && ids.add(it)) }
        val trip = Trip(data.id(), data.getString("title"), data.getString("city"),
            data.getLong("start"), data.getLong("end"))
        require(trip.start <= trip.end && trip.title.isNotBlank())
        require(trip.firstDay.year in 1..9999 && trip.lastDay.year in 1..9999)
        val plans = data.getJSONArray("plans")
        val items = List(plans.length()) { index ->
            val row = plans.getJSONObject(index)
            val event = Event(row.id(), trip.id, Kind.valueOf(row.getString("kind")),
                row.getString("title"), row.getLong("start"), if (row.has("end")) row.getLong("end") else null,
                row.getString("address"), row.getString("link"), row.getString("from"), row.getString("to"),
                row.getString("notes"), if (row.has("ticket")) row.getString("ticket") else null,
                row.getBoolean("completed"))
            require(event.title.isNotBlank() && (event.end == null || event.end > event.start))
            require(event.endDay <= trip.lastDay && (event.day >= trip.firstDay || event.kind == Kind.TICKET))
            require(event.link.isEmpty() || Uri.parse(event.link).let {
                it.scheme in listOf("http", "https") && !it.host.isNullOrBlank()
            })
            val reminders = row.getJSONArray("reminders")
            Plan(event, List(reminders.length()) { position ->
                val r = reminders.getJSONObject(position)
                require(r.has("lead") != r.has("time"))
                Reminder(r.id(), event.id, r.getBoolean("important"),
                    if (r.has("lead")) r.getInt("lead").also { require(it in 0..1440) } else null,
                    if (r.has("time")) r.getLong("time") else null)
            })
        }
        val tickets = items.filter { it.event.kind == Kind.TICKET }.map { it.event.id }
        require(items.all { it.event.ticketId == null || it.event.ticketId in tickets })
        return Itinerary(trip, items)
    }

    fun write(context: Context, uri: Uri, password: String, items: List<Itinerary>) {
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val content = JSONArray(items.map(::encode)).toString().toByteArray()
        require(content.size + 64 <= LIMIT)
        val encrypted = cipher(Cipher.ENCRYPT_MODE, password, salt, iv).doFinal(content)
        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use {
            it.write(header)
            it.write(salt)
            it.write(iv)
            it.write(encrypted)
        }
    }

    fun read(context: Context, uri: Uri, password: String): List<Itinerary> {
        val data = requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
            val bytes = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(bytes.size() + count <= LIMIT)
                bytes.write(buffer, 0, count)
            }
            bytes.toByteArray()
        }
        val offset = header.size
        require(data.size >= offset + 44 && data.copyOfRange(0, offset).contentEquals(header))
        val decryptor = cipher(Cipher.DECRYPT_MODE, password, data.copyOfRange(offset, offset + 16),
            data.copyOfRange(offset + 16, offset + 28))
        val content = decryptor.doFinal(data, offset + 28, data.size - offset - 28)
        val rows = JSONArray(content.decodeToString())
        val ids = mutableSetOf<String>()
        return List(rows.length()) { decode(rows.getJSONObject(it), ids) }
    }
}

@Composable
fun PasswordPage(model: TravelViewModel, page: Page.Backup) {
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val input = KeyboardOptions(keyboardType = KeyboardType.Password)
    Heading(if (page.exporting) R.string.export_file else R.string.import_file)
    if (page.exporting) Text(stringResource(R.string.password_hint), color = Muted)
    OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.password)) }, singleLine = true,
        keyboardOptions = input, visualTransformation = PasswordVisualTransformation())
    if (page.exporting) {
        OutlinedTextField(confirm, { confirm = it }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.confirm_password)) }, singleLine = true,
            keyboardOptions = input, visualTransformation = PasswordVisualTransformation())
        if (confirm.isNotEmpty() && confirm != password) Text(stringResource(R.string.password_error), color = Orange)
    }
    Primary(if (page.exporting) R.string.export_file else R.string.preview,
        enabled = !model.busy && password.length >= 8 && (!page.exporting || confirm == password)) {
        val key = password
        if (page.exporting) {
            val items = model.trips
            model.work(R.string.file_error, { Backup.write(model.context, page.uri, key, items) }) {
                model.back()
                model.message = R.string.exported
            }
        } else {
            var items = emptyList<Itinerary>()
            model.work(R.string.backup_error, { items = Backup.read(model.context, page.uri, key) }) {
                model.back()
                model.push(Page.Import(items))
            }
        }
    }
}

@Composable
fun SchedulePreview(item: Itinerary) {
    val context = LocalContext.current
    val future = item.plans.flatMap { it.alarms() }.filter { it.time > System.currentTimeMillis() }
    Text(pluralStringResource(R.plurals.future_count, future.size, future.size), color = Green)
    for (alarm in future.sortedBy { it.time }) {
        val title = item.plans.first { it.event.id == alarm.event }.event.title
        Text("${context.dateLabel(dateTime(alarm.time).toLocalDate())} ${context.timeLabel(alarm.time)} · $title", color = Muted)
    }
}

@Composable
fun ImportPage(model: TravelViewModel, items: List<Itinerary>) {
    val context = LocalContext.current
    val choices = remember { mutableStateMapOf<String, Int>() }
    val import = mutableListOf<Itinerary>()
    for (item in items) {
        val trip = item.trip
        val old = model.trips.firstOrNull { it.trip.id == trip.id }
        val action = choices[trip.id] ?: if (old == null) R.string.new_item else R.string.skip
        Panel {
            Text(trip.title, style = MaterialTheme.typography.titleLarge)
            Text("${context.dateLabel(trip.firstDay)} – ${context.dateLabel(trip.lastDay)}")
            if (old == null) Heading(R.string.new_item)
            else {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (option in listOf(R.string.skip, R.string.replace, R.string.keep_copy)) {
                        FilterChip(action == option, { choices[trip.id] = option }, { Text(stringResource(option)) })
                    }
                }
                if (action == R.string.replace) {
                    val count = old.plans.flatMap { it.alarms() }.count { it.time > System.currentTimeMillis() }
                    Text(pluralStringResource(R.plurals.will_remove, count, count), color = Orange)
                }
            }
            if (action != R.string.skip) {
                SchedulePreview(item)
                import.add(if (action == R.string.keep_copy) item.copyTo(trip.firstDay, trip.title) else item)
            }
        }
    }
    Primary(R.string.import_action, enabled = import.isNotEmpty() && !model.busy) { model.import(import) }
}
