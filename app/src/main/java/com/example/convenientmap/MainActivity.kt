package com.example.convenientmap

import android.Manifest
import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val model by viewModels<TravelViewModel>()
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { model.refresh() }
    private val fileWriter = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        it?.let { model.push(Page.Backup(it, true)) }
    }
    private val fileReader = registerForActivityResult(ActivityResultContracts.OpenDocument()) {
        it?.let { model.push(Page.Backup(it, false)) }
    }

    override fun attachBaseContext(base: Context) {
        if (Build.VERSION.SDK_INT >= 33) {
            val tag = base.getSystemService(LocaleManager::class.java).applicationLocales[0]?.language
            if (tag != null) base.preferences().edit().putString("lang", if (tag == "zh") "zh-CN" else "en").apply()
        }
        super.attachBaseContext(base.localized())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Alarms.createChannels(this)
        if (savedInstanceState == null && intent.action == OPEN_REMINDERS) model.push(Page.Inbox)
        setContent { TravelApp(model) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == OPEN_REMINDERS && model.page != Page.Inbox) model.push(Page.Inbox)
    }

    override fun onResume() {
        super.onResume()
        model.refresh()
    }

    fun switchLanguage() {
        val locale = if (preferences().getString("lang", "en") == "en") "zh-CN" else "en"
        preferences().edit().putString("lang", locale).apply()
        if (Build.VERSION.SDK_INT >= 33) {
            getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(locale)
        }
        recreate()
    }

    fun enableNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    fun exactAccess() {
        if (Build.VERSION.SDK_INT >= 31) {
            startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
        }
    }

    fun export() = fileWriter.launch("Tripbell-${today()}.trip")
    fun importFile() = fileReader.launch(arrayOf("*/*"))
}

val Ink = Color(0xFF163B39)
val Green = Color(0xFF145E54)
val Mist = Color(0xFFE7F2EC)
val Cream = Color(0xFFF7F7F1)
val Orange = Color(0xFFB34820)
val Muted = Color(0xFF526967)
val Rounded = RoundedCornerShape(20.dp)

private val colors = lightColorScheme(primary = Green, onPrimary = Color.White, secondary = Orange,
    background = Cream, onBackground = Ink, surface = Color.White, onSurface = Ink,
    surfaceVariant = Mist, onSurfaceVariant = Muted, outline = Color(0xFF849A95),
    primaryContainer = Mist, onPrimaryContainer = Ink)

@Composable
fun TravelApp(model: TravelViewModel) {
    val activity = LocalActivity.current as MainActivity
    val page = model.page
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(model) {
        activity.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                model.refresh()
                delay(1000)
            }
        }
    }
    BackHandler(page != null || model.busy) { model.back() }
    MaterialTheme(colorScheme = colors) {
        Column(Modifier.fillMaxSize().background(Cream).safeDrawingPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (page != null) {
                    IconButton(onClick = model::back) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                }
                val title = when (page) {
                    null -> R.string.app_name
                    Page.Choose -> R.string.choose
                    Page.Settings -> R.string.settings
                    Page.ListTrips -> R.string.trips
                    Page.Inbox -> R.string.alarm_details
                    is Page.Editor -> if (page.creating) R.string.add else R.string.edit
                    is Page.TripEditor -> when {
                        page.copy -> R.string.copy
                        page.original != null -> R.string.edit_trip
                        else -> R.string.new_trip
                    }
                    is Page.Details -> R.string.trip_details
                    is Page.Address -> R.string.driver
                    is Page.Backup -> R.string.backup
                    is Page.Import -> R.string.preview
                }
                Text(stringResource(title), Modifier.weight(1f).padding(start = 6.dp),
                    fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Ink)
                if (page == null) {
                    TextButton(onClick = activity::switchLanguage) { Text(stringResource(R.string.switch_language)) }
                    IconButton(onClick = { model.push(Page.Settings) }) {
                        Icon(Icons.Default.Settings, stringResource(R.string.settings), tint = Ink)
                    }
                }
            }
            if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!model.ready) {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            } else {
                key(page) {
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        when (page) {
                            null -> Home(model, now)
                            Page.Settings -> SettingsPage(model)
                            Page.ListTrips -> TripsPage(model)
                            Page.Inbox -> Inbox(model)
                            Page.Choose -> ChooseKind(model)
                            is Page.Editor -> EditPlan(model, page)
                            is Page.TripEditor -> EditTrip(model, page)
                            is Page.Details -> Details(model, page.id)
                            is Page.Address -> Address(model, page.id)
                            is Page.Backup -> PasswordPage(model, page)
                            is Page.Import -> ImportPage(model, page.items)
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
        }
        model.message?.let { message ->
            AlertDialog(onDismissRequest = { model.message = null }, text = { Text(stringResource(message)) },
                confirmButton = { TextButton(onClick = { model.message = null }) { Text(stringResource(R.string.close)) } })
        }
    }
}

