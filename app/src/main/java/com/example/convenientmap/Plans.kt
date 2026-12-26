package com.example.convenientmap

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

val beijing = ZoneId.of("Asia/Shanghai")
fun today(): LocalDate = LocalDate.now(beijing)
fun timestamp(date: LocalDateTime) = date.atZone(beijing).toInstant().toEpochMilli()
fun dateTime(time: Long): LocalDateTime = Instant.ofEpochMilli(time).atZone(beijing).toLocalDateTime()
fun uid() = UUID.randomUUID().toString()

enum class Kind(val label: Int, val lead: Int, val alarm: Boolean) {
    HOTEL(R.string.hotel, 30, false),
    TICKET(R.string.ticket, 5, true),
    TRAIN(R.string.train, 60, true),
    VISIT(R.string.visit, 30, false),
    CUSTOM(R.string.custom, 0, false)
}

@Entity
data class Trip(
    @PrimaryKey val id: String = uid(),
    val title: String,
    val city: String,
    val start: Long,
    val end: Long
) {
    val firstDay get() = LocalDate.ofEpochDay(start)
    val lastDay get() = LocalDate.ofEpochDay(end)
}

@Entity(foreignKeys = [ForeignKey(entity = Trip::class, parentColumns = ["id"],
    childColumns = ["tripId"], onDelete = ForeignKey.CASCADE)], indices = [Index("tripId")])
data class Event(
    @PrimaryKey val id: String = uid(),
    val tripId: String,
    val kind: Kind,
    val title: String,
    val start: Long,
    val end: Long? = null,
    val address: String = "",
    val link: String = "",
    val fromStation: String = "",
    val toStation: String = "",
    val notes: String = "",
    val ticketId: String? = null,
    val completed: Boolean = false
) {
    val day get() = dateTime(start).toLocalDate()
    val endDay get() = dateTime(end ?: start).toLocalDate()
    fun conflicts(other: Event): Boolean {
        if (id == other.id || completed || other.completed) return false
        val overlap = start < (other.end ?: other.start + 1) && other.start < (end ?: start + 1)
        fun late(train: Event, visit: Event) = train.kind == Kind.TRAIN && visit.kind == Kind.VISIT &&
            train.start <= visit.start && (train.end ?: train.start) > visit.start
        return overlap || late(this, other) || late(other, this)
    }
}

@Entity(foreignKeys = [ForeignKey(entity = Event::class, parentColumns = ["id"],
    childColumns = ["eventId"], onDelete = ForeignKey.CASCADE)], indices = [Index("eventId")])
data class Reminder(
    @PrimaryKey val id: String = uid(),
    val eventId: String,
    val important: Boolean,
    val minutesBefore: Int?,
    val fixedTime: Long? = null
) {
    fun time(start: Long): Long = fixedTime ?: (start - requireNotNull(minutesBefore) * 60_000L)
}

data class Plan(
    @Embedded val event: Event,
    @Relation(parentColumn = "id", entityColumn = "eventId") val reminders: List<Reminder>
) {
    fun alarms() = if (event.completed) emptyList() else reminders.map {
        Scheduled(event.id, it.id, it.time(event.start), it.important)
    }
}

data class Itinerary(
    @Embedded val trip: Trip,
    @Relation(entity = Event::class, parentColumn = "id", entityColumn = "tripId") val plans: List<Plan>
) {
    fun copyTo(start: LocalDate, name: String): Itinerary {
        val shift = start.toEpochDay() - trip.start
        val copy = Trip(title = name, city = trip.city, start = trip.start + shift, end = trip.end + shift)
        val ids = plans.associate { it.event.id to uid() }
        fun move(time: Long) = timestamp(dateTime(time).plusDays(shift))
        return Itinerary(copy, plans.map { plan ->
            val old = plan.event
            val event = old.copy(id = ids.getValue(old.id), tripId = copy.id, start = move(old.start),
                end = old.end?.let(::move), ticketId = old.ticketId?.let(ids::get), completed = false)
            Plan(event, plan.reminders.map {
                it.copy(id = uid(), eventId = event.id, fixedTime = it.fixedTime?.let(::move))
            })
        })
    }
}

@Dao
interface TravelDao {
    @Transaction
    @Query("SELECT * FROM Trip ORDER BY start")
    fun observe(): Flow<List<Itinerary>>

    @Transaction
    @Query("SELECT * FROM Trip ORDER BY start")
    suspend fun all(): List<Itinerary>

    @Upsert suspend fun saveTrip(trip: Trip)
    @Upsert suspend fun saveEvent(event: Event)
    @Insert suspend fun insertReminders(reminders: List<Reminder>)
    @Query("DELETE FROM Reminder WHERE eventId = :id") suspend fun clearReminders(id: String)
    @Query("DELETE FROM Trip WHERE id = :id") suspend fun deleteTrip(id: String)
    @Query("DELETE FROM Event WHERE id = :id") suspend fun deleteEvent(id: String)
    @Query("UPDATE Event SET ticketId = NULL WHERE ticketId = :id") suspend fun unlink(id: String)

    @Transaction
    suspend fun save(plan: Plan) {
        saveEvent(plan.event)
        clearReminders(plan.event.id)
        insertReminders(plan.reminders)
    }
}

@Database(entities = [Trip::class, Event::class, Reminder::class], version = 1, exportSchema = false)
abstract class TravelDatabase : RoomDatabase() {
    abstract fun travel(): TravelDao

    companion object {
        @Volatile private var instance: TravelDatabase? = null
        fun get(context: Context): TravelDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, TravelDatabase::class.java,
                "trips.db").build().also { instance = it }
        }
    }
}

suspend fun TravelDatabase.change(context: Context, change: suspend TravelDao.() -> Unit) {
    withTransaction {
        val dao = travel()
        dao.change()
        Alarms.sync(context, dao.all().flatMap { trip -> trip.plans.flatMap { it.alarms() } })
    }
}
