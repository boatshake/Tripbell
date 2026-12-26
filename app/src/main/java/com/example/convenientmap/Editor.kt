package com.example.convenientmap

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId

fun chooseDate(context: Context, day: LocalDate, min: LocalDate? = null, max: LocalDate? = null,
    selected: (LocalDate) -> Unit) {
    val picker = DatePickerDialog(context, { _, year, month, date ->
        selected(LocalDate.of(year, month + 1, date))
    }, day.year, day.monthValue - 1, day.dayOfMonth)
    min?.let { picker.datePicker.minDate = it.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }
    max?.let { picker.datePicker.maxDate = it.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }
    picker.show()
}

@Composable
fun Field(value: String, label: Int, multiline: Boolean = false, url: Boolean = false, update: (String) -> Unit) {
    OutlinedTextField(value, update, Modifier.fillMaxWidth(), label = { Text(stringResource(label)) },
        singleLine = !multiline, minLines = if (multiline) 2 else 1,
        keyboardOptions = KeyboardOptions(keyboardType = if (url) KeyboardType.Uri else KeyboardType.Text))
}

@Composable
fun DateField(label: Int, day: LocalDate, update: (LocalDate) -> Unit) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        OutlinedButton(onClick = { chooseDate(context, day, selected = update) }) { Text(context.dateLabel(day)) }
    }
}

@Composable
fun TimeField(label: Int, time: Long, update: (Long) -> Unit) {
    val context = LocalContext.current
    val date = dateTime(time)
    Text(stringResource(label), fontWeight = FontWeight.Medium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = {
            chooseDate(context, date.toLocalDate()) { update(timestamp(it.atTime(date.toLocalTime()))) }
        }) { Text(context.dateLabel(date.toLocalDate())) }
        OutlinedButton(onClick = {
            TimePickerDialog(context, { _, hour, minute ->
                update(timestamp(date.toLocalDate().atTime(hour, minute)))
            }, date.hour, date.minute, context.preferences().getBoolean("clock24", false)).show()
        }) { Text(context.timeLabel(time)) }
    }
    if (differentZone()) Text(context.localLabel(time), color = Muted)
}

@Composable
fun EditTrip(model: TravelViewModel, page: Page.TripEditor) {
    val original = page.original
    val old = original?.trip
    var title by remember { mutableStateOf(old?.title.orEmpty()) }
    var city by remember { mutableStateOf(old?.city.orEmpty()) }
    var start by remember { mutableStateOf(if (page.copy) today() else old?.firstDay ?: today()) }
    var end by remember { mutableStateOf(start.plusDays(old?.let { it.end - it.start } ?: 2)) }
    Field(title, R.string.travel_name) { title = it }
    Field(city, R.string.city) { city = it }
    Panel {
        DateField(R.string.start_date, start) {
            if (page.copy || it > end) end = it.plusDays(end.toEpochDay() - start.toEpochDay())
            start = it
        }
        if (page.copy) Text(stringResource(R.string.copy_info), color = Muted)
        else DateField(R.string.end_date, end) { end = it }
    }
    val invalid = end < start
    val outside = !page.copy && original?.plans?.any { it.event.endDay > end ||
        (it.event.day < start && it.event.kind != Kind.TICKET) } == true
    if (invalid || outside) Text(stringResource(if (invalid) R.string.date_error else R.string.trip_dates), color = Orange)
    if (page.copy && original != null) {
        SchedulePreview(original.copyTo(start, title))
    }
    Primary(if (page.copy) R.string.copy_confirm else R.string.save,
        enabled = title.isNotBlank() && !invalid && !outside && !model.busy) {
        if (page.copy && original != null) model.saveTrip(original.copyTo(start, title.trim()))
        else {
            val trip = Trip(id = old?.id ?: uid(), title = title.trim(), city = city.trim(),
                start = start.toEpochDay(), end = end.toEpochDay())
            model.saveTrip(Itinerary(trip, original?.plans.orEmpty()))
        }
    }
}

