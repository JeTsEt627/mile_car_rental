package com.example.mile.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mile.domain.Booking
import com.example.mile.domain.BookingDetails
import com.example.mile.domain.BookingStatus
import com.example.mile.domain.Car
import com.example.mile.domain.CatalogRepository
import com.example.mile.domain.MemberProfile
import com.example.mile.domain.RentalDriver
import com.example.mile.domain.RentalException
import com.example.mile.domain.RentalFailure
import com.example.mile.domain.RentalOffer
import com.example.mile.domain.RentalPeriod
import com.example.mile.domain.RentalRepository
import com.example.mile.domain.RentalSchedule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.util.UUID

enum class CatalogPage {
    HOME, SEARCH, FAVORITES, SETTINGS, PROFILE, BOOKINGS, BOOKING_DETAILS, ADD_CAR, DETAILS, RENTAL, RENTAL_SUCCESS;

    val isCatalog: Boolean get() = this == HOME || this == SEARCH
    val isList: Boolean get() = isCatalog || this == FAVORITES
    val loadsRentals: Boolean get() =
        this == DETAILS || this == RENTAL || this == FAVORITES || this == BOOKINGS || this == BOOKING_DETAILS
    val showsTabs: Boolean get() = isList || showsProfile || this == DETAILS || this == ADD_CAR

    val showsProfile: Boolean get() = this == PROFILE || this == SETTINGS
}

enum class LoadStatus { IDLE, LOADING, READY, FAILED }
enum class CatalogNotice {
    LOAD, SEARCH, PROFILE, AVATAR, FAVORITE, UNFAVORITE, BOOK, CANCEL,
    CAR_UNAVAILABLE, RENTAL_DATES, PRICE_CHANGED, DRIVER, OVERLAP, BOOKING_INACTIVE,
}

data class RentalState(
    val status: LoadStatus = LoadStatus.IDLE,
    val busy: Boolean = false,
    val offer: RentalOffer? = null,
    val favorite: Boolean = false,
    val favorites: List<Car> = emptyList(),
    val period: RentalPeriod? = null,
    val driver: RentalDriver? = null,
    val bookings: List<Booking> = emptyList(),
    val bookingId: Long? = null,
    val booking: BookingDetails? = null,
)

data class CatalogState(
    val page: CatalogPage = CatalogPage.HOME,
    val query: String = "",
    val cars: List<Car> = emptyList(),
    val catalogStatus: LoadStatus = LoadStatus.IDLE,
    val selectedCar: Car? = null,
    val fromFavorites: Boolean = false,
    val profile: MemberProfile? = null,
    val profileStatus: LoadStatus = LoadStatus.IDLE,
    val uploadingAvatar: Boolean = false,
    val notice: CatalogNotice? = null,
    val rental: RentalState = RentalState(),
)

