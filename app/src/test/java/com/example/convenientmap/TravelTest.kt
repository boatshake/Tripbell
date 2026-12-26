package com.example.convenientmap

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class TravelTest {
    private val day = LocalDate.of(2027, 1, 8)
    private val trip = Trip(title = "Beijing", city = "", start = day.toEpochDay(), end = day.plusDays(3).toEpochDay())
    private val start = timestamp(day.atTime(20, 0))
    private val ticket = Event(tripId = trip.id, title = "Museum", kind = Kind.TICKET, start = start)
    private val alarm = Reminder(eventId = ticket.id, important = true, minutesBefore = 5)
    private val fixed = Reminder(eventId = ticket.id, important = false, minutesBefore = null,
        fixedTime = start - 3_600_000L)

    @Test fun beijingTimeIsIndependentOfPhoneZone() {
        val time = Instant.ofEpochMilli(alarm.time(start))
        assertEquals("2027-01-08T11:55:00Z", time.toString())
        assertEquals(6, time.atZone(ZoneId.of("America/New_York")).hour)
        assertEquals(day.atTime(19, 55), dateTime(time.toEpochMilli()))
    }

    @Test fun reschedulingChangesOnlyRelativeTimes() {
        val original = Plan(ticket, listOf(alarm, fixed))
        val changed = original.copy(event = ticket.copy(start = start + 120_000))
        val result = reconcile(original.alarms(), changed.alarms(), start - 7_200_000L)
        assertEquals(original.alarms()[0].time + 120_000, result[0].time)
        assertEquals(original.alarms()[1], result[1])
        assertTrue(changed.copy(event = changed.event.copy(completed = true)).alarms().isEmpty())
        assertTrue(reconcile(result, emptyList(), start).isEmpty())
    }

    @Test fun mergedGroupSnoozesOnceAndSurvivesRestart() {
        val first = Scheduled("a", "one", 100, true)
        val second = Scheduled("b", "two", 100, false)
        val third = Scheduled("c", "three", 105, false)
        val items = listOf(first, second, third)
        val group = deliver(items, listOf(first, second), true)
        val active = deliver(group, listOf(third), true)
        val delayed = stopGroup(active, 400)
        assertTrue(delayed.all { it.state == "pending" && it.due == 400L })
        assertEquals(delayed, restorePending(reconcile(delayed, items, 200), 300, false))
        assertTrue(restorePending(delayed, 401, false).all { it.state == "missed" })
        val stopped = stopGroup(active, null)
        assertTrue(reconcile(stopped, items, 200).all { it.state == "stopped" })
    }

    @Test fun copiedTripKeepsDatesAndLinksButUsesFreshKeys() {
        val visit = Event(tripId = trip.id, title = "Museum", kind = Kind.VISIT,
            start = timestamp(day.plusDays(1).atTime(10, 0)), ticketId = ticket.id)
        val original = Itinerary(trip, listOf(Plan(ticket.copy(completed = true), listOf(alarm, fixed)),
            Plan(visit, emptyList())))
        val copy = original.copyTo(day.plusWeeks(2), "Next")
        assertNotEquals(trip.id, copy.trip.id)
        assertNotEquals(ticket.id, copy.plans.first().event.id)
        assertEquals(copy.plans.first().event.id, copy.plans.last().event.ticketId)
        assertFalse(copy.plans.first().event.completed)
        assertEquals(day.plusWeeks(2), copy.plans.first().event.day)
        assertEquals(day.plusWeeks(2).atTime(19, 0), dateTime(copy.plans.first().reminders.last().fixedTime!!))
        assertNotEquals(alarm.id, copy.plans.first().reminders.first().id)
    }

    @Test fun overnightTrainConflictsWithVisitBeforeArrival() {
        val train = ticket.copy(kind = Kind.TRAIN, end = timestamp(day.plusDays(1).atTime(9, 0)))
        val visit = ticket.copy(id = uid(), kind = Kind.VISIT, start = timestamp(day.plusDays(1).atTime(8, 0)))
        assertEquals(day.plusDays(1), train.endDay)
        assertTrue(train.conflicts(visit))
        assertTrue(visit.conflicts(train))
        assertFalse(train.conflicts(visit.copy(start = train.end!!)))
    }

    @Test fun regularFallbackRequiresExplicitChoice() {
        val denied = Access(exact = false, regular = true, alarm = true, fallback = false)
        assertFalse(denied.allows(true))
        assertFalse(denied.allows(false))
        assertTrue(denied.copy(fallback = true).allows(true))
        assertFalse(denied.copy(fallback = true, regular = false).allows(true))
    }
}
