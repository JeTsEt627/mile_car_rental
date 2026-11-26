package com.example.mile

import com.example.mile.domain.Car
import com.example.mile.domain.CatalogRepository
import com.example.mile.domain.MemberProfile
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

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val repository = FakeCatalogRepository()
    private lateinit var model: CatalogViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        model = CatalogViewModel(repository)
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

    private class FakeCatalogRepository : CatalogRepository {
        val car = Car(1, "Toyota", "Camry", 3200, "Автомат", "Бензин", 5, "Москва")
        val requests = mutableListOf<String>()
        var query = ""
        var fail = false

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
    }
}