class CatalogViewModel(
    private val repository: CatalogRepository,
    private val rentals: RentalRepository,
    private val clock: Clock = Clock.systemUTC(),
) : ViewModel() {
    private val mutable = MutableStateFlow(CatalogState())
    val state = mutable.asStateFlow()

    private var restoreJob: Job? = null
    private var catalogJob: Job? = null
    private var saveJob: Job? = null
    private var profileJob: Job? = null
    private var avatarJob: Job? = null
    private var rentalLoadJob: Job? = null
    private var rentalActionJob: Job? = null
    private var carOrigin = CatalogPage.HOME
    private var rentalOrigin = CatalogPage.HOME
    private var bookingsOrigin = CatalogPage.SETTINGS
    private var bookingRequestId: String? = null

    fun start() {
        if (restoreJob != null || mutable.value.catalogStatus != LoadStatus.IDLE) return
        restoreJob = viewModelScope.launch {
            val query = try {
                repository.savedQuery().take(MAX_QUERY_LENGTH)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ""
            }
            if (mutable.value.page == CatalogPage.HOME && query.isNotBlank()) {
                mutable.update { it.copy(page = CatalogPage.SEARCH, query = query) }
            }
            if (mutable.value.page.isCatalog) loadCars()
        }
    }

    fun home() {
        val previous = mutable.value
        if (previous.rental.busy || (previous.page == CatalogPage.HOME && previous.catalogStatus != LoadStatus.IDLE)) return
        restoreJob?.cancel()
        if (previous.query.isNotEmpty()) saveQuery("")
        showPage(CatalogPage.HOME)
        mutable.update { it.copy(query = "") }
        loadCars()
    }

    fun search(text: String, submitted: Boolean) {
        val query = text.take(MAX_QUERY_LENGTH)
        val previous = mutable.value
        if (!previous.page.isCatalog || (!submitted && previous.query == query)) return
        restoreJob?.cancel()
        if (previous.query != query) saveQuery(query)
        mutable.update {
            it.copy(page = if (query.isBlank()) CatalogPage.HOME else CatalogPage.SEARCH, query = query)
        }
        loadCars(debounce = !submitted && query.isNotBlank())
    }

    private fun saveQuery(query: String) {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            try {
                repository.saveQuery(query)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A local preference failure does not prevent the server search.
            }
        }
    }

    fun retry() {
        val page = mutable.value.page
        if (page.isCatalog) loadCars()
        if (page.showsProfile) loadProfile()
        if (page.loadsRentals) loadRentalPage()
    }

    fun connectionLost() {
        if (restoreJob?.isActive == true) {
            restoreJob?.cancel()
            restoreJob = null
        }
        catalogJob?.cancel()
        profileJob?.cancel()
        rentalLoadJob?.cancel()
        mutable.update {
            it.copy(
                catalogStatus = it.catalogStatus.afterDisconnect(),
                profileStatus = it.profileStatus.afterDisconnect(),
                rental = it.rental.copy(status = it.rental.status.afterDisconnect()),
                notice = null,
            )
        }
    }

    fun reconnect() {
        val current = mutable.value
        if (current.page.isCatalog && restoreJob != null && current.catalogStatus.needsLoad()) loadCars()
        if (current.page.showsProfile && current.profileStatus.needsLoad()) loadProfile()
        if (current.page.loadsRentals && current.rental.status.needsLoad()) loadRentalPage()
    }

    private fun LoadStatus.afterDisconnect() = if (this == LoadStatus.LOADING) LoadStatus.IDLE else this

    private fun LoadStatus.needsLoad() = this == LoadStatus.IDLE || this == LoadStatus.FAILED

    private fun loadCars(debounce: Boolean = false) {
        catalogJob?.cancel()
        val query = mutable.value.query.trim()
        mutable.update { it.copy(catalogStatus = LoadStatus.LOADING, cars = emptyList(), notice = null) }
        catalogJob = viewModelScope.launch {
            if (debounce) delay(350)
            try {
                val cars = repository.cars(query)
                mutable.update { it.copy(cars = cars, catalogStatus = LoadStatus.READY) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutable.update {
                    it.copy(
                        catalogStatus = LoadStatus.FAILED,
                        notice = if (it.page.isCatalog) {
                            if (query.isBlank()) CatalogNotice.LOAD else CatalogNotice.SEARCH
                        } else it.notice,
                    )
                }
            }
        }
    }

    fun settings() = open(CatalogPage.SETTINGS)
    fun profile() = open(CatalogPage.PROFILE)
    fun favorites() = open(CatalogPage.FAVORITES)
    fun addCar() = open(CatalogPage.ADD_CAR)

    fun bookings() {
        val page = mutable.value.page
        if (page != CatalogPage.SETTINGS && page != CatalogPage.RENTAL_SUCCESS) return
        bookingsOrigin = if (page == CatalogPage.RENTAL_SUCCESS) CatalogPage.HOME else CatalogPage.SETTINGS
        if (page == CatalogPage.RENTAL_SUCCESS) {
            if (mutable.value.query.isNotEmpty()) saveQuery("")
            mutable.update { it.copy(query = "") }
        }
        open(CatalogPage.BOOKINGS)
    }

    private fun open(page: CatalogPage) {
        val current = mutable.value
        if (current.rental.busy || current.page == page) return
        showPage(page)
        if (page.showsProfile && current.profileStatus.needsLoad()) loadProfile()
    }

    private fun showPage(
        page: CatalogPage,
        car: Car? = null,
        period: RentalPeriod? = null,
        bookingId: Long? = null,
    ) {
        rentalLoadJob?.cancel()
        bookingRequestId = null
        mutable.update {
            it.copy(
                page = page, selectedCar = car, notice = null,
                fromFavorites = page == CatalogPage.DETAILS && carOrigin == CatalogPage.FAVORITES,
                rental = RentalState(period = period, bookingId = bookingId),
            )
        }
        if (page.loadsRentals) loadRentalPage()
    }

    fun openCar(car: Car, page: CatalogPage) {
        val current = mutable.value
        if (!current.page.isList || current.rental.busy) return
        require(page == CatalogPage.DETAILS || page == CatalogPage.RENTAL)
        carOrigin = current.page
        if (page == CatalogPage.RENTAL) openRental(car, current.page) else showPage(page, car)
    }

    fun rentSelectedCar() {
        val current = mutable.value
        if (current.page != CatalogPage.DETAILS || current.rental.busy) return
        openRental(current.rental.offer?.car ?: return, CatalogPage.DETAILS)
    }

    private fun openRental(car: Car, origin: CatalogPage) {
        rentalOrigin = origin
        val start = RentalSchedule.firstAvailableDay(clock.instant())
        showPage(CatalogPage.RENTAL, car, RentalPeriod(start, start.plusDays(1)))
    }

    fun back(): Boolean {
        val current = mutable.value
        if (current.rental.busy) return true
        when (current.page) {
            CatalogPage.HOME -> return false
            CatalogPage.SEARCH, CatalogPage.SETTINGS, CatalogPage.FAVORITES, CatalogPage.RENTAL_SUCCESS -> home()
            CatalogPage.PROFILE, CatalogPage.ADD_CAR -> settings()
            CatalogPage.BOOKINGS -> if (bookingsOrigin == CatalogPage.HOME) home() else settings()
            CatalogPage.BOOKING_DETAILS -> showPage(CatalogPage.BOOKINGS)
            CatalogPage.DETAILS -> showPage(carOrigin)
            CatalogPage.RENTAL -> if (rentalOrigin == CatalogPage.DETAILS) {
                showPage(CatalogPage.DETAILS, current.selectedCar)
            } else {
                showPage(rentalOrigin)
            }
        }
        return true
    }

    private fun loadRentalPage() {
        val current = mutable.value
        val page = current.page
        if (!page.loadsRentals || current.rental.busy) return
        rentalLoadJob?.cancel()
        updateRental { copy(status = LoadStatus.LOADING) }
        rentalLoadJob = viewModelScope.launch {
            try {
                when (page) {
                    CatalogPage.DETAILS, CatalogPage.RENTAL -> {
                        val carId = requireNotNull(current.selectedCar).id
                        val offer = rentals.offer(carId)
                        if (page == CatalogPage.DETAILS) {
                            val favorite = rentals.isFavorite(carId)
                            updateRental { copy(offer = offer, favorite = favorite) }
                        } else {
                            val needsDriver = !rentals.hasDriverProfile()
                            updateRental {
                                copy(offer = offer, driver = if (needsDriver) driver ?: RentalDriver("", "") else null)
                            }
                        }
                    }
                    CatalogPage.FAVORITES -> {
                        val favorites = rentals.favorites()
                        updateRental { copy(favorites = favorites) }
                    }
                    CatalogPage.BOOKINGS -> {
                        val bookings = rentals.bookings()
                        updateRental { copy(bookings = bookings) }
                    }
                    CatalogPage.BOOKING_DETAILS -> {
                        val booking = rentals.booking(requireNotNull(current.rental.bookingId))
                        updateRental { copy(booking = booking) }
                    }
                    else -> return@launch
                }
                updateRental { copy(status = LoadStatus.READY) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutable.update { it.copy(rental = it.rental.copy(status = LoadStatus.FAILED), notice = CatalogNotice.LOAD) }
            }
        }
    }

    fun toggleFavorite() {
        val current = mutable.value
        if (current.page != CatalogPage.DETAILS || current.rental.status != LoadStatus.READY) return
        val car = current.rental.offer?.car ?: return
        val favorite = !current.rental.favorite
        mutateRental(if (favorite) CatalogNotice.FAVORITE else CatalogNotice.UNFAVORITE) {
            rentals.setFavorite(car.id, favorite)
            updateRental { copy(favorite = favorite) }
        }
    }

    fun changeRentalDates(start: LocalDate, end: LocalDate) {
        val current = mutable.value
        if (current.page != CatalogPage.RENTAL || current.rental.busy) return
        val period = RentalPeriod(start, end)
        if (!period.isValid(clock.instant())) {
            mutable.update { it.copy(notice = CatalogNotice.RENTAL_DATES) }
            return
        }
        if (current.rental.period != period) {
            bookingRequestId = null
            updateRental { copy(period = period) }
        }
    }

    fun changeDriver(driver: RentalDriver) {
        val current = mutable.value
        if (current.page != CatalogPage.RENTAL || current.rental.busy ||
            current.rental.driver == null || current.rental.driver == driver
        ) return
        bookingRequestId = null
        updateRental { copy(driver = driver) }
    }

    fun book() {
        val current = mutable.value
        if (current.page != CatalogPage.RENTAL || current.rental.status != LoadStatus.READY || current.rental.busy) return
        val offer = current.rental.offer ?: return
        val period = current.rental.period ?: return
        val driver = current.rental.driver
        val existingRequestId = bookingRequestId
        if (existingRequestId == null && !period.isValid(clock.instant())) {
            mutable.update { it.copy(notice = CatalogNotice.RENTAL_DATES) }
            return
        }
        if (driver?.isValid() == false) {
            mutable.update { it.copy(notice = CatalogNotice.DRIVER) }
            return
        }
        val requestId = existingRequestId ?: UUID.randomUUID().toString().also { bookingRequestId = it }
        mutateRental(CatalogNotice.BOOK) {
            rentals.book(offer, period, requestId, driver)
            showPage(CatalogPage.RENTAL_SUCCESS)
        }
    }

    fun openBooking(booking: Booking) {
        if (mutable.value.page != CatalogPage.BOOKINGS || booking.status(clock.instant()) != BookingStatus.ACTIVE) return
        showPage(CatalogPage.BOOKING_DETAILS, bookingId = booking.id)
    }

    fun cancelBooking() {
        val current = mutable.value
        if (current.page != CatalogPage.BOOKING_DETAILS || current.rental.status != LoadStatus.READY) return
        val booking = current.rental.booking?.booking ?: return
        mutateRental(CatalogNotice.CANCEL) {
            rentals.cancelBooking(booking.id)
            showPage(CatalogPage.BOOKINGS)
        }
    }

    private fun mutateRental(fallback: CatalogNotice, action: suspend () -> Unit) {
        if (mutable.value.rental.busy) return
        mutable.update { it.copy(rental = it.rental.copy(busy = true), notice = null) }
        rentalActionJob = viewModelScope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val reason = (failure as? RentalException)?.reason
                val notice = when (reason) {
                    RentalFailure.UNAVAILABLE -> CatalogNotice.CAR_UNAVAILABLE
                    RentalFailure.DATES -> CatalogNotice.RENTAL_DATES
                    RentalFailure.PRICE_CHANGED -> CatalogNotice.PRICE_CHANGED
                    RentalFailure.DRIVER -> CatalogNotice.DRIVER
                    RentalFailure.OVERLAP -> CatalogNotice.OVERLAP
                    RentalFailure.INACTIVE -> CatalogNotice.BOOKING_INACTIVE
                    null -> fallback
                }
                updateRental { copy(busy = false) }
                if (reason == RentalFailure.PRICE_CHANGED || reason == RentalFailure.DRIVER) loadRentalPage()
                if (reason == RentalFailure.INACTIVE) showPage(CatalogPage.BOOKINGS)
                mutable.update { it.copy(notice = notice) }
            } finally {
                updateRental { copy(busy = false) }
            }
        }
    }

    private fun updateRental(change: RentalState.() -> RentalState) =
        mutable.update { it.copy(rental = it.rental.change()) }

    private fun loadProfile() {
        if (profileJob?.isActive == true || mutable.value.uploadingAvatar) return
        mutable.update { it.copy(profileStatus = LoadStatus.LOADING, notice = null) }
        profileJob = viewModelScope.launch {
            try {
                val profile = repository.profile()
                mutable.update { it.copy(profile = profile, profileStatus = LoadStatus.READY) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutable.update {
                    it.copy(
                        profileStatus = LoadStatus.FAILED,
                        notice = if (it.page.showsProfile) CatalogNotice.PROFILE else it.notice,
                    )
                }
            }
        }
    }

    fun changeAvatar(uri: String) {
        val current = mutable.value
        if (current.page != CatalogPage.PROFILE || current.profile == null || current.uploadingAvatar) return
        mutable.update { it.copy(uploadingAvatar = true, notice = null) }
        avatarJob = viewModelScope.launch {
            try {
                val avatar = repository.uploadAvatar(uri)
                mutable.update { it.copy(profile = it.profile?.copy(avatar = avatar)) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutable.update { it.copy(notice = CatalogNotice.AVATAR) }
            } finally {
                if (mutable.value.uploadingAvatar) mutable.update { it.copy(uploadingAvatar = false) }
            }
        }
    }

    fun noticeShown() = mutable.update { it.copy(notice = null) }

    fun reset() {
        listOf(restoreJob, catalogJob, saveJob, profileJob, avatarJob, rentalLoadJob, rentalActionJob).forEach { it?.cancel() }
        restoreJob = null
        carOrigin = CatalogPage.HOME
        rentalOrigin = CatalogPage.HOME
        bookingsOrigin = CatalogPage.SETTINGS
        bookingRequestId = null
        mutable.value = CatalogState()
    }

    companion object {
        const val MAX_QUERY_LENGTH = 120
    }
}
