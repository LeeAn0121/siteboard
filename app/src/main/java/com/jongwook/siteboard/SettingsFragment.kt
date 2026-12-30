package com.jongwook.siteboard

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import com.jongwook.siteboard.databinding.FragmentSettingsBinding

class SettingsFragment : Fragment() {
    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutTop) { v, insets ->
            val statusBars = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            v.updatePadding(top = statusBars.top + (20 * resources.displayMetrics.density).toInt())
            insets
        }

        binding.tvAppearanceName.text = AppAppearance.current(requireContext()).title
        binding.btnAppearanceMenu.setOnClickListener {
            startActivity(Intent(requireContext(), AppearanceSettingsActivity::class.java))
        }
        binding.btnWatermarkMenu.setOnClickListener {
            startActivity(Intent(requireContext(), WatermarkMenuActivity::class.java))
        }
        binding.btnExportCsvMenu.setOnClickListener { exportCsv() }
        binding.btnSettingsBackupMenu.setOnClickListener {
            startActivity(Intent(requireContext(), SettingsBackupActivity::class.java))
        }
        binding.btnCloudBackupMenu.setOnClickListener {
            startActivity(Intent(requireContext(), CloudBackupActivity::class.java))
        }
        binding.btnCapturePrivacyMenu.setOnClickListener {
            startActivity(Intent(requireContext(), CapturePrivacySettingsActivity::class.java))
        }
        binding.btnFieldSettingsMenu.setOnClickListener {
            startActivity(Intent(requireContext(), FieldSettingsActivity::class.java))
        }
        binding.btnAppInfoMenu.setOnClickListener {
            startActivity(Intent(requireContext(), AppInfoActivity::class.java))
        }

        animateMenuRows()
    }

    private fun animateMenuRows() {
        val rows = listOf(
            binding.btnCloudBackupMenu,
            binding.btnSettingsBackupMenu,
            binding.btnExportCsvMenu,
            binding.btnFieldSettingsMenu,
            binding.btnWatermarkMenu,
            binding.btnCapturePrivacyMenu,
            binding.btnAppInfoMenu
        )
        rows.forEachIndexed { index, view ->
            view.alpha = 0f
            view.translationY = 24f
            view.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay((index * 36L))
                .setDuration(320L)
                .setInterpolator(OvershootInterpolator(0.8f))
                .start()
        }
    }

    override fun onResume() {
        super.onResume()
        _binding?.tvAppearanceName?.text = AppAppearance.current(requireContext()).title
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun exportCsv() {
        DataExportManager.showCsvExport(requireActivity())
    }
}
