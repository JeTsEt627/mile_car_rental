package com.example.mile

import com.example.mile.domain.Booking
import com.example.mile.domain.BookingStatus
import com.example.mile.domain.RentalPeriod
import com.example.mile.domain.RentalPrice
import com.example.mile.domain.RentalSchedule
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class RentalTest {
    private val start = LocalDate.of(2026, 12, 5)
    private val end = start.plusDays(3)

    @Test
    fun pricesAreCalculatedForEachDayWithLongArithmetic() {
        val period = RentalPeriod(start, end)
        val price = RentalPrice(2500, 300, period.days)
        assertEquals(7500L, price.rental)
        assertEquals(900L, price.insurance)
        assertEquals(8400L, price.total)
        assertEquals(8_589_934_588L, RentalPrice(Int.MAX_VALUE, Int.MAX_VALUE, 2).total)
    }

    @Test
    fun pickupCutoffAndValidPeriodsUseMoscowTime() {
        val pickup = Instant.parse("2026-12-05T05:00:00Z")
        assertEquals(start, RentalSchedule.firstAvailableDay(pickup.minusSeconds(1)))
        assertEquals(start.plusDays(1), RentalSchedule.firstAvailableDay(pickup))
        assertTrue(RentalPeriod(start, end).isValid(pickup.minusSeconds(1)))
        assertFalse(RentalPeriod(start, end).isValid(pickup))
        assertFalse(RentalPeriod(start, start).isValid(pickup.minusSeconds(1)))
        assertFalse(RentalPeriod(start, start.minusDays(1)).isValid(pickup.minusSeconds(1)))
    }

    @Test
    fun completedStatusStartsAtReturnTimeAndPreservesCancellation() {
        val booking = Booking(1, "Toyota", "Camry", RentalPeriod(start, end), false)
        val returnsAt = Instant.parse("2026-12-08T05:00:00Z")
        assertEquals(BookingStatus.ACTIVE, booking.status(returnsAt.minusSeconds(1)))
        assertEquals(BookingStatus.COMPLETED, booking.status(returnsAt))
        assertEquals(BookingStatus.CANCELLED, booking.copy(cancelled = true).status(returnsAt))
    }
}
