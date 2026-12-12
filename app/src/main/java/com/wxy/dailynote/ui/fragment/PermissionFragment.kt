package com.wxy.dailynote.ui.fragment

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import com.blankj.utilcode.util.IntentUtils
import com.wxy.dailynote.R
import com.wxy.dailynote.base.BaseVmFragment
import com.wxy.dailynote.databinding.PermissionFragmentBinding
import com.wxy.dailynote.service.BaseAccessibilityService
import com.wxy.dailynote.utils.AccessibilityUtil
import com.wxy.dailynote.utils.RomUtils
import com.wxy.dailynote.utils.clickNoRepeat

class PermissionFragment : BaseVmFragment<PermissionFragmentBinding>() {
    private lateinit var viewModel: PermissionVM
    override fun getLayoutId() = R.layout.permission_fragment

    override fun init(savedInstanceState: Bundle?) {
        initView()
    }

    override fun initViewModel() {
        viewModel = getFragmentViewModel(PermissionVM::class.java)
    }

    override fun initView() {
        binding.vm = viewModel
    }

    override fun onClick() {
        binding.ivBack.setOnClickListener {
            parentFragmentManager.beginTransaction()
                .hide(this)
                .commit()
        }
        binding.rlAccessibility.clickNoRepeat {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            activity?.startActivity(intent)
        }

        binding.rlBgStart.clickNoRepeat {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                !RomUtils.isBackgroundStartAllowed(requireContext())) {
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${requireContext().packageName}"))
            } else {
                IntentUtils.getLaunchAppDetailsSettingsIntent(requireContext().packageName)
            }
            activity?.startActivity(intent)
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.bgStartEnable.set(RomUtils.isBackgroundStartAllowed(requireContext()))
        viewModel.accessibilityEnable.set(AccessibilityUtil.isServiceOn(requireContext(),
            BaseAccessibilityService::class.java.canonicalName?:""))
    }


}
