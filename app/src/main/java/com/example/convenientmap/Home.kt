package com.example.convenientmap

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun Home(model: TravelViewModel, now: Long) {
    val context = LocalContext.current
    val current = model.current
    val alerts = model.alerts.filter { it.state in listOf("missed", "ringing", "notice", "stopped") }
    if (alerts.isNotEmpty()) {
        val title = when {
            alerts.any { it.state == "ringing" } -> R.string.alarm_title
            alerts.any { it.state == "missed" } -> R.string.missed
            else -> R.string.reminders
        }
        OutlinedButton(onClick = { model.push(Page.Inbox) }, Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Notifications, null)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(title) + " · " + alerts.size)
        }
    }
    if (current == null) {
        Spacer(Modifier.height(36.dp))
        Panel(Ink) {
            Spacer(Modifier.height(18.dp))
            Icon(Icons.Default.DateRange, null, Modifier.size(48.dp), tint = Color(0xFFFFB493))
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.travel_title), color = Color.White, fontSize = 32.sp,
                fontWeight = FontWeight.Bold, lineHeight = 39.sp)
            Text(stringResource(R.string.welcome), color = Mist, fontSize = 17.sp, lineHeight = 26.sp)
            Spacer(Modifier.height(20.dp))
            Button(onClick = { model.push(Page.TripEditor()) }, Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFB493), contentColor = Ink),
                shape = RoundedCornerShape(14.dp)) {
                Icon(Icons.Default.Add, null)
                Text(stringResource(R.string.new_trip), fontSize = 17.sp)
            }
            Spacer(Modifier.height(4.dp))
        }
        return
    }
    val trip = current.trip
    val plans = current.plans.sortedBy { it.event.start }
    val next = plans.firstOrNull { !it.event.completed && it.event.start >= now }
    Row(Modifier.fillMaxWidth().clickable { model.push(Page.ListTrips) },
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(trip.title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Ink, lineHeight = 32.sp)
            Text(listOf(trip.city, context.dateLabel(trip.firstDay), context.dateLabel(trip.lastDay))
                .filter { it.isNotBlank() }.joinToString(" · "), color = Muted, fontSize = 13.sp)
        }
        Icon(Icons.Default.ArrowDropDown, stringResource(R.string.trips), tint = Green)
    }
    Panel(Ink) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.next), Modifier.weight(1f), color = Mist, fontWeight = FontWeight.Medium)
            Text(stringResource(R.string.beijing), color = Mist, fontSize = 13.sp)
        }
        if (next != null) {
            val item = next.event
            val seconds = (item.start - now) / 1000
            val count = when {
                seconds >= 86400 -> stringResource(R.string.count_days, seconds / 86400, seconds / 3600 % 24)
                seconds >= 3600 -> stringResource(R.string.count_hours, seconds / 3600, seconds / 60 % 60)
                else -> stringResource(R.string.count_minutes, seconds / 60, seconds % 60)
            }
            Column(Modifier.fillMaxWidth().clickable { model.push(Page.Details(item.id)) }) {
                Text(item.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, lineHeight = 30.sp)
                Text("${context.dateLabel(item.day)} · ${context.timeLabel(item.start)}", color = Mist)
                if (differentZone()) Text(context.localLabel(item.start), color = Mist, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Text(count, color = Color(0xFFFFB493), fontSize = 25.sp, fontWeight = FontWeight.Bold)
            }
        } else Text(stringResource(R.string.no_next), color = Color.White)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(model.preparation, { model.preparation = true }, { Text(stringResource(R.string.before_trip)) })
        FilterChip(!model.preparation, {
            model.preparation = false
            model.day = model.day.coerceIn(trip.firstDay, trip.lastDay)
        }, { Text(stringResource(R.string.day_count, model.day.coerceIn(trip.firstDay, trip.lastDay).toEpochDay() - trip.start + 1)) })
        if (today() in trip.firstDay..trip.lastDay) TextButton(onClick = {
            model.day = today()
            model.preparation = false
        }) { Text(stringResource(R.string.today)) }
    }
    if (!model.preparation) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { model.day = model.day.minusDays(1) }, enabled = model.day > trip.firstDay) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.prev_day))
            }
            TextButton(onClick = {
                chooseDate(context, model.day, trip.firstDay, trip.lastDay) { model.day = it }
            }, Modifier.weight(1f)) {
                Text(context.dateLabel(model.day), fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            IconButton(onClick = { model.day = model.day.plusDays(1) }, enabled = model.day < trip.lastDay) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.next_day))
            }
        }
    }
    Primary(R.string.add, Icons.Default.Add) { model.push(Page.Choose) }
    if (plans.any { it.reminders.isNotEmpty() && !it.event.completed }) AccessPanel(model)
    val shown = plans.filter {
        if (model.preparation) it.event.day < trip.firstDay else model.day in it.event.day..it.event.endDay
    }
    if (shown.isEmpty()) Text(stringResource(R.string.no_events), color = Muted)
    for (plan in shown) {
        val event = plan.event
        Surface(onClick = { model.push(Page.Details(event.id)) }, shape = Rounded,
            color = Color.White, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.widthIn(min = 72.dp)) {
                    Text(context.timeLabel(event.start), fontWeight = FontWeight.Bold, color = Green)
                    if (event.end != null) Text(context.timeLabel(event.end), color = Muted, fontSize = 13.sp)
                    if (model.preparation || event.endDay != event.day) {
                        val date = if (model.preparation) event.day else model.day
                        Text(context.dateLabel(date), fontSize = 12.sp, color = Muted)
                    }
                    if (differentZone()) Text(context.localLabel(event.start), fontSize = 12.sp, color = Muted,
                        modifier = Modifier.widthIn(max = 110.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(event.kind.label), color = if (event.kind.alarm) Orange else Muted,
                        fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(event.title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = Ink)
                    if (event.completed) Text(stringResource(R.string.done), color = Green, fontSize = 13.sp)
                    else if (plan.reminders.isNotEmpty()) {
                        val off = plan.reminders.any { !model.access.allows(it.important) }
                        Text(if (off) stringResource(R.string.inactive) else
                            pluralStringResource(R.plurals.plan_reminders, plan.reminders.size, plan.reminders.size),
                            color = if (off) Orange else Muted, fontSize = 13.sp)
                    }
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Muted)
            }
        }
    }
}

