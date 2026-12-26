package com.example.convenientmap

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

sealed interface Page {
    data object ListTrips : Page
    data object Settings : Page
    data object Choose : Page
    data object Inbox : Page
    data class Editor(val initial: Plan, val creating: Boolean) : Page
    data class TripEditor(val original: Itinerary? = null, val copy: Boolean = false) : Page
    data class Details(val id: String) : Page
    data class Address(val id: String) : Page
    data class Backup(val uri: Uri, val exporting: Boolean) : Page
    data class Import(val items: List<Itinerary>) : Page
}

class TravelViewModel(app: Application) : AndroidViewModel(app) {
    val context: Context get() = getApplication<Application>()
    private val database = TravelDatabase.get(app)
    var trips by mutableStateOf<List<Itinerary>>(emptyList())
        private set
    var ready by mutableStateOf(false)
        private set
    var selected by mutableStateOf<String?>(null)
    var day by mutableStateOf(today())
    var preparation by mutableStateOf(false)
    var alerts by mutableStateOf(emptyList<Scheduled>())
        private set
    var access by mutableStateOf(Alarms.access(app))
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<Int?>(null)
    val stack = mutableStateListOf<Page>()
    val page get() = stack.lastOrNull()
    val allPlans get() = trips.flatMap { it.plans }
    val current get() = trips.firstOrNull { it.trip.id == selected }
    private var initialized = false

    init {
        viewModelScope.launch {
            database.travel().observe().collect { records ->
                trips = records
                if (current == null) {
                    val now = today()
                    val next = records.firstOrNull { now in it.trip.firstDay..it.trip.lastDay }
                        ?: records.firstOrNull { it.trip.firstDay > now } ?: records.lastOrNull()
                    next?.let { select(it.trip) }
                }
                if (!initialized) {
                    initialized = true
                    withContext(Dispatchers.IO) {
                        Alarms.restore(context)
                        Alarms.sync(context, records.flatMap { trip -> trip.plans.flatMap { it.alarms() } })
                    }
                }
                refresh()
                ready = true
            }
        }
    }

    fun refresh() {
        val current = Alarms.access(context)
        if (current != access && ready) Alarms.restore(context)
        access = current
        alerts = Alarms.read(context)
    }

    fun select(trip: Trip) {
        selected = trip.id
        day = today().coerceIn(trip.firstDay, trip.lastDay)
        preparation = today() < trip.firstDay
    }

    fun push(page: Page) {
        stack.add(page)
    }

    fun back() {
        if (!busy && stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
    }

    fun showPlan(plan: Plan) {
        trips.firstOrNull { it.trip.id == plan.event.tripId }?.let { select(it.trip) }
        day = plan.event.day
        preparation = day < (current?.trip?.firstDay ?: day)
        stack.clear()
        push(Page.Details(plan.event.id))
    }

    fun create(kind: Kind, related: Event? = null) {
        val trip = current?.trip ?: return
        val startDay = if (preparation || related != null) {
            if (kind == Kind.TICKET) today().coerceAtMost(trip.firstDay) else trip.firstDay
        } else day
        val date = if (startDay == today()) {
            val next = dateTime(System.currentTimeMillis()).plusMinutes(kind.lead.toLong() + 10)
                .withSecond(0).withNano(0)
            if (next.toLocalDate() == startDay) next else startDay.atTime(23, 59)
        } else startDay.atTime(10, 0)
        val event = Event(tripId = trip.id, kind = kind, title = related?.title.orEmpty(),
            start = timestamp(date), ticketId = related?.id)
        val initial = Reminder(eventId = event.id, important = kind.alarm, minutesBefore = kind.lead)
        if (page is Page.Choose) back()
        push(Page.Editor(Plan(event, listOf(initial)), true))
    }

    fun work(error: Int, operation: suspend () -> Unit, success: () -> Unit = {}) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { operation() }
                refresh()
                busy = false
                success()
            } catch (exception: kotlinx.coroutines.CancellationException) {
                throw exception
            } catch (_: Exception) {
                message = error
            } finally {
                busy = false
            }
        }
    }

    fun change(action: suspend TravelDao.() -> Unit, success: () -> Unit = {}) {
        work(R.string.save_error, { database.change(context, action) }, success)
    }

    fun savePlan(plan: Plan) {
        change({ save(plan) }) {
            day = plan.event.day
            preparation = day < (current?.trip?.firstDay ?: day)
            if (page is Page.Editor) back()
        }
    }

    fun saveTrip(item: Itinerary) {
        change({
            saveTrip(item.trip)
            for (plan in item.plans) save(plan)
        }) {
            select(item.trip)
            stack.clear()
        }
    }

    fun import(items: List<Itinerary>) {
        change({
            for (item in items) {
                deleteTrip(item.trip.id)
                saveTrip(item.trip)
                item.plans.forEach { save(it) }
            }
        }) {
            stack.clear()
            message = R.string.imported
        }
    }
}
