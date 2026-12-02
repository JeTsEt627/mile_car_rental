package com.example.mile.presentation

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.mile.R
import com.example.mile.databinding.ItemBookingBinding
import com.example.mile.domain.Booking
import com.example.mile.domain.BookingStatus
import com.example.mile.domain.RentalSchedule
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

class BookingAdapter(private val open: (Booking) -> Unit) :
    ListAdapter<BookingAdapter.Row, BookingAdapter.Holder>(Diff) {

    data class Row(val booking: Booking, val status: BookingStatus, val showHeading: Boolean)

    init {
        stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY
    }

    fun show(bookings: List<Booking>, now: Instant) {
        val groups = bookings.groupBy { it.status(now) }
        val active = groups[BookingStatus.ACTIVE].orEmpty().sortedBy { it.period.start }
        val completed = groups[BookingStatus.COMPLETED].orEmpty().sortedByDescending { it.period.end }
        val cancelled = groups[BookingStatus.CANCELLED].orEmpty()
        submitList(
            active.mapIndexed { index, booking -> Row(booking, BookingStatus.ACTIVE, index == 0) } +
                completed.mapIndexed { index, booking -> Row(booking, BookingStatus.COMPLETED, index == 0) } +
                cancelled.mapIndexed { index, booking -> Row(booking, BookingStatus.CANCELLED, index == 0) },
        )
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
        ItemBookingBinding.inflate(LayoutInflater.from(parent.context), parent, false),
    )

    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(getItem(position))

    inner class Holder(private val binding: ItemBookingBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(row: Row) = with(binding) {
            val resources = root.resources
            val booking = row.booking
            val active = row.status == BookingStatus.ACTIVE
            bookingSection.isVisible = row.showHeading
            bookingSection.setText(when (row.status) {
                BookingStatus.ACTIVE -> R.string.rental_bookings_active
                BookingStatus.COMPLETED -> R.string.rental_bookings_completed
                BookingStatus.CANCELLED -> R.string.rental_bookings_cancelled
            })
            bookingCarName.text = resources.getString(R.string.catalog_car_name, booking.make, booking.model)
            bookingDate.text = when (row.status) {
                BookingStatus.ACTIVE -> resources.getString(R.string.rental_booking_starts, booking.period.start.rentalDateTime())
                BookingStatus.COMPLETED -> resources.getString(R.string.rental_booking_ended, booking.period.end.rentalDate())
                BookingStatus.CANCELLED -> resources.getString(
                    R.string.rental_booking_cancelled_period, booking.period.start.rentalDate(), booking.period.end.rentalDate(),
                )
            }
            bookingChevron.isVisible = active
            bookingCard.setOnClickListener(if (active) android.view.View.OnClickListener { open(booking) } else null)
            bookingCard.isClickable = active
            bookingCard.isFocusable = active
        }
    }

    private object Diff : DiffUtil.ItemCallback<Row>() {
        override fun areItemsTheSame(oldItem: Row, newItem: Row) = oldItem.booking.id == newItem.booking.id
        override fun areContentsTheSame(oldItem: Row, newItem: Row) = oldItem == newItem
    }
}

private val russian = Locale.forLanguageTag("ru-RU")
private val dateFormat = DateTimeFormatter.ofPattern("d MMMM uuuu", russian)
private val dateTimeFormat = DateTimeFormatter.ofPattern("d MMMM uuuu, HH:mm", russian)

fun LocalDate.rentalDate(): String = format(dateFormat)

fun LocalDate.rentalDateTime(): String = atTime(RentalSchedule.pickupTime).format(dateTimeFormat)