@Composable
fun TripsPage(model: TravelViewModel) {
    val context = LocalContext.current
    var deleting by remember { mutableStateOf<Trip?>(null) }
    Primary(R.string.new_trip, Icons.Default.Add) { model.push(Page.TripEditor()) }
    for (history in listOf(false, true)) {
        val items = model.trips.filter { (it.trip.lastDay < today()) == history }
        if (items.isEmpty()) continue
        Heading(if (history) R.string.history else R.string.trips)
        for (item in items) {
            val trip = item.trip
            Panel {
                Column(Modifier.fillMaxWidth().clickable { model.select(trip); model.back() }) {
                    Text(trip.title, fontWeight = FontWeight.Bold, fontSize = 21.sp)
                    Text("${context.dateLabel(trip.firstDay)} – ${context.dateLabel(trip.lastDay)}", color = Muted)
                    Text(pluralStringResource(R.plurals.plan_count, item.plans.size, item.plans.size), color = Muted)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { model.push(Page.TripEditor(item)) }) { Text(stringResource(R.string.edit)) }
                    TextButton(onClick = { model.push(Page.TripEditor(item, true)) }) { Text(stringResource(R.string.copy)) }
                    TextButton(onClick = { deleting = trip }) { Text(stringResource(R.string.delete), color = Orange) }
                }
            }
        }
    }
    deleting?.let { trip ->
        Confirm(R.string.delete_trip, { deleting = null }) {
            deleting = null
            model.change({ deleteTrip(trip.id) })
        }
    }
}

@Composable
fun ChooseKind(model: TravelViewModel) {
    for (kind in Kind.entries) {
        Surface(onClick = { model.create(kind) }, color = Color.White, shape = Rounded) {
            Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (kind.alarm) Icons.Default.Notifications else Icons.Default.DateRange, null, tint = Green)
                Text(stringResource(kind.label), Modifier.weight(1f).padding(horizontal = 16.dp),
                    fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
            }
        }
    }
}

