package com.example.mile.presentation

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.provider.Settings
import android.text.InputFilter
import android.view.View
import android.widget.ImageView
import android.widget.EditText
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.appcompat.widget.SearchView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.mile.R
import com.example.mile.databinding.FragmentCatalogBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

class CatalogFragment : Fragment(R.layout.fragment_catalog) {
    private val host get() = requireActivity() as MainActivity
    private val model get() = host.catalog
    private val account get() = host.account

    private val pickAvatar = registerForActivityResult(PickVisualMedia()) { uri ->
        uri?.let { model.changeAvatar(it.toString()) }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentCatalogBinding.bind(view)
        val list = binding.catalogList
        val adapter = CarAdapter { car, page ->
            hideKeyboard(list.carSearch)
            model.openCar(car, page)
        }
        list.carCards.layoutManager = LinearLayoutManager(requireContext())
        list.carCards.adapter = adapter

        val rental = RentalViews(this, binding, model)
        // MainActivity already applies system bar padding to the fragment container.
        ViewCompat.setOnApplyWindowInsetsListener(binding.catalogTabs) { _, insets -> insets }
        ViewCompat.setOnApplyWindowInsetsListener(view) { _, insets ->
            binding.catalogTabs.isVisible = model.state.value.page.showsTabs && !insets.isVisible(WindowInsetsCompat.Type.ime())
            insets
        }

        bindSearch(list.carSearch)
        bindSettings(binding)
        binding.catalogBack.setOnClickListener {
            hideKeyboard(list.carSearch)
            model.back()
        }
        list.catalogRetry.setOnClickListener { model.retry() }
        binding.catalogTabs.setOnItemSelectedListener { item ->
            if (account.state.value.busy || model.state.value.rental.busy) return@setOnItemSelectedListener false
            hideKeyboard(list.carSearch)
            openTab(item.itemId)
            true
        }
        binding.catalogTabs.setOnItemReselectedListener { item ->
            if (!account.state.value.busy && !model.state.value.rental.busy) {
                hideKeyboard(list.carSearch)
                openTab(item.itemId)
            }
        }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (account.state.value.busy) return
                hideKeyboard(list.carSearch)
                if (!model.back()) requireActivity().finish()
            }
        })

        model.start()
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    model.state.collect { state ->
                        render(binding, adapter, state, account.state.value.busy)
                        rental.render(state)
                    }
                }
                launch {
                    account.state.collect { state ->
                        renderMember(binding, model.state.value, state.busy)
                    }
                }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                launch {
                    model.state.collect { state ->
                        state.notice?.let { showError(it.message()) }
                        if (state.notice != null) model.noticeShown()
                    }
                }
                launch {
                    account.state.collect { state ->
                        state.error?.let { showError(it) }
                        if (state.error != null) account.acknowledge()
                    }
                }
            }
        }
    }

    private fun openTab(itemId: Int) {
        when (itemId) {
            R.id.tab_home -> model.home()
            R.id.tab_favorites -> model.favorites()
            R.id.tab_settings -> model.settings()
        }
    }

    private fun bindSearch(search: SearchView) {
        val text = search.findViewById<EditText>(androidx.appcompat.R.id.search_src_text)
        text.filters = text.filters + InputFilter.LengthFilter(CatalogViewModel.MAX_QUERY_LENGTH)
        text.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary))
        text.setHintTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary))
        val iconColor = ContextCompat.getColor(requireContext(), R.color.text_secondary)
        listOf(androidx.appcompat.R.id.search_mag_icon, androidx.appcompat.R.id.search_close_btn).forEach { id ->
            search.findViewById<ImageView>(id).setColorFilter(iconColor)
        }
        search.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextChange(newText: String): Boolean {
                model.search(newText, submitted = false)
                return true
            }

            override fun onQueryTextSubmit(query: String): Boolean {
                model.search(query, submitted = true)
                hideKeyboard(search)
                return true
            }
        })
    }

    private fun hideKeyboard(search: SearchView) {
        WindowInsetsControllerCompat(host.window, search).hide(WindowInsetsCompat.Type.ime())
        search.clearFocus()
    }

    private fun bindSettings(binding: FragmentCatalogBinding) = with(binding.catalogMember) {
        profileLink.setOnClickListener { model.profile() }
        bookings.setOnClickListener { model.bookings() }
        addCar.setOnClickListener { model.addCar() }
        profileAvatar.setOnClickListener { openAvatarPicker() }
        changeAvatar.setOnClickListener { openAvatarPicker() }
        profileLogout.setOnClickListener { account.logout() }
        memberRetry.setOnClickListener { model.retry() }
        theme.setOnClickListener { showDialog(R.string.catalog_theme, R.string.catalog_theme_current) }
        help.setOnClickListener { showDialog(R.string.catalog_help, R.string.catalog_help_body) }
        notifications.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().packageName))
            } catch (_: ActivityNotFoundException) {
                showDialog(R.string.catalog_notifications, R.string.catalog_notifications_unavailable)
            }
        }
        invite.setOnClickListener {
            val share = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, getString(R.string.catalog_invite_text))
            startActivity(Intent.createChooser(share, getString(R.string.catalog_invite)))
        }
    }

    private fun openAvatarPicker() {
        try {
            pickAvatar.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
        } catch (_: ActivityNotFoundException) {
            showError(R.string.catalog_avatar_error)
        }
    }

    private fun render(binding: FragmentCatalogBinding, adapter: CarAdapter, state: CatalogState, signingOut: Boolean) {
        val page = state.page
        binding.catalogTitle.setText(when (page) {
            CatalogPage.HOME -> R.string.app_name
            CatalogPage.SEARCH -> R.string.catalog_search_results
            CatalogPage.SETTINGS -> R.string.catalog_settings
            CatalogPage.PROFILE -> R.string.catalog_profile
            CatalogPage.FAVORITES -> R.string.catalog_favorites
            CatalogPage.BOOKINGS -> R.string.catalog_bookings
            CatalogPage.ADD_CAR -> R.string.catalog_add_car
            CatalogPage.DETAILS -> R.string.catalog_details
            CatalogPage.RENTAL -> R.string.catalog_rental
            CatalogPage.RENTAL_SUCCESS -> R.string.rental_success_title
            CatalogPage.BOOKING_DETAILS -> R.string.catalog_bookings
        })
        if (page == CatalogPage.BOOKING_DETAILS && state.rental.bookingId != null) {
            binding.catalogTitle.text = getString(R.string.rental_booking_title, state.rental.bookingId)
        }
        binding.catalogBack.isVisible = page !in setOf(
            CatalogPage.HOME, CatalogPage.SETTINGS, CatalogPage.FAVORITES, CatalogPage.RENTAL_SUCCESS,
        )
        binding.catalogBack.isEnabled = !signingOut && !state.rental.busy
        val imeVisible = ViewCompat.getRootWindowInsets(binding.root)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        binding.catalogTabs.isVisible = page.showsTabs && !imeVisible
        val tab = when (page) {
            CatalogPage.SETTINGS, CatalogPage.PROFILE, CatalogPage.BOOKINGS, CatalogPage.ADD_CAR,
            CatalogPage.BOOKING_DETAILS -> R.id.tab_settings
            CatalogPage.FAVORITES -> R.id.tab_favorites
            CatalogPage.DETAILS -> if (state.fromFavorites) R.id.tab_favorites else R.id.tab_home
            else -> R.id.tab_home
        }
        binding.catalogTabs.menu.findItem(tab).isChecked = true

        binding.catalogList.root.isVisible = page.isList
        binding.catalogMember.root.isVisible = page.showsProfile

        when {
            page.isList -> renderList(binding, adapter, state)
            page.showsProfile -> renderMember(binding, state, signingOut)
        }
    }

    private fun renderList(binding: FragmentCatalogBinding, adapter: CarAdapter, state: CatalogState) =
        with(binding.catalogList) {
            val favorites = state.page == CatalogPage.FAVORITES
            carSearch.isVisible = !favorites
            if (!favorites && carSearch.query.toString() != state.query) carSearch.setQuery(state.query, false)
            catalogHeading.isVisible = state.page == CatalogPage.HOME
            val status = if (favorites) state.rental.status else state.catalogStatus
            val cars = if (favorites) state.rental.favorites else state.cars
            val loading = status in setOf(LoadStatus.IDLE, LoadStatus.LOADING)
            val failed = status == LoadStatus.FAILED
            val searching = state.page == CatalogPage.SEARCH
            val showList = !loading && !failed && cars.isNotEmpty()
            adapter.submitList(cars)
            carCards.isVisible = showList
            catalogStatus.isVisible = !showList
            catalogProgress.isVisible = loading
            catalogRetry.isVisible = failed
            catalogMessage.isVisible = !loading
            catalogMessage.setText(when {
                failed && searching -> R.string.catalog_search_error
                failed -> R.string.catalog_load_error
                searching -> R.string.catalog_empty_search
                favorites -> R.string.rental_favorites_empty
                else -> R.string.catalog_unavailable
            })
        }

    private fun renderMember(binding: FragmentCatalogBinding, state: CatalogState, signingOut: Boolean) =
        with(binding.catalogMember) {
            val isProfile = state.page == CatalogPage.PROFILE
            profilePanel.isVisible = isProfile
            settingsPanel.isVisible = state.page == CatalogPage.SETTINGS
            val profile = state.profile
            val name = profile?.name?.takeIf(String::isNotBlank) ?: getString(R.string.catalog_member)
            val email = profile?.email ?: getString(R.string.catalog_email_missing)
            settingsName.text = name
            settingsEmail.text = profile?.email.orEmpty()
            profileName.text = name
            profileEmail.text = email
            bindAvatar(settingsAvatar, profile?.avatar)
            bindAvatar(profileAvatar, profile?.avatar)
            profileGenderRow.isVisible = profile?.gender in setOf("male", "female")
            profileGender.setText(if (profile?.gender == "female") R.string.female else R.string.male)
            memberProgress.isVisible = state.profileStatus == LoadStatus.LOADING || state.uploadingAvatar || signingOut
            val failed = state.profileStatus == LoadStatus.FAILED
            memberError.isVisible = failed
            memberRetry.isVisible = failed && !signingOut
            val canPick = profile != null && !state.uploadingAvatar && !signingOut
            profileAvatar.isEnabled = canPick
            changeAvatar.isEnabled = canPick
            profileLogout.isEnabled = !signingOut && !state.uploadingAvatar
        }

    private fun bindAvatar(image: ImageView, bytes: ByteArray?) {
        if (image.tag === bytes) return
        image.tag = bytes
        if (bytes == null) {
            image.scaleType = ImageView.ScaleType.CENTER_INSIDE
            image.setImageResource(R.drawable.ic_catalog_person)
        } else {
            image.scaleType = ImageView.ScaleType.CENTER_CROP
            image.setImageBitmap(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
        }
    }

    private fun CatalogNotice.message() = when (this) {
        CatalogNotice.LOAD -> R.string.catalog_load_error
        CatalogNotice.SEARCH -> R.string.catalog_search_error
        CatalogNotice.PROFILE -> R.string.catalog_profile_error
        CatalogNotice.AVATAR -> R.string.catalog_avatar_error
        CatalogNotice.FAVORITE -> R.string.rental_favorite_error
        CatalogNotice.UNFAVORITE -> R.string.rental_unfavorite_error
        CatalogNotice.BOOK -> R.string.rental_request_error
        CatalogNotice.CANCEL -> R.string.rental_cancel_error
        CatalogNotice.CAR_UNAVAILABLE -> R.string.rental_unavailable_error
        CatalogNotice.RENTAL_DATES -> R.string.rental_date_error
        CatalogNotice.PRICE_CHANGED -> R.string.rental_price_error
        CatalogNotice.DRIVER -> R.string.rental_driver_error
        CatalogNotice.OVERLAP -> R.string.rental_overlap_error
        CatalogNotice.BOOKING_INACTIVE -> R.string.rental_inactive_error
    }

    private fun showError(message: Int) {
        if (childFragmentManager.findFragmentByTag("catalog_error") == null) {
            ServerErrorDialog.newInstance(message).show(childFragmentManager, "catalog_error")
        }
    }

    private fun showDialog(title: Int, message: Int) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}
