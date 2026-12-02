package com.example.mile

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
import com.example.mile.presentation.CatalogNotice
import com.example.mile.presentation.CatalogPage
import com.example.mile.presentation.CatalogViewModel
import com.example.mile.presentation.LoadStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val repository = FakeCatalogRepository()
    private val now = Instant.parse("2026-12-02T06:00:00Z")
    private lateinit var model: CatalogViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        model = CatalogViewModel(repository, repository, Clock.fixed(now, ZoneOffset.UTC))
    }

    @After
    fun tearDown() {
        model.reset()
        Dispatchers.resetMain()
    }

    @Test
    fun savedSearchIsLoadedFromTheServerAfterRestart() = runTest {
        repository.query = "CAMRY"

        model.start()
        advanceUntilIdle()

        assertEquals(CatalogPage.SEARCH, model.state.value.page)
        assertEquals(listOf("CAMRY"), repository.requests)
        assertEquals(listOf(repository.car), model.state.value.cars)
    }

    @Test
    fun changingSearchCancelsOldRequestAndPersistsLatestInput() = runTest {
        model.start()
        advanceUntilIdle()
        model.search("Cam", submitted = false)
        model.search("Civic", submitted = false)
        advanceTimeBy(400)
        model.search(" Camry ", submitted = false)

        assertEquals(LoadStatus.LOADING, model.state.value.catalogStatus)
        advanceUntilIdle()

        assertEquals(listOf("", "Civic", "Camry"), repository.requests)
        assertEquals(" Camry ", repository.query)
        assertEquals(listOf(repository.car), model.state.value.cars)
    }

    @Test
    fun catalogAndSearchFailuresExposeDifferentMessagesAndRetryTheCurrentQuery() = runTest {
        repository.fail = true
        model.start()
        advanceUntilIdle()
        assertEquals(CatalogNotice.LOAD, model.state.value.notice)

        model.search("Camry", submitted = true)
        advanceUntilIdle()
        assertEquals(CatalogNotice.SEARCH, model.state.value.notice)
        assertEquals(LoadStatus.FAILED, model.state.value.catalogStatus)

        repository.fail = false
        model.retry()
        advanceUntilIdle()

        assertEquals(listOf("", "Camry", "Camry"), repository.requests)
        assertEquals(LoadStatus.READY, model.state.value.catalogStatus)
        assertNull(model.state.value.notice)
    }

    @Test
    fun emptySearchCanReturnToTheFullCatalog() = runTest {
        model.start()
        advanceUntilIdle()
        model.search("Civic", submitted = true)
        advanceUntilIdle()
        assertTrue(model.state.value.cars.isEmpty())

        assertTrue(model.back())
        advanceUntilIdle()

        assertEquals(CatalogPage.HOME, model.state.value.page)
        assertEquals(listOf(repository.car), model.state.value.cars)
        assertEquals("", repository.query)
    }

    @Test
    fun carActionsReturnToTheOriginOfTheSelectedCar() = runTest {
        model.start()
        advanceUntilIdle()
        model.search("Toyota", submitted = true)
        advanceUntilIdle()

        for (page in listOf(CatalogPage.DETAILS, CatalogPage.RENTAL)) {
            model.openCar(repository.car, page)
            assertEquals(page, model.state.value.page)
            assertEquals(repository.car, model.state.value.selectedCar)
            assertTrue(model.back())
            assertEquals(CatalogPage.SEARCH, model.state.value.page)
            assertEquals("Toyota", model.state.value.query)
        }
    }

    @Test
    fun avatarIsUpdatedOnlyAfterSuccessfulUploadAndResetClearsProfile() = runTest {
        model.settings()
        model.profile()
        advanceUntilIdle()
        val old = model.state.value.profile?.avatar

        repository.fail = true
        model.changeAvatar("content://image")
        advanceUntilIdle()
        assertEquals(CatalogNotice.AVATAR, model.state.value.notice)
        assertSame(old, model.state.value.profile?.avatar)

        repository.fail = false
        model.changeAvatar("content://image")
        advanceUntilIdle()
        assertArrayEquals(byteArrayOf(2), model.state.value.profile?.avatar)

        model.reset()
        assertNull(model.state.value.profile)
        assertEquals(CatalogPage.HOME, model.state.value.page)
    }

    @Test
    fun settingsDestinationsReturnToSettings() {
        model.settings()
        model.bookings()
        assertEquals(CatalogPage.BOOKINGS, model.state.value.page)
        assertTrue(model.back())
        assertEquals(CatalogPage.SETTINGS, model.state.value.page)
        model.addCar()
        assertEquals(CatalogPage.ADD_CAR, model.state.value.page)
        assertTrue(model.back())
        assertEquals(CatalogPage.SETTINGS, model.state.value.page)
    }

    @Test
    fun detailsReloadAfterFailureAndFavoriteIsSavedOnlyOnSuccess() = runTest {
        repository.failOffer = true
        model.openCar(repository.car, CatalogPage.DETAILS)
        assertEquals(LoadStatus.LOADING, model.state.value.rental.status)
        advanceUntilIdle()
        assertEquals(LoadStatus.FAILED, model.state.value.rental.status)
        assertEquals(CatalogNotice.LOAD, model.state.value.notice)

        repository.failOffer = false
        model.retry()
        advanceUntilIdle()
        repository.failFavorite = true
        model.toggleFavorite()
        advanceUntilIdle()
        assertFalse(model.state.value.rental.favorite)
        assertEquals(CatalogNotice.FAVORITE, model.state.value.notice)

        repository.failFavorite = false
        model.toggleFavorite()
        advanceUntilIdle()
        assertTrue(model.state.value.rental.favorite)
        model.favorites()
        advanceUntilIdle()
        assertEquals(listOf(repository.car), model.state.value.rental.favorites)
        model.openCar(repository.car, CatalogPage.DETAILS)
        advanceUntilIdle()
        model.toggleFavorite()
        advanceUntilIdle()
        model.rentSelectedCar()
        assertEquals(CatalogPage.RENTAL, model.state.value.page)
        model.back()
        assertEquals(CatalogPage.DETAILS, model.state.value.page)
        model.back()
        advanceUntilIdle()
        assertEquals(CatalogPage.FAVORITES, model.state.value.page)
        assertTrue(model.state.value.rental.favorites.isEmpty())
    }

    @Test
    fun bookingRetryKeepsRequestIdAndSuccessClearsTheCheckoutStack() = runTest {
        model.openCar(repository.car, CatalogPage.RENTAL)
        advanceUntilIdle()
        val start = LocalDate.of(2026, 12, 3)
        assertEquals(RentalPeriod(start, start.plusDays(1)), model.state.value.rental.period)
        model.changeRentalDates(start, start)
        assertEquals(CatalogNotice.RENTAL_DATES, model.state.value.notice)
        model.changeRentalDates(start, start.plusDays(3))

        repository.failBooking = true
        model.book()
        model.book()
        assertTrue(model.back())
        advanceUntilIdle()
        assertEquals(CatalogPage.RENTAL, model.state.value.page)
        assertEquals(CatalogNotice.BOOK, model.state.value.notice)
        assertEquals(1, repository.bookingAttempts.size)

        repository.failBooking = false
        model.book()
        advanceUntilIdle()
        assertEquals(1, repository.bookingAttempts.distinct().size)
        assertEquals(CatalogPage.RENTAL_SUCCESS, model.state.value.page)
        model.bookings()
        advanceUntilIdle()
        assertEquals(CatalogPage.BOOKINGS, model.state.value.page)
        assertEquals(1, model.state.value.rental.bookings.size)
        model.back()
        assertEquals(CatalogPage.HOME, model.state.value.page)
    }

    @Test
    fun priceChangeRefreshesOfferWithoutDiscardingTheDates() = runTest {
        model.openCar(repository.car, CatalogPage.RENTAL)
        advanceUntilIdle()
        val period = model.state.value.rental.period
        repository.offer = repository.offer.copy(deposit = 20_000)
        model.book()
        advanceUntilIdle()

        assertEquals(CatalogPage.RENTAL, model.state.value.page)
        assertEquals(period, model.state.value.rental.period)
        assertEquals(20_000, model.state.value.rental.offer?.deposit)
        assertEquals(CatalogNotice.PRICE_CHANGED, model.state.value.notice)
        assertTrue(repository.bookings().isEmpty())
    }

    @Test
    fun aDriverWithoutAProfileCanSupplyTheirDetailsDuringCheckout() = runTest {
        repository.hasProfile = false
        model.openCar(repository.car, CatalogPage.RENTAL)
        advanceUntilIdle()
        model.book()
        assertEquals(CatalogNotice.DRIVER, model.state.value.notice)
        assertTrue(repository.bookingAttempts.isEmpty())

        val driver = RentalDriver("Иванов Иван", "1234567890")
        model.changeDriver(driver)
        model.book()
        advanceUntilIdle()
        assertEquals(CatalogPage.RENTAL_SUCCESS, model.state.value.page)
        assertEquals(driver, repository.lastDriver)
    }

    @Test
    fun openingAndCancellingActiveBookingRefreshesTheList() = runTest {
        model.openCar(repository.car, CatalogPage.RENTAL)
        advanceUntilIdle()
        model.book()
        advanceUntilIdle()
        model.bookings()
        advanceUntilIdle()
        val active = model.state.value.rental.bookings.single()
        model.openBooking(active)
        advanceUntilIdle()
        assertEquals(active, model.state.value.rental.booking?.booking)
        model.cancelBooking()
        advanceUntilIdle()

        assertEquals(CatalogPage.BOOKINGS, model.state.value.page)
        val cancelled = model.state.value.rental.bookings.single()
        assertEquals(BookingStatus.CANCELLED, cancelled.status(now))
        model.openBooking(cancelled)
        assertEquals(CatalogPage.BOOKINGS, model.state.value.page)
    }

    private class FakeCatalogRepository : CatalogRepository, RentalRepository {
        val car = Car(1, "Toyota", "Camry", 3200, "Автомат", "Бензин", 5, "Москва")
        val requests = mutableListOf<String>()
        var query = ""
        var fail = false
        var offer = RentalOffer(car, 300, 11_000, "")
        var hasProfile = true
        var failOffer = false
        var failFavorite = false
        var failBooking = false
        var lastDriver: RentalDriver? = null
        val bookingAttempts = mutableListOf<String>()
        private var favorite = false
        private var rentalBooking: BookingDetails? = null

        override suspend fun cars(query: String): List<Car> {
            requests += query
            delay(100)
            check(!fail)
            return listOf(car).filter { "${it.make} ${it.model}".contains(query, ignoreCase = true) }
        }

        override suspend fun savedQuery() = query

        override suspend fun saveQuery(query: String) {
            this.query = query
        }

        override suspend fun profile() = MemberProfile("Иван Иванов", "user@example.test", "male", byteArrayOf(1))

        override suspend fun uploadAvatar(uri: String): ByteArray {
            delay(100)
            check(!fail)
            return byteArrayOf(2)
        }

        override suspend fun offer(carId: Long): RentalOffer {
            check(car.id == carId && !failOffer)
            return offer
        }

        override suspend fun isFavorite(carId: Long) = favorite

        override suspend fun favorites() = if (favorite) listOf(car) else emptyList()

        override suspend fun setFavorite(carId: Long, favorite: Boolean) {
            check(!failFavorite)
            this.favorite = favorite
        }

        override suspend fun hasDriverProfile() = hasProfile

        override suspend fun book(offer: RentalOffer, period: RentalPeriod, requestId: String, driver: RentalDriver?) {
            bookingAttempts += requestId
            check(!failBooking)
            if (offer != this.offer) throw RentalException(RentalFailure.PRICE_CHANGED)
            lastDriver = driver
            rentalBooking = BookingDetails(
                Booking(1, car.make, car.model, period, false), car.pickupAddress, offer.price(period),
                driver ?: RentalDriver("Иванов Иван", "1234567890"),
            )
        }

        override suspend fun bookings() = listOfNotNull(rentalBooking?.booking)

        override suspend fun booking(id: Long) = checkNotNull(rentalBooking).also { check(it.booking.id == id) }

        override suspend fun cancelBooking(id: Long) {
            rentalBooking = booking(id).let { it.copy(booking = it.booking.copy(cancelled = true)) }
        }
    }
}
