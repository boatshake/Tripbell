package com.example.convenientmap

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.UserManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

private const val IMPORTANT = "alarm"
private const val REGULAR = "reminder"
private const val FIRE = "fire"
private const val STOP = "stop"
private const val SNOOZE = "snooze"
private const val RING_ID = 11
private const val NOTICE_ID = 12
private const val MISSED_ID = 13
const val OPEN_REMINDERS = "open_reminders"

fun Context.preferences() = createDeviceProtectedStorageContext()
    .getSharedPreferences("travel", Context.MODE_PRIVATE)

fun Context.localized(): Context {
    val config = Configuration(resources.configuration)
    config.setLocale(Locale.forLanguageTag(preferences().getString("lang", "en") ?: "en"))
    return createConfigurationContext(config)
}

data class Scheduled(
    val event: String, val id: String, val time: Long, val important: Boolean,
    val due: Long = time, val state: String = "pending"
)

data class Access(val exact: Boolean, val regular: Boolean, val alarm: Boolean, val fallback: Boolean) {
    fun allows(important: Boolean) = if (exact && important) alarm else regular && (exact || fallback)
}

object Alarms {
    private var active = false

    fun createChannels(context: Context) {
        val local = context.localized()
        val notifications = local.getSystemService(NotificationManager::class.java)
        val alarm = NotificationChannel(IMPORTANT, local.getString(R.string.alarm_channel),
            NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) }
        val regular = NotificationChannel(REGULAR, local.getString(R.string.notice_channel),
            NotificationManager.IMPORTANCE_HIGH)
        notifications.createNotificationChannels(listOf(alarm, regular))
    }

    @Synchronized
    fun access(context: Context): Access {
        val notifications = context.getSystemService(NotificationManager::class.java)
        if (notifications.getNotificationChannel(IMPORTANT) == null) createChannels(context)
        fun enabled(channel: String) = notifications.areNotificationsEnabled() &&
            (notifications.getNotificationChannel(channel)?.importance ?: 0) > NotificationManager.IMPORTANCE_NONE
        val exact = Build.VERSION.SDK_INT < 31 ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        return Access(exact, enabled(REGULAR), enabled(IMPORTANT),
            context.preferences().getBoolean("fallback", false))
    }

    // Device-protected storage contains only identifiers, trigger times and delivery state.
    @Synchronized
    fun read(context: Context): List<Scheduled> {
        val data = JSONArray(context.preferences().getString("alarms", "[]"))
        return List(data.length()) { index ->
            val row = data.getJSONObject(index)
            Scheduled(row.getString("event"), row.getString("id"), row.getLong("time"),
                row.getBoolean("important"), row.getLong("due"), row.getString("state"))
        }
    }

    private fun save(context: Context, list: List<Scheduled>) {
        val data = JSONArray()
        list.forEach { item ->
            data.put(JSONObject().put("event", item.event).put("id", item.id)
                .put("time", item.time).put("important", item.important)
                .put("due", item.due).put("state", item.state))
        }
        check(context.preferences().edit().putString("alarms", data.toString()).commit())
    }

    private fun action(context: Context, name: String, code: Int = 0): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).setAction(name)
        return PendingIntent.getBroadcast(context, code, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun show(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).setAction(OPEN_REMINDERS)
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun schedule(context: Context, list: List<Scheduled>) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val allowed = access(context)
        val pending = list.filter { it.state == "pending" && allowed.allows(it.important) }
        for (important in listOf(false, true)) {
            val intent = action(context, FIRE, if (important) 1 else 0)
            val next = pending.filter { (it.important && allowed.exact) == important }.minOfOrNull { it.due }
            if (next == null) {
                manager.cancel(intent)
                continue
            }
            try {
                when {
                    important -> manager.setAlarmClock(AlarmManager.AlarmClockInfo(next, show(context)), intent)
                    allowed.exact -> manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
                    else -> manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
                }
            } catch (_: SecurityException) {
                // The user can revoke exact alarm access while this is being scheduled.
                manager.cancel(intent)
            }
        }
    }

    @Synchronized
    fun sync(context: Context, planned: List<Scheduled>) {
        val next = reconcile(read(context), planned, System.currentTimeMillis())
        save(context, next)
        schedule(context, next)
        val notifications = context.getSystemService(NotificationManager::class.java)
        if (next.none { it.state == "notice" }) notifications.cancel(NOTICE_ID)
        if (next.none { it.state == "missed" }) notifications.cancel(MISSED_ID)
        if (active) {
            if (next.none { it.state == "ringing" }) finish(context, false)
            else update(context, next)
        }
    }

    @Synchronized
    fun test(context: Context) {
        val test = Scheduled("test", "test", System.currentTimeMillis() + 10_000, true)
        val list = read(context).filterNot { it.event == "test" } + test
        save(context, list)
        schedule(context, list)
    }

    @Synchronized
    fun restore(context: Context) {
        val now = System.currentTimeMillis()
        val list = restorePending(read(context), now, active)
        save(context, list)
        schedule(context, list)
        val missed = list.count { it.state == "missed" }
        if (missed > 0 && access(context).regular && list.any { it.state == "missed" && it.due <= now }) {
            val notification = message(context, REGULAR, R.string.missed, missed).build()
            val notifications = context.getSystemService(NotificationManager::class.java)
            if (notifications.activeNotifications.none { it.id == MISSED_ID }) notifications.notify(MISSED_ID, notification)
        }
    }

    @Synchronized
    fun clear(context: Context, state: String) {
        save(context, read(context).map { if (it.state == state) it.copy(state = "done") else it })
        context.getSystemService(NotificationManager::class.java)
            .cancel(if (state == "missed") MISSED_ID else NOTICE_ID)
    }

    @Synchronized
    fun fire(context: Context) {
        val now = System.currentTimeMillis()
        val rights = access(context)
        val list = read(context)
        val due = list.filter { it.state == "pending" && it.due <= now && rights.allows(it.important) }
        val ring = active || (rights.exact && due.any { it.important })
        val next = deliver(list, due, ring)
        save(context, next)
        schedule(context, next)
        if (due.isEmpty()) return
        if (ring) {
            if (active) update(context, next)
            else {
                active = true
                try {
                    context.startForegroundService(Intent(context, RingService::class.java))
                } catch (_: IllegalStateException) {
                    active = false
                    restore(context)
                }
            }
        } else {
            val notification = message(context, REGULAR, R.string.notice_title,
                next.count { it.state == "notice" }).build()
            context.getSystemService(NotificationManager::class.java).notify(NOTICE_ID, notification)
        }
    }

    private fun message(context: Context, channel: String, title: Int, count: Int): Notification.Builder {
        val local = context.localized()
        return Notification.Builder(local, channel).setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(local.getString(title)).setContentText(
                local.resources.getQuantityString(R.plurals.alarm_count, count, count))
            .setContentIntent(show(context)).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PUBLIC)
    }

    @Synchronized
    fun ringing(context: Context): Notification {
        val local = context.localized()
        val list = read(context).filter { it.state == "ringing" }
        val title = if (list.any { it.event == "test" }) R.string.test_alarm else R.string.alarm_title
        return message(context, IMPORTANT, title, list.size)
            .setCategory(Notification.CATEGORY_ALARM).setOngoing(true).setAutoCancel(false)
            .addAction(Notification.Action.Builder(null, local.getString(R.string.stop), action(context, STOP)).build())
            .addAction(Notification.Action.Builder(null, local.getString(R.string.snooze), action(context, SNOOZE)).build())
            .build()
    }

    private fun update(context: Context, list: List<Scheduled>) {
        if (list.any { it.state == "ringing" }) {
            context.getSystemService(NotificationManager::class.java).notify(RING_ID, ringing(context))
        }
    }

    @Synchronized
    fun finish(context: Context, snooze: Boolean) {
        val minutes = context.preferences().getInt("snooze", 5)
        val time = System.currentTimeMillis() + minutes * 60_000L
        val list = stopGroup(read(context), if (snooze) time else null)
        active = false
        save(context, list)
        context.stopService(Intent(context, RingService::class.java))
        schedule(context, list)
    }
}

