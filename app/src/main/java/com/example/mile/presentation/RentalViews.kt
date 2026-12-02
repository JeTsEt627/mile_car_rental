package com.example.mile.presentation

import android.content.res.ColorStateList
import androidx.core.content.ContextCompat
import androidx.core.util.Pair
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.mile.R
import com.example.mile.databinding.FragmentCatalogBinding
import com.example.mile.databinding.ViewRentalStatusBinding
import com.example.mile.domain.BookingStatus
import com.example.mile.domain.RentalDriver
import com.example.mile.domain.RentalSchedule
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.DateValidatorPointForward
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

internal class RentalViews(
    private val fragment: Fragment,
    private val binding: FragmentCatalogBinding,
    private val model: CatalogViewModel,
) {
    private val destination = binding.catalogDestination
    private val bookings = binding.catalogBookings
    private val adapter = BookingAdapter(model::openBooking)
    private var lastDestination: CatalogPage? = null

    init {
        bookings.bookingCards.layoutManager = LinearLayoutManager(fragment.requireContext())
        bookings.bookingCards.adapter = adapter
        bookings.bookingsStatus.rentalRetry.setOnClickListener { model.retry() }
        destination.destinationStatus.rentalRetry.setOnClickListener { model.retry() }
        destination.destinationAction.setOnClickListener {
            when (model.state.value.page) {
                CatalogPage.DETAILS -> model.rentSelectedCar()
                CatalogPage.RENTAL -> model.book()
                CatalogPage.BOOKING_DETAILS -> confirmCancellation()
                else -> Unit
            }
        }
        destination.changeDates.setOnClickListener { chooseDates() }
        destination.driverInputName.doAfterTextChanged { updateDriver() }
        destination.driverInputLicense.doAfterTextChanged { updateDriver() }
        binding.catalogFavorite.setOnClickListener { model.toggleFavorite() }
        binding.rentalSuccess.goBookings.setOnClickListener { model.bookings() }
        binding.rentalSuccess.goHome.setOnClickListener { model.home() }

        @Suppress("UNCHECKED_CAST")
        val picker = fragment.childFragmentManager.findFragmentByTag(DATES_TAG) as? MaterialDatePicker<Pair<Long, Long>>
        if (picker != null) bindPicker(picker)
    }

    fun render(state: CatalogState) {
        val page = state.page
        val rental = state.rental
        val now = Instant.now()
        binding.rentalSuccess.root.isVisible = page == CatalogPage.RENTAL_SUCCESS
        renderHeart(page, rental)
        renderBookings(page, rental, now)

        val showsDestination = page == CatalogPage.DETAILS || page == CatalogPage.RENTAL ||
            page == CatalogPage.BOOKING_DETAILS || page == CatalogPage.ADD_CAR
        destination.root.isVisible = showsDestination
        if (!showsDestination) return
        if (lastDestination != page) {
            // A new destination starts at its top, while Android restores scroll on recreation.
            if (lastDestination != null) destination.root.scrollTo(0, 0)
            lastDestination = page
        }
        val addCar = page == CatalogPage.ADD_CAR
        destination.destinationMessage.isVisible = addCar
        if (addCar) destination.destinationMessage.setText(R.string.catalog_add_car_stage)

        val ready = !addCar && rental.status == LoadStatus.READY
        val heartBusy = page == CatalogPage.DETAILS && rental.busy
        destination.destinationStatus.root.isVisible = !addCar && (!ready || heartBusy)
        if (!addCar) renderStatus(destination.destinationStatus, rental.status, heartBusy)
        destination.destinationContent.isVisible = ready
        if (!ready) return

        val isDetails = page == CatalogPage.DETAILS
        val isRental = page == CatalogPage.RENTAL
        val offer = rental.offer
        val booking = rental.booking
        val period = rental.period ?: booking?.booking?.period
        val bookingStatus = booking?.booking?.status(now)
        val card = offer?.car
        val resources = destination.root.resources
        with(destination) {
            destinationName.text = string(R.string.catalog_car_name, card?.make ?: booking?.booking?.make.orEmpty(),
                card?.model ?: booking?.booking?.model.orEmpty())
            destinationRate.text = string(R.string.catalog_daily_price, amount(card?.dailyRate ?: booking?.price?.dailyRate ?: 0))
            destinationSpecs.isVisible = isDetails && card != null
            if (card != null) destinationSpecs.text = resources.carSpecs(card)
            destinationAddress.text = card?.pickupAddress ?: booking?.address.orEmpty()
            destinationDescription.isVisible = isDetails && !offer?.description.isNullOrBlank()
            descriptionText.text = offer?.description.orEmpty()

            destinationDates.isVisible = period != null
            if (period != null) {
                rentalStartDate.text = period.start.rentalDateTime()
                rentalEndDate.text = period.end.rentalDateTime()
            }
            destinationDateActions.isVisible = isRental
            changeDates.isEnabled = !rental.busy
            val driver = rental.driver
            driverForm.isVisible = isRental && driver != null
            if (driver != null) {
                bindingDriver = true
                if (driverInputName.text.toString() != driver.name) driverInputName.setText(driver.name)
                if (driverInputLicense.text.toString() != driver.license) driverInputLicense.setText(driver.license)
                bindingDriver = false
            }
            driverInputName.isEnabled = !rental.busy
            driverInputLicense.isEnabled = !rental.busy

            bookingInformation.isVisible = booking != null
            if (booking != null) {
                bookingDriverName.text = booking.driver.name
                bookingDriverLicense.text = booking.driver.license
                bookingStatusValue.setText(when (bookingStatus) {
                    BookingStatus.ACTIVE -> R.string.rental_booking_approved
                    BookingStatus.COMPLETED -> R.string.rental_booking_completed
                    BookingStatus.CANCELLED, null -> R.string.rental_booking_cancelled
                })
            }

            val price = booking?.price ?: if (period != null) offer?.price(period) else null
            destinationPricing.isVisible = price != null
            if (price != null) {
                rentalCostValue.text = money(price.rental)
                rentalInsuranceValue.text = money(price.insurance)
                rentalTotalValue.text = money(price.total)
            }
            rentalDepositRow.isVisible = isRental
            if (isRental && offer != null) rentalDepositValue.text = money(offer.deposit)

            destinationAction.isVisible = isDetails || isRental || bookingStatus == BookingStatus.ACTIVE
            destinationAction.isEnabled = !rental.busy
            destinationPending.isVisible = rental.busy && !isDetails
            destinationAction.setText(when (page) {
                CatalogPage.DETAILS -> R.string.catalog_book
                CatalogPage.RENTAL -> R.string.rental_continue
                else -> R.string.rental_cancel
            })
        }
    }

    private fun renderHeart(page: CatalogPage, rental: RentalState) = with(binding.catalogFavorite) {
        isVisible = page == CatalogPage.DETAILS && rental.status == LoadStatus.READY
        isEnabled = !rental.busy
        contentDescription = string(if (rental.favorite) R.string.rental_favorite_remove else R.string.rental_favorite_add)
        setImageResource(if (rental.favorite) R.drawable.ic_rental_heart_filled else R.drawable.ic_rental_heart_outline)
        imageTintList = ColorStateList.valueOf(
            ContextCompat.getColor(context, if (rental.favorite) R.color.accent else R.color.text_primary),
        )
    }

    private fun renderBookings(page: CatalogPage, rental: RentalState, now: Instant) {
        bookings.root.isVisible = page == CatalogPage.BOOKINGS
        if (page != CatalogPage.BOOKINGS) return
        val showList = rental.status == LoadStatus.READY && rental.bookings.isNotEmpty()
        bookings.bookingCards.isVisible = showList
        bookings.bookingsStatus.root.isVisible = !showList
        renderStatus(bookings.bookingsStatus, rental.status, busy = false, empty = R.string.rental_bookings_empty)
        if (showList) adapter.show(rental.bookings, now)
    }

    private fun renderStatus(
        binding: ViewRentalStatusBinding,
        status: LoadStatus,
        busy: Boolean,
        empty: Int? = null,
    ) = with(binding) {
        val loading = busy || status == LoadStatus.LOADING || status == LoadStatus.IDLE
        val failed = status == LoadStatus.FAILED
        rentalProgress.isVisible = loading
        rentalMessage.isVisible = !loading && (failed || empty != null)
        rentalRetry.isVisible = !loading && failed
        val message = if (failed) R.string.catalog_load_error else empty
        message?.let(rentalMessage::setText)
    }

    private fun updateDriver() {
        val current = model.state.value.rental.driver ?: return
        val entered = RentalDriver(destination.driverInputName.text.toString(), destination.driverInputLicense.text.toString())
        if (!bindingDriver && entered != current) model.changeDriver(entered)
    }

    private var bindingDriver = false

    private fun chooseDates() {
        val period = model.state.value.rental.period ?: return
        if (fragment.childFragmentManager.findFragmentByTag(DATES_TAG) != null) return
        val minimum = RentalSchedule.firstAvailableDay(Instant.now()).utcMillis()
        val pickerBuilder = MaterialDatePicker.Builder.dateRangePicker().setTitleText(R.string.rental_period)
            .setCalendarConstraints(CalendarConstraints.Builder()
                .setStart(minimum)
                .setOpenAt(maxOf(minimum, period.start.utcMillis()))
                .setValidator(DateValidatorPointForward.from(minimum))
                .build())
        if (period.start.utcMillis() >= minimum) {
            pickerBuilder.setSelection(Pair(period.start.utcMillis(), period.end.utcMillis()))
        }
        val picker = pickerBuilder.build()
        bindPicker(picker)
        picker.showNow(fragment.childFragmentManager, DATES_TAG)
    }

    private fun bindPicker(picker: MaterialDatePicker<Pair<Long, Long>>) {
        picker.clearOnPositiveButtonClickListeners()
        picker.addOnPositiveButtonClickListener { selection ->
            val start = selection.first ?: return@addOnPositiveButtonClickListener
            val end = selection.second ?: return@addOnPositiveButtonClickListener
            model.changeRentalDates(utcDate(start), utcDate(end))
        }
    }

    private fun confirmCancellation() {
        MaterialAlertDialogBuilder(fragment.requireContext())
            .setTitle(R.string.rental_cancel_title)
            .setNegativeButton(R.string.rental_cancel_keep, null)
            .setPositiveButton(R.string.rental_cancel) { _, _ -> model.cancelBooking() }
            .show()
    }

    private fun string(id: Int, vararg arguments: Any): String = fragment.getString(id, *arguments)
    private fun money(value: Number) = string(R.string.rental_money, amount(value))
    private fun amount(value: Number) = NumberFormat.getIntegerInstance(Locale.forLanguageTag("ru-RU")).format(value)

    private fun LocalDate.utcMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private fun utcDate(millis: Long) = Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC).toLocalDate()

    private companion object {
        const val DATES_TAG = "rental_dates"
    }
}