@Composable
fun Panel(color: Color = Color.White, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = Rounded, color = color, contentColor = Ink) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
fun Heading(id: Int) {
    Text(stringResource(id), fontWeight = FontWeight.SemiBold, fontSize = 18.sp, color = Ink)
}

@Composable
fun Primary(label: Int, icon: ImageVector? = null, enabled: Boolean = true, action: () -> Unit) {
    Button(onClick = action, enabled = enabled, shape = RoundedCornerShape(15.dp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(stringResource(label), fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun Confirm(label: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, text = { Text(stringResource(label)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.delete), color = Orange) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

fun Context.dateLabel(day: LocalDate): String {
    val chinese = resources.configuration.locales[0].language == "zh"
    return day.format(DateTimeFormatter.ofPattern(if (chinese) "yyyy年M月d日" else "MMM d, yyyy", Locale.ENGLISH))
}

fun Context.timeLabel(time: Long, zone: ZoneId = beijing): String {
    val pattern = if (preferences().getBoolean("clock24", false)) "HH:mm"
        else if (resources.configuration.locales[0].language == "zh") "ah:mm" else "h:mm a"
    return Instant.ofEpochMilli(time).atZone(zone).format(DateTimeFormatter.ofPattern(pattern, resources.configuration.locales[0]))
}

fun Context.localLabel(time: Long): String {
    val local = ZoneId.systemDefault()
    val date = Instant.ofEpochMilli(time).atZone(local)
    return "${getString(R.string.local)} · ${dateLabel(date.toLocalDate())} ${timeLabel(time, local)}"
}

fun differentZone() = ZoneId.systemDefault() != beijing &&
    ZoneId.systemDefault().rules != beijing.rules

@Composable
fun AccessPanel(model: TravelViewModel) {
    val activity = LocalActivity.current as MainActivity
    val access = model.access
    if (access.exact && access.alarm && access.regular) return
    Panel {
        if (!access.regular || !access.alarm) {
            Text(stringResource(R.string.inactive), color = Orange)
            OutlinedButton(onClick = activity::enableNotifications) { Text(stringResource(R.string.permission)) }
        }
        if (!access.exact) {
            Text(stringResource(R.string.approx_info), color = Muted)
            OutlinedButton(onClick = activity::exactAccess) { Text(stringResource(R.string.exact)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.approx), Modifier.weight(1f))
                Switch(access.fallback, onCheckedChange = {
                    activity.preferences().edit().putBoolean("fallback", it).apply()
                    Alarms.restore(activity)
                    model.refresh()
                })
            }
        }
    }
}

@Composable
fun SettingsPage(model: TravelViewModel) {
    val activity = LocalActivity.current as MainActivity
    val prefs = activity.preferences()
    var clock24 by remember { mutableStateOf(prefs.getBoolean("clock24", false)) }
    var snooze by remember { mutableIntStateOf(prefs.getInt("snooze", 5)) }
    Panel {
        Heading(R.string.language)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (prefs.getString("lang", "en") == "en") "English" else "简体中文", Modifier.weight(1f))
            OutlinedButton(onClick = activity::switchLanguage) { Text(stringResource(R.string.switch_language)) }
        }
        Heading(R.string.time_format)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (value in listOf(false, true)) {
                FilterChip(selected = value == clock24, onClick = {
                    clock24 = value
                    prefs.edit().putBoolean("clock24", value).apply()
                }, label = { Text(stringResource(if (value) R.string.clock24 else R.string.clock12)) })
            }
        }
    }
    AccessPanel(model)
    Panel {
        Heading(R.string.snooze_length)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (value in listOf(5, 10, 15)) {
                FilterChip(selected = value == snooze, onClick = {
                    snooze = value
                    prefs.edit().putInt("snooze", value).apply()
                }, label = { Text(stringResource(R.string.snooze_minutes, value)) })
            }
        }
        Text(stringResource(R.string.test_hint), color = Muted)
        TextButton(onClick = { activity.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS)) }) {
            Text(stringResource(R.string.sound_settings))
        }
        val canTest = model.access.exact && model.access.alarm && model.alerts.none { it.state == "ringing" }
        Primary(R.string.test_alarm, Icons.Default.Notifications, canTest) {
            Alarms.test(activity)
            model.refresh()
        }
        if (model.alerts.any { it.event == "test" && it.state == "pending" }) {
            Text(stringResource(R.string.test_info), color = Green)
        }
    }
    Panel {
        Heading(R.string.backup)
        OutlinedButton(onClick = activity::export, enabled = model.trips.isNotEmpty()) {
            Text(stringResource(R.string.export_file))
        }
        OutlinedButton(onClick = activity::importFile) { Text(stringResource(R.string.import_file)) }
    }
}
