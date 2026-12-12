package com.wxy.dailynote.ui.fragment

import android.os.Bundle
import android.util.Patterns
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.blankj.utilcode.util.CacheDiskUtils
import com.blankj.utilcode.util.ToastUtils
import com.wxy.dailynote.databinding.FragmentPushBinding
import com.wxy.dailynote.utils.SendMailUtil
import com.wxy.dailynote.utils.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

open class PushFragment : Fragment() {
    private var binding: FragmentPushBinding? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        binding = FragmentPushBinding.inflate(inflater, container, false)
        return binding!!.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val savedMailTarget = CacheDiskUtils.getInstance().getString("runningMailTarget", "")
        binding!!.etMailTarget.setText(
            savedMailTarget.takeUnless { it.isNullOrBlank() } ?: Utils.readEmailAddress()
        )
        binding!!.ivBack.setOnClickListener {
            parentFragmentManager.beginTransaction()
                .hide(this)
                .commit()
        }
        binding!!.btnMailRunning.setOnClickListener {
            val target = binding!!.etMailTarget.text.toString().trim()
            if (!Patterns.EMAIL_ADDRESS.matcher(target).matches()) {
                ToastUtils.showShort("请填写 B 手机接收邮件的邮箱地址")
                return@setOnClickListener
            }
            val cache = CacheDiskUtils.getInstance()
            if (cache.getString("senderEmail", "").isNullOrBlank() ||
                cache.getString("senderAuth", "").isNullOrBlank()
            ) {
                ToastUtils.showLong("请先在邮箱设置中填写发件邮箱和 SMTP 授权码")
                return@setOnClickListener
            }
            CacheDiskUtils.getInstance().put("runningMailTarget", target)
            binding!!.btnMailRunning.isEnabled = false
            viewLifecycleOwner.lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) {
                    SendMailUtil.sendCustomMail(
                        target,
                        "检测running",
                        "请回复小助手运行状态。"
                    )
                }
                binding?.btnMailRunning?.isEnabled = true
                if (result.isSuccess) {
                    ToastUtils.showLong("检测邮件已发送，等待 B 手机回复")
                } else {
                    ToastUtils.showLong("检测邮件发送失败，请检查邮箱配置和网络")
                }
            }
        }
    }

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }

    companion object {
        @JvmStatic
        fun newInstance(): PushFragment {
            return PushFragment()
        }
    }
}
