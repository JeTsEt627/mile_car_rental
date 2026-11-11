package com.example.mile.presentation

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.mile.R
import com.example.mile.databinding.FragmentMessageBinding
import com.example.mile.domain.Screen
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

class MessageFragment : Fragment(R.layout.fragment_message) {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentMessageBinding.bind(view)
        val model = (requireActivity() as MainActivity).model
        val screen = Screen.valueOf(requireArguments().getString("screen")!!)
        with(binding) {
            when (screen) {
                Screen.CONNECTION -> {
                    art.setImageResource(R.drawable.ic_offline)
                    art.contentDescription = getString(R.string.no_connection)
                    title.setText(R.string.no_connection); body.setText(R.string.connection_hint)
                    action.setOnClickListener { model.retry() }
                }
                Screen.AUTH -> {
                    title.setText(R.string.slogan); body.setText(R.string.lab2_hint)
                    action.setText(R.string.close); action.setOnClickListener { requireActivity().finish() }
                }
                Screen.HOME -> {
                    title.setText(R.string.welcome); body.setText(R.string.home_hint)
                    action.setText(R.string.close); action.setOnClickListener { requireActivity().finish() }
                }
                else -> { action.isVisible = false; body.isVisible = false }
            }
            viewLifecycleOwner.lifecycleScope.launch {
                viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    model.state.collect { state ->
                        if (state.screen == screen) {
                            progress.isVisible = state.busy || screen == Screen.SPLASH
                            action.isEnabled = !state.busy
                            error.isVisible = state.error != null
                            error.text = state.error?.let { getString(it.messageResource()) }
                        }
                    }
                }
            }
        }
    }
    companion object { fun newInstance(screen: Screen) = MessageFragment().apply { arguments = bundleOf("screen" to screen.name) } }
}
fun EntryError.messageResource() = when (this) {
    EntryError.OFFLINE -> R.string.still_offline
    EntryError.BACKEND -> R.string.backend_error
    EntryError.STORAGE -> R.string.storage_error
}
