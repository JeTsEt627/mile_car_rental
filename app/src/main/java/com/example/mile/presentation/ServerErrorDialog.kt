package com.example.mile.presentation

import android.app.Dialog
import android.os.Bundle
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import com.example.mile.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class ServerErrorDialog : DialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        MaterialAlertDialogBuilder(requireContext())
            .setMessage(arguments?.getInt("message") ?: R.string.backend_error)
            .setPositiveButton(android.R.string.ok, null)
            .create()

    companion object {
        fun newInstance(message: Int) = ServerErrorDialog().apply {
            arguments = bundleOf("message" to message)
        }
    }
}
