package com.example.mile.presentation

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import com.example.mile.R
import com.example.mile.databinding.FragmentOnboardingBinding
import com.example.mile.databinding.FragmentSlideBinding
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

class OnboardingFragment : Fragment(R.layout.fragment_onboarding) {
    private var pager: ViewPager2? = null
    private var callback: ViewPager2.OnPageChangeCallback? = null
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentOnboardingBinding.bind(view)
        val model = (requireActivity() as MainActivity).model
        fun updatePage(position: Int) {
            model.page = position
            binding.indicator.text = getString(R.string.page_indicator, position + 1)
            binding.next.setText(if (position == 2) R.string.go else R.string.next)
        }
        binding.pager.adapter = object : FragmentStateAdapter(this) {
            override fun getItemCount() = 3
            override fun createFragment(position: Int) = SlideFragment().apply { arguments = bundleOf("position" to position) }
        }
        binding.pager.setCurrentItem(model.page, false)
        updatePage(model.page)
        callback = object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) { updatePage(position) }
        }.also { binding.pager.registerOnPageChangeCallback(it) }
        pager = binding.pager
        binding.skip.setOnClickListener { model.finishOnboarding() }
        binding.next.setOnClickListener {
            if (binding.pager.currentItem < 2) binding.pager.currentItem += 1 else model.finishOnboarding()
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.state.collect { state ->
                    binding.progress.isVisible = state.busy
                    binding.next.isEnabled = !state.busy
                    binding.skip.isEnabled = !state.busy
                    binding.pager.isUserInputEnabled = !state.busy
                    binding.error.isVisible = state.error != null
                    binding.error.text = state.error?.let { getString(it.messageResource()) }
                }
            }
        }
    }
    override fun onDestroyView() {
        callback?.let { pager?.unregisterOnPageChangeCallback(it) }
        pager?.adapter = null
        callback = null; pager = null
        super.onDestroyView()
    }
}
class SlideFragment : Fragment(R.layout.fragment_slide) {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val index = requireArguments().getInt("position").coerceIn(0, 2)
        FragmentSlideBinding.bind(view).apply {
            title.setText(listOf(R.string.title_1, R.string.title_2, R.string.title_3)[index])
            body.setText(listOf(R.string.body_1, R.string.body_2, R.string.body_3)[index])
            art.setImageResource(listOf(R.drawable.art_1, R.drawable.art_2, R.drawable.art_3)[index])
        }
    }
}
