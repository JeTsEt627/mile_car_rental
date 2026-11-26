package com.example.mile.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mile.domain.Car
import com.example.mile.domain.CatalogRepository
import com.example.mile.domain.MemberProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CatalogPage {
    HOME, SEARCH, FAVORITES, SETTINGS, PROFILE, BOOKINGS, ADD_CAR, DETAILS, RENTAL;

    val isList: Boolean get() = this == HOME || this == SEARCH
    val showsProfile: Boolean get() = this == PROFILE || this == SETTINGS
}

enum class LoadStatus { IDLE, LOADING, READY, FAILED }
enum class CatalogNotice { LOAD, SEARCH, PROFILE, AVATAR }

data class CatalogState(
    val page: CatalogPage = CatalogPage.HOME,
    val query: String = "",
    val cars: List<Car> = emptyList(),
    val catalogStatus: LoadStatus = LoadStatus.IDLE,
    val selectedCar: Car? = null,
    val profile: MemberProfile? = null,
    val profileStatus: LoadStatus = LoadStatus.IDLE,
    val uploadingAvatar: Boolean = false,
    val notice: CatalogNotice? = null,
)

class CatalogViewModel(private val repository: CatalogRepository) : ViewModel() {
    private val mutable = MutableStateFlow(CatalogState())
    val state = mutable.asStateFlow()

    private var restoreJob: Job? = null
    private var catalogJob: Job? = null
    private var saveJob: Job? = null
    private var profileJob: Job? = null
    private var avatarJob: Job? = null
    private var carOrigin = CatalogPage.HOME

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
            if (mutable.value.page.isList) loadCars()
        }
    }

    fun home() {
        val previous = mutable.value
        if (previous.page == CatalogPage.HOME && previous.catalogStatus != LoadStatus.IDLE) return
        restoreJob?.cancel()
        if (previous.query.isNotEmpty()) saveQuery("")
        mutable.update { it.copy(page = CatalogPage.HOME, query = "", selectedCar = null, notice = null) }
        loadCars()
    }

    fun search(text: String, submitted: Boolean) {
        val query = text.take(MAX_QUERY_LENGTH)
        val previous = mutable.value
        if (!previous.page.isList || (!submitted && previous.query == query)) return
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
        if (page.isList) loadCars()
        if (page.showsProfile) loadProfile()
    }

    fun connectionLost() {
        if (restoreJob?.isActive == true) {
            restoreJob?.cancel()
            restoreJob = null
        }
        catalogJob?.cancel()
        profileJob?.cancel()
        mutable.update {
            it.copy(
                catalogStatus = it.catalogStatus.afterDisconnect(),
                profileStatus = it.profileStatus.afterDisconnect(),
                notice = null,
            )
        }
    }

    fun reconnect() {
        val current = mutable.value
        if (current.page.isList && restoreJob != null && current.catalogStatus.needsLoad()) loadCars()
        if (current.page.showsProfile && current.profileStatus.needsLoad()) loadProfile()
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
                        notice = if (it.page.isList) {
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
    fun bookings() = open(CatalogPage.BOOKINGS)
    fun addCar() = open(CatalogPage.ADD_CAR)

    private fun open(page: CatalogPage) {
        if (mutable.value.page == page) return
        mutable.update { it.copy(page = page, selectedCar = null, notice = null) }
        if (page.showsProfile && mutable.value.profileStatus.needsLoad()) {
            loadProfile()
        }
    }

    fun openCar(car: Car, page: CatalogPage) {
        val previous = mutable.value.page
        if (!previous.isList) return
        require(page == CatalogPage.DETAILS || page == CatalogPage.RENTAL)
        carOrigin = previous
        mutable.update { it.copy(page = page, selectedCar = car, notice = null) }
    }

    fun back(): Boolean {
        when (mutable.value.page) {
            CatalogPage.HOME -> return false
            CatalogPage.SEARCH, CatalogPage.SETTINGS, CatalogPage.FAVORITES -> home()
            CatalogPage.PROFILE, CatalogPage.BOOKINGS, CatalogPage.ADD_CAR -> settings()
            CatalogPage.DETAILS, CatalogPage.RENTAL ->
                mutable.update { it.copy(page = carOrigin, selectedCar = null, notice = null) }
        }
        return true
    }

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
        listOf(restoreJob, catalogJob, saveJob, profileJob, avatarJob).forEach { it?.cancel() }
        restoreJob = null
        carOrigin = CatalogPage.HOME
        mutable.value = CatalogState()
    }

    companion object {
        const val MAX_QUERY_LENGTH = 120
    }
}
