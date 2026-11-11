package com.example.mile.presentation

import android.os.Bundle
import android.view.View
import android.net.Uri
import android.content.Intent
import android.widget.ImageView
import android.graphics.BitmapFactory
import androidx.fragment.app.Fragment
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.core.content.FileProvider
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.example.mile.R
import com.example.mile.databinding.FragmentAccountBinding
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

class AccountFragment : Fragment(R.layout.fragment_account) {
    private val model get() = (requireActivity() as MainActivity).account
    private var binding: FragmentAccountBinding? = null
    private val gallery = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            try { requireContext().contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: SecurityException) { }
            selected(uri)
        }
    }
    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success) model.cameraUri?.let { selected(Uri.parse(it)) }
        model.cameraUri = null
    }
    private fun selected(uri: Uri) {
        if (model.state.value.page != AccountPage.STEP3) return
        when (model.photoTarget) {
            "avatar" -> model.form.avatar = uri.toString()
            "license" -> model.form.licensePhoto = uri.toString()
            else -> model.form.passport = uri.toString()
        }
        binding?.let { render(it, model.state.value) }
    }
    private fun photo(target: String) {
        model.photoTarget = target
        MaterialAlertDialogBuilder(requireContext()).setItems(arrayOf(getString(R.string.gallery), getString(R.string.camera))) { _, index ->
            try {
                if (index == 0) gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                else {
                    val dir = File(requireContext().cacheDir, "captures").apply { mkdirs() }
                    val file = File.createTempFile("capture_", ".jpg", dir)
                    val uri = FileProvider.getUriForFile(requireContext(), requireContext().packageName + ".files", file)
                    model.cameraUri = uri.toString(); camera.launch(uri)
                }
            } catch (_: Exception) { model.error(R.string.photo_read_error) }
        }.show()
    }
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = FragmentAccountBinding.bind(view); binding = b
        listOf(b.email to model.form.email, b.password to model.form.password, b.confirmation to model.form.confirmation, b.surname to model.form.surname,
            b.firstName to model.form.name, b.patronymic to model.form.patronymic, b.birth to model.form.birth, b.license to model.form.license, b.issued to model.form.issued).forEach { (input, value) -> input.setText(value) }
        b.consent.isChecked = model.form.consent
        if (model.form.gender.isNotBlank()) b.gender.check(if (model.form.gender == "male") R.id.male else R.id.female)
        fun changed() {
            val f = model.form
            f.email = b.email.text.toString(); f.password = b.password.text.toString(); f.confirmation = b.confirmation.text.toString()
            f.surname = b.surname.text.toString(); f.name = b.firstName.text.toString(); f.patronymic = b.patronymic.text.toString()
            f.birth = b.birth.text.toString(); f.license = b.license.text.toString(); f.issued = b.issued.text.toString()
            buttons(b, model.state.value)
        }
        listOf(b.email,b.password,b.confirmation,b.surname,b.firstName,b.patronymic,b.birth,b.license,b.issued).forEach { it.doAfterTextChanged { changed() } }
        b.consent.setOnCheckedChangeListener { _, checked -> model.form.consent = checked }
        b.gender.setOnCheckedChangeListener { _, id -> model.form.gender = when (id) { R.id.male -> "male"; R.id.female -> "female"; else -> "" }; buttons(b,model.state.value) }
        b.birth.isFocusable = false; b.issued.isFocusable = false
        fun bindDate(picker: MaterialDatePicker<Long>, birth: Boolean) {
            picker.clearOnPositiveButtonClickListeners()
            picker.addOnPositiveButtonClickListener {
                val text = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().format(DateTimeFormatter.ofPattern(if (birth) "MM/dd/uuuu" else "dd/MM/uuuu",Locale.US))
                if (birth) b.birth.setText(text) else b.issued.setText(text)
            }
        }
        @Suppress("UNCHECKED_CAST")
        val restored = childFragmentManager.findFragmentByTag("date") as? MaterialDatePicker<Long>
        restored?.let { bindDate(it, it.arguments?.getBoolean("mile_birth") == true) }
        fun date(birth: Boolean) {
            if (childFragmentManager.findFragmentByTag("date") != null) return
            val picker = MaterialDatePicker.Builder.datePicker().setTitleText(if (birth) R.string.birth else R.string.issued).build()
            picker.requireArguments().putBoolean("mile_birth", birth)
            bindDate(picker, birth)
            picker.show(childFragmentManager, "date")
        }
        b.birth.setOnClickListener { date(true) }; b.issued.setOnClickListener { date(false) }
        b.avatar.setOnClickListener { photo("avatar") }; b.licensePhoto.setOnClickListener { photo("license") }; b.passport.setOnClickListener { photo("passport") }
        b.login.setOnClickListener { if (model.state.value.page == AccountPage.LOGIN) model.login() else model.open(AccountPage.LOGIN) }
        b.signup.setOnClickListener { model.open(AccountPage.STEP1) }; b.google.setOnClickListener { model.google() }
        b.next.setOnClickListener { model.next() }; b.back.setOnClickListener { model.back() }; b.logout.setOnClickListener { model.logout() }
        b.terms.setOnClickListener { MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.terms).setMessage(R.string.terms_body).setPositiveButton(android.R.string.ok,null).show() }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (model.state.value.busy) return
                if (model.state.value.page in setOf(AccountPage.CHOICE,AccountPage.HOME)) requireActivity().finish() else model.back()
            }
        })
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.state.collect { state ->
                    render(b,state)
                    state.error?.let { MaterialAlertDialogBuilder(requireContext()).setMessage(it).setPositiveButton(android.R.string.ok,null).show(); model.acknowledge() }
                    state.url?.let {
                        model.acknowledge()
                        try { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(it))) } catch (_: Exception) { model.error(R.string.account_error) }
                    }
                }
            }
        }
    }
    private fun buttons(b: FragmentAccountBinding, s: AccountState) {
        val f = model.form
        b.login.isEnabled = !s.busy && (s.page != AccountPage.LOGIN || f.email.isNotBlank() && f.password.isNotEmpty())
        b.next.isEnabled = !s.busy && when(s.page) {
            AccountPage.STEP2 -> f.surname.isNotBlank() && f.name.isNotBlank() && f.birth.isNotBlank() && f.gender.isNotBlank()
            AccountPage.STEP3 -> f.license.isNotBlank() && f.issued.isNotBlank() && f.licensePhoto != null && f.passport != null
            else -> true
        }
    }
    private fun render(b: FragmentAccountBinding, s: AccountState) {
        val p = s.page
        if (p == AccountPage.CHOICE && model.form.email.isEmpty() && b.email.text?.isNotEmpty() == true) {
            listOf(b.email,b.password,b.confirmation,b.surname,b.firstName,b.patronymic,b.birth,b.license,b.issued).forEach { it.setText("") }
            b.consent.isChecked = false; b.gender.clearCheck()
        }
        if (p == AccountPage.HOME || p == AccountPage.SUCCESS) {
            b.password.setText(""); b.confirmation.setText("")
        }
        val credentials = p in setOf(AccountPage.LOGIN,AccountPage.STEP1)
        listOf(b.emailBox,b.passwordBox).forEach { it.isVisible = credentials }
        listOf(b.confirmationBox,b.consent,b.terms).forEach { it.isVisible = p == AccountPage.STEP1 }
        listOf(b.surnameBox,b.firstNameBox,b.patronymicBox,b.birthBox,b.gender).forEach { it.isVisible = p == AccountPage.STEP2 }
        listOf(b.licenseBox,b.issuedBox,b.avatar,b.licensePhoto,b.passport).forEach { it.isVisible = p == AccountPage.STEP3 }
        b.logo.setImageResource(if (p == AccountPage.SUCCESS) R.drawable.ic_success else R.drawable.ic_mile)
        b.logo.contentDescription = getString(if (p == AccountPage.SUCCESS) R.string.success_title else R.string.logo_description)
        b.logo.isVisible = p in setOf(AccountPage.CHOICE,AccountPage.SUCCESS,AccountPage.HOME)
        b.login.isVisible = p in setOf(AccountPage.CHOICE,AccountPage.LOGIN)
        b.signup.isVisible = b.login.isVisible; b.google.isVisible = p == AccountPage.LOGIN
        b.logout.isVisible = p == AccountPage.HOME
        b.back.isVisible = p in setOf(AccountPage.LOGIN,AccountPage.STEP1,AccountPage.STEP2,AccountPage.STEP3)
        b.next.isVisible = p in setOf(AccountPage.STEP1,AccountPage.STEP2,AccountPage.STEP3,AccountPage.CONFIRM,AccountPage.SUCCESS)
        b.heading.setText(when(p) {
            AccountPage.CHOICE -> R.string.slogan
            AccountPage.LOGIN -> R.string.login_title
            AccountPage.STEP1 -> R.string.step1
            AccountPage.STEP2 -> R.string.step2
            AccountPage.STEP3 -> R.string.step3
            AccountPage.CONFIRM -> R.string.confirm_title
            AccountPage.SUCCESS -> R.string.success_title
            AccountPage.HOME -> R.string.welcome
        })
        b.explanation.isVisible = p in setOf(AccountPage.CONFIRM,AccountPage.SUCCESS,AccountPage.HOME)
        b.explanation.setText(when(p) { AccountPage.CONFIRM -> R.string.confirm_body; AccountPage.SUCCESS -> R.string.success_body; else -> R.string.home_hint })
        b.progress.isVisible = s.busy
        listOf(b.signup,b.google,b.logout,b.back,b.avatar,b.licensePhoto,b.passport).forEach { it.isEnabled = !s.busy }
        listOf(b.email,b.password,b.confirmation,b.surname,b.firstName,b.patronymic,b.birth,b.license,b.issued,b.consent,b.male,b.female).forEach { it.isEnabled = !s.busy }
        buttons(b,s)
        listOf(b.avatarPreview to model.form.avatar,b.licensePhotoPreview to model.form.licensePhoto,b.passportPreview to model.form.passport).forEach { (image, uri) ->
            image.isVisible = p == AccountPage.STEP3 && uri != null
            if (image.isVisible && image.tag != uri) preview(image,uri!!)
        }
    }
    private fun preview(image: ImageView, uri: String) {
        image.tag = uri
        val resolver = requireContext().contentResolver
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) { resolver.loadThumbnail(Uri.parse(uri),android.util.Size(320,240),null) }
                if (image.tag == uri) image.setImageBitmap(bitmap)
            } catch (_: Exception) { image.setImageResource(R.drawable.ic_mile) }
        }
    }
    override fun onDestroyView() { binding = null; super.onDestroyView() }
}
