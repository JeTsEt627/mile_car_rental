package com.example.mile.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

object RentalSchedule {
    private val zone = ZoneId.of("Europe/Moscow")
    val pickupTime: LocalTime = LocalTime.of(8, 0)

    fun instant(date: LocalDate): Instant = date.atTime(pickupTime).atZone(zone).toInstant()

    fun firstAvailableDay(now: Instant): LocalDate {
        val today = now.atZone(zone).toLocalDate()
        return if (instant(today).isAfter(now)) today else today.plusDays(1)
    }
}

data class RentalPeriod(val start: LocalDate, val end: LocalDate) {
    val days: Long get() = ChronoUnit.DAYS.between(start, end)
    fun isValid(now: Instant): Boolean = days > 0 && RentalSchedule.instant(start).isAfter(now)
}

data class RentalOffer(
    val car: Car,
    val dailyInsurance: Int,
    val deposit: Int,
    val description: String,
) {
    fun price(period: RentalPeriod) = RentalPrice(car.dailyRate, dailyInsurance, period.days)
}

data class RentalPrice(val dailyRate: Int, val dailyInsurance: Int, val days: Long) {
    val rental: Long get() = dailyRate * days
    val insurance: Long get() = dailyInsurance * days
    val total: Long get() = rental + insurance
}

data class RentalDriver(val name: String, val license: String) {
    fun isValid() = name.trim().let { it.isNotEmpty() && it.codePointCount(0, it.length) <= 160 } &&
        license.trim().let { it.codePointCount(0, it.length) == 10 }
}

enum class BookingStatus { ACTIVE, COMPLETED, CANCELLED }

data class Booking(
    val id: Long,
    val make: String,
    val model: String,
    val period: RentalPeriod,
    val cancelled: Boolean,
) {
    fun status(now: Instant) = when {
        cancelled -> BookingStatus.CANCELLED
        RentalSchedule.instant(period.end).isAfter(now) -> BookingStatus.ACTIVE
        else -> BookingStatus.COMPLETED
    }
}

data class BookingDetails(
    val booking: Booking,
    val address: String,
    val price: RentalPrice,
    val driver: RentalDriver,
)

enum class RentalFailure { UNAVAILABLE, DATES, PRICE_CHANGED, DRIVER, OVERLAP, INACTIVE }

class RentalException(val reason: RentalFailure) : RuntimeException()

interface RentalRepository {
    suspend fun offer(carId: Long): RentalOffer
    suspend fun isFavorite(carId: Long): Boolean
    suspend fun favorites(): List<Car>
    suspend fun setFavorite(carId: Long, favorite: Boolean)
    suspend fun hasDriverProfile(): Boolean
    suspend fun book(offer: RentalOffer, period: RentalPeriod, requestId: String, driver: RentalDriver?)
    suspend fun bookings(): List<Booking>
    suspend fun booking(id: Long): BookingDetails
    suspend fun cancelBooking(id: Long)
}