@Composable
fun Details(model: TravelViewModel, id: String) {
    val context = LocalContext.current
    val plan = model.allPlans.firstOrNull { it.event.id == id } ?: return
    val event = plan.event
    var deleting by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf(false) }
    Panel {
        Text(stringResource(event.kind.label), color = Orange)
        Text(event.title, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp)
        for (time in listOfNotNull(event.start, event.end)) {
            Text("${context.getString(R.string.beijing)} · ${context.dateLabel(dateTime(time).toLocalDate())} ${context.timeLabel(time)}")
            if (differentZone()) Text(context.localLabel(time), color = Muted)
        }
        if (event.fromStation.isNotBlank() || event.toStation.isNotBlank()) {
            Text(listOf(event.fromStation, event.toStation).filter { it.isNotBlank() }.joinToString(" → "))
        }
        if (event.address.isNotBlank()) {
            Text(event.address)
            Primary(R.string.show_driver) { model.push(Page.Address(id)) }
        }
        if (event.link.isNotBlank()) {
            Primary(R.string.open_link) {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(event.link)).addCategory(Intent.CATEGORY_BROWSABLE))
                } catch (_: ActivityNotFoundException) { model.message = R.string.no_browser }
            }
        }
        if (event.notes.isNotBlank()) Text(event.notes)
        if (event.completed) Text(stringResource(R.string.done), color = Green)
    }
    val related = model.allPlans.firstOrNull { it.event.id == event.ticketId || it.event.ticketId == id }
    if (related != null) {
        TextButton(onClick = { model.push(Page.Details(related.event.id)) }) {
            Text(stringResource(if (event.kind == Kind.TICKET) R.string.visit_linked else R.string.related_ticket) + " · " + related.event.title)
        }
    } else if (event.kind == Kind.TICKET && event.completed) {
        Primary(R.string.create_visit, Icons.Default.Add) { model.create(Kind.VISIT, event) }
    }
    if (plan.reminders.isNotEmpty()) {
        Panel {
            Heading(R.string.reminders)
            for (reminder in plan.reminders.sortedBy { it.time(event.start) }) {
                val time = reminder.time(event.start)
                val title = stringResource(if (reminder.important) R.string.alarm else R.string.notice)
                Text("$title · ${context.dateLabel(dateTime(time).toLocalDate())} ${context.timeLabel(time)}")
                if (differentZone()) Text(context.localLabel(time), color = Muted)
                val delivery = model.alerts.firstOrNull { it.id == reminder.id }
                if (delivery != null && delivery.state == "pending" && delivery.due != time)
                    Text(stringResource(R.string.snoozed, context.timeLabel(delivery.due)), color = Green)
                if (!model.access.allows(reminder.important) && !event.completed)
                    Text(stringResource(R.string.inactive), color = Orange)
            }
        }
        if (!event.completed) AccessPanel(model)
    }
    Primary(if (event.completed) R.string.reopen else R.string.complete, Icons.Default.Check) {
        if (event.completed && plan.reminders.any { it.time(event.start) > System.currentTimeMillis() }) restore = true
        else model.savePlan(plan.copy(event = event.copy(completed = !event.completed)))
    }
    Row {
        TextButton(onClick = { model.push(Page.Editor(plan, false)) }) { Text(stringResource(R.string.edit)) }
        TextButton(onClick = { deleting = true }) { Text(stringResource(R.string.delete), color = Orange) }
    }
    if (deleting) Confirm(R.string.confirm_delete, { deleting = false }) {
        deleting = false
        model.change({ unlink(id); deleteEvent(id) }) { model.stack.clear() }
    }
    if (restore) AlertDialog(onDismissRequest = { restore = false },
        text = { Text(stringResource(R.string.restore)) },
        confirmButton = { TextButton(onClick = {
            restore = false
            model.savePlan(plan.copy(event = event.copy(completed = false)))
        }) { Text(stringResource(R.string.restore_yes)) } },
        dismissButton = { TextButton(onClick = {
            restore = false
            model.savePlan(Plan(event.copy(completed = false), emptyList()))
        }) { Text(stringResource(R.string.restore_no)) } })
}

@Composable
fun Address(model: TravelViewModel, id: String) {
    val item = model.allPlans.firstOrNull { it.event.id == id }?.event ?: return
    Panel {
        Text("请送我到这里", fontSize = 25.sp, color = Green, fontWeight = FontWeight.Bold)
        Text(item.title, fontSize = 24.sp, lineHeight = 32.sp)
        Text(item.address, fontSize = 38.sp, lineHeight = 52.sp, color = Ink, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun Inbox(model: TravelViewModel) {
    val context = LocalContext.current
    for (state in listOf("ringing", "missed", "notice", "stopped")) {
        val group = model.alerts.filter { it.state == state }
        if (group.isEmpty()) continue
        Heading(when (state) {
            "ringing" -> R.string.alarm_title
            "missed" -> R.string.missed
            else -> R.string.reminders
        })
        if (state == "ringing") {
            Primary(R.string.stop) { Alarms.finish(context, false); model.refresh() }
            OutlinedButton(onClick = { Alarms.finish(context, true); model.refresh() }) {
                Text(stringResource(R.string.snooze))
            }
        }
        for (alarm in group) {
            val plan = model.allPlans.firstOrNull { it.event.id == alarm.event }
            if (plan == null) {
                if (alarm.event == "test") Text(stringResource(R.string.test_alarm))
                continue
            }
            OutlinedButton(onClick = { model.showPlan(plan) }, Modifier.fillMaxWidth()) {
                Text("${context.timeLabel(alarm.due)} · ${plan.event.title}")
            }
        }
        if (state != "ringing") TextButton(onClick = { Alarms.clear(context, state); model.refresh() }) {
            Text(stringResource(R.string.clear))
        }
    }
    if (model.alerts.none { it.state in listOf("ringing","missed","notice","stopped") }) {
        Text(stringResource(R.string.empty_reminders))
    }
}