internal fun reconcile(old: List<Scheduled>, planned: List<Scheduled>, now: Long): List<Scheduled> {
    val previous = old.associateBy { it.id }
    return planned.mapNotNull { item ->
        val existing = previous[item.id]
        when {
            existing?.time == item.time -> existing.copy(important = item.important)
            item.time > now -> item
            else -> null
        }
    } + old.filter { it.event == "test" && it.state in listOf("ringing", "pending") }
}

internal fun restorePending(items: List<Scheduled>, now: Long, ringing: Boolean) = items.map {
    if ((it.state == "pending" && it.due <= now) || (it.state == "ringing" && !ringing))
        it.copy(state = "missed") else it
}

internal fun deliver(items: List<Scheduled>, due: List<Scheduled>, ring: Boolean): List<Scheduled> {
    val ids = due.mapTo(HashSet()) { it.id }
    return items.map { if (it.id in ids) it.copy(state = if (ring) "ringing" else "notice") else it }
}

internal fun stopGroup(items: List<Scheduled>, snoozeUntil: Long?) = items.map {
    when {
        it.state != "ringing" -> it
        snoozeUntil != null -> it.copy(due = snoozeUntil, state = "pending")
        it.event == "test" -> it.copy(state = "done")
        else -> it.copy(state = "stopped")
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            FIRE -> Alarms.fire(context)
            STOP -> Alarms.finish(context, false)
            SNOOZE -> Alarms.finish(context, true)
            else -> Alarms.restore(context)
        }
    }
}

class RingService : Service() {
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private val handler = Handler(Looper.getMainLooper())
    private val pulse = object : Runnable {
        override fun run() {
            val generator = tone ?: return
            generator.startTone(ToneGenerator.TONE_PROP_BEEP, 450)
            handler.postDelayed(this, 1000L)
        }
    }

    // Before the first unlock the user's ringtone file can be inaccessible.
    private fun fallback() {
        player?.release()
        player = null
        if (tone == null) {
            tone = ToneGenerator(AudioManager.STREAM_ALARM, 100)
            pulse.run()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(RING_ID, Alarms.ringing(this))
        if (Alarms.read(this).none { it.state == "ringing" }) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (player == null && tone == null) {
            if (!getSystemService(UserManager::class.java).isUserUnlocked) {
                fallback()
                return START_NOT_STICKY
            }
            val sound = MediaPlayer()
            player = sound
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            try {
                sound.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                sound.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
                sound.setDataSource(this, uri)
                sound.isLooping = true
                sound.setOnErrorListener { failed, _, _ ->
                    if (player === failed) fallback()
                    true
                }
                sound.setOnPreparedListener { if (player === it) it.start() }
                sound.prepareAsync()
            } catch (_: java.io.IOException) {
                fallback()
            } catch (_: SecurityException) {
                fallback()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(pulse)
        tone?.release()
        tone = null
        player?.release()
        player = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