@Composable
fun EditPlan(model: TravelViewModel, page: Page.Editor) {
    val trip = model.current ?: return
    val initial = page.initial.event
    var event by remember { mutableStateOf(initial) }
    val reminders = remember { page.initial.reminders.toMutableStateList() }
    val kind = event.kind
    val now = System.currentTimeMillis()
    val validUrl = event.link.isBlank() || Uri.parse(event.link.trim()).let {
        it.scheme in listOf("https", "http") && !it.host.isNullOrBlank()
    }
    val badTime = event.end?.let { it <= event.start } == true
    val outside = event.endDay > trip.trip.lastDay || (event.day < trip.trip.firstDay && kind != Kind.TICKET)
    val conflict = trip.plans.firstOrNull { event.conflicts(it.event) }
    val duplicate = reminders.map { it.time(event.start) }.distinct().size != reminders.size
    val expired = reminders.any { it.time(event.start) <= now && event.start > now &&
        (page.creating || it !in page.initial.reminders || event.start != initial.start) }
    Heading(kind.label)
    Field(event.title, when (kind) {
        Kind.HOTEL -> R.string.hotel_name
        Kind.TICKET, Kind.VISIT -> R.string.venue
        else -> R.string.name
    }) { event = event.copy(title = it) }
    when (kind) {
        Kind.HOTEL -> Field(event.address, R.string.address, true) { event = event.copy(address = it) }
        Kind.TICKET -> Field(event.link, R.string.link, url = true) { event = event.copy(link = it) }
        Kind.TRAIN -> {
            Field(event.fromStation, R.string.from_station) { event = event.copy(fromStation = it) }
            Field(event.toStation, R.string.to_station) { event = event.copy(toStation = it) }
        }
        else -> Unit
    }
    if (!validUrl) Text(stringResource(R.string.link_error), color = Orange)
    Panel {
        Text(stringResource(R.string.beijing), color = Green, fontWeight = FontWeight.Bold)
        TimeField(when (kind) {
            Kind.HOTEL -> R.string.arrival
            Kind.TICKET -> R.string.purchase
            Kind.TRAIN -> R.string.departure
            else -> R.string.starts
        }, event.start) {
            val end = event.end?.let { old -> old + it - event.start }
            event = event.copy(start = it, end = end)
        }
        if (kind == Kind.TRAIN || kind == Kind.VISIT) {
            val end = event.end
            if (end != null) {
                TimeField(R.string.ends, end) { event = event.copy(end = it) }
                TextButton(onClick = { event = event.copy(end = null) }) { Text(stringResource(R.string.remove)) }
            } else TextButton(onClick = { event = event.copy(end = event.start + 3600_000L) }) {
                Text(stringResource(R.string.end_optional))
            }
        }
        if (badTime) Text(stringResource(R.string.time_error), color = Orange)
        if (outside) Text(stringResource(R.string.outside), color = Orange)
        if (conflict != null) Text(stringResource(R.string.conflict, conflict.event.title), color = Orange)
    }
    Heading(R.string.reminders)
    if (event.start != initial.start && reminders.any { it.fixedTime != null })
        Text(stringResource(R.string.check_fixed), color = Orange)
    for (index in reminders.indices) {
        val reminder = reminders[index]
        key(reminder.id) {
            ReminderEditor(reminder, event.start, { reminders[index] = it }, { reminders.removeAt(index) })
        }
    }
    OutlinedButton(onClick = {
        val lead = listOf(0, 5, 15, 30, 60, 1440).firstOrNull { minutes ->
            reminders.none { it.minutesBefore == minutes } && event.start - minutes * 60_000L > now
        }
        reminders.add(Reminder(eventId = event.id, important = kind.alarm, minutesBefore = lead,
            fixedTime = if (lead == null) event.start + 60_000L else null))
    }) {
        Icon(Icons.Default.Add, null)
        Text(stringResource(R.string.add_reminder))
    }
    if (duplicate) Text(stringResource(R.string.duplicate), color = Orange)
    if (expired) Text(stringResource(R.string.past_due), color = Orange)
    if (event.start <= now && reminders.isNotEmpty() && !event.completed)
        Text(stringResource(R.string.past_plan), color = Orange)
    if (reminders.isNotEmpty()) AccessPanel(model)
    Field(event.notes, R.string.notes, true) { event = event.copy(notes = it) }
    Primary(if (conflict != null) R.string.save_anyway else R.string.save,
        enabled = event.title.isNotBlank() && !badTime && !outside && !duplicate && !expired && validUrl && !model.busy) {
        model.savePlan(Plan(event.copy(title = event.title.trim(), link = event.link.trim()), reminders.toList()))
    }
}

@Composable
fun ReminderEditor(reminder: Reminder, start: Long, update: (Reminder) -> Unit, remove: () -> Unit) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val lead = reminder.minutesBefore
    val time = reminder.time(start)
    fun label(minutes: Int?) = when (minutes) {
        null -> context.getString(R.string.fixed)
        0 -> context.getString(R.string.at_time)
        60 -> context.getString(R.string.hour_before)
        1440 -> context.getString(R.string.day_before)
        else -> context.getString(R.string.before, minutes)
    }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                OutlinedButton(onClick = { expanded = true }) { Text(label(lead)) }
                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                    for (value in listOf(0, 5, 10, 15, 30, 60, 1440, null)) {
                        DropdownMenuItem(text = { Text(label(value)) }, onClick = {
                            expanded = false
                            update(reminder.copy(minutesBefore = value, fixedTime = if (value == null) time else null))
                        })
                    }
                }
            }
            IconButton(onClick = remove) { Icon(Icons.Default.Close, stringResource(R.string.remove)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (alarm in listOf(false, true)) {
                FilterChip(alarm == reminder.important, { update(reminder.copy(important = alarm)) },
                    { Text(stringResource(if (alarm) R.string.alarm else R.string.notice)) })
            }
        }
        if (lead == null) TimeField(R.string.new_reminder, time) { update(reminder.copy(fixedTime = it)) }
        else {
            Text("${context.dateLabel(dateTime(time).toLocalDate())} · ${context.timeLabel(time)}", color = Muted)
            if (differentZone()) Text(context.localLabel(time), color = Muted)
        }
    }
}
