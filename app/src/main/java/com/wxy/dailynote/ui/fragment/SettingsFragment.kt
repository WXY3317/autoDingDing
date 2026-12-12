package com.wxy.dailynote.ui.fragment

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.blankj.utilcode.util.IntentUtils
import com.blankj.utilcode.util.ToastUtils
import com.wxy.dailynote.AndroidxBaseFragment
import com.wxy.dailynote.BaseApplication.Companion.daoSession
import com.wxy.dailynote.BuildConfig
import com.wxy.dailynote.R
import com.wxy.dailynote.actions.DingSignAction
import com.wxy.dailynote.databinding.FragmentSettingsBinding
import com.wxy.dailynote.service.IncomingCallReceiver
import com.wxy.dailynote.service.NotificationMonitorService
import com.wxy.dailynote.service.PushKeepAliveService
import com.wxy.dailynote.ui.HistoryRecordActivity
import com.wxy.dailynote.ui.fragment.PushFragment.Companion.newInstance
import com.wxy.dailynote.utils.Constant
import com.wxy.dailynote.utils.DingLaunchPolicy
import com.wxy.dailynote.utils.HeartbeatReporter
import com.wxy.dailynote.utils.PushDiagnostics
import com.wxy.dailynote.utils.Utils
import com.wxy.dailynote.utils.launchWithExpHandler
import com.wxy.dailynote.utils.toast
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Job

class SettingsFragment : AndroidxBaseFragment<FragmentSettingsBinding?>(), View.OnClickListener {
    private var actionJob: Job? = null

    private val phonePermissionLauncher = registerForActivityResult(RequestPermission()) { granted ->
        requireContext().getSharedPreferences(IncomingCallReceiver.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(IncomingCallReceiver.KEY_ENABLED, granted).apply()
        viewBinding?.phoneTriggerCheckBox?.isChecked = granted
        ToastUtils.showShort(if (granted) "来电唤醒已开启" else "未获得电话状态权限，来电唤醒未开启")
    }

    override fun initData() {
        val historyBeanDao = daoSession!!.historyRecordBeanDao
        val emailAddress = Utils.readEmailAddress()
        if (emailAddress != "") {
            viewBinding!!.emailTextView.text = emailAddress
        }
        viewBinding!!.recordSize.text = historyBeanDao.loadAll().size.toString()
        viewBinding!!.appVersion.text = BuildConfig.VERSION_NAME
    }

    private val settingsLauncher =
        registerForActivityResult(StartActivityForResult()) {
            if (isNotificationEnable) {
                startNotificationMonitorService()
            }
        }

    //检测通知监听服务是否被授权
    private val isNotificationEnable: Boolean
        get() {
            val packageNames =
                NotificationManagerCompat.getEnabledListenerPackages(requireContext())
            return packageNames.contains(context?.packageName)
        }

    override fun initEvent() {
        if (!isNotificationEnable) {
            try {
                //打开通知监听设置页面
                val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                settingsLauncher.launch(intent)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        } else {
            startNotificationMonitorService()
        }
        viewBinding!!.phoneTriggerCheckBox.setOnClickListener {
            val enabled = viewBinding!!.phoneTriggerCheckBox.isChecked
            if (enabled && ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.READ_PHONE_STATE)
                != PackageManager.PERMISSION_GRANTED
            ) {
                viewBinding!!.phoneTriggerCheckBox.isChecked = false
                phonePermissionLauncher.launch(Manifest.permission.READ_PHONE_STATE)
            } else {
                requireContext().getSharedPreferences(IncomingCallReceiver.PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putBoolean(IncomingCallReceiver.KEY_ENABLED, enabled).apply()
            }
        }
        viewBinding!!.tvPushDiagnostics.setOnClickListener {
            androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle("运行诊断")
                .setMessage(PushDiagnostics.report(requireContext()))
                .setPositiveButton("关闭", null)
                .setNeutralButton("立即重连云端") { _, _ ->
                    if (!HeartbeatReporter.isConfigured()) {
                        ToastUtils.showShort("当前构建未配置云端连接地址或令牌")
                    } else {
                        try {
                            ContextCompat.startForegroundService(
                                requireContext(),
                                Intent(requireContext(), PushKeepAliveService::class.java)
                                    .setAction(PushKeepAliveService.ACTION_WAKE_RECONNECT)
                            )
                            ToastUtils.showShort("已触发云端 WebSocket 重连，请稍后查看诊断")
                        } catch (e: Exception) {
                            ToastUtils.showShort("重连启动失败：${e.javaClass.simpleName}")
                        }
                    }
                }
                .show()
        }
        viewBinding!!.btnTestLaunchDing.setOnClickListener(this)
        viewBinding!!.emailLayout.setOnClickListener(this)
        viewBinding!!.historyLayout.setOnClickListener(this)
        viewBinding!!.introduceLayout.setOnClickListener(this)
        viewBinding!!.pushLayout.setOnClickListener(this)
        viewBinding!!.testLayout.setOnClickListener(this)
        viewBinding!!.rlVersion.setOnClickListener(this)
        viewBinding!!.permissionLayout.setOnClickListener(this)
    }

    override fun onResume() {
        super.onResume()
        val granted = ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED
        val enabled = requireContext().getSharedPreferences(IncomingCallReceiver.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(IncomingCallReceiver.KEY_ENABLED, false)
        viewBinding?.phoneTriggerCheckBox?.isChecked = granted && enabled
    }

    //切换通知监听器服务
    private fun startNotificationMonitorService() {
        //创建常住通知栏
        Utils.createNotification()
        val pm = requireContext().packageManager
        pm.setComponentEnabledSetting(
            ComponentName(requireContext(), NotificationMonitorService::class.java),
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP
        )
        pm.setComponentEnabledSetting(
            ComponentName(requireContext(), NotificationMonitorService::class.java),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP
        )
        viewBinding!!.noticeCheckBox.isChecked = isNotificationEnable
    }

    @OptIn(DelicateCoroutinesApi::class)
    override fun onClick(v: View) {
        when (v.id) {
            R.id.emailLayout -> {
                parentFragmentManager
                    .beginTransaction()
                    .add(R.id.fragmentContainer, MailConfFragment())
                    .commit()
            }
            R.id.historyLayout -> {
                startActivity(Intent(context, HistoryRecordActivity::class.java))
            }
            R.id.introduceLayout -> {
                Utils.showAlertDialog(
                    activity,
                    "功能介绍",
                    context?.getString(R.string.about),
                    "看完了",
                    true
                )
            }
            R.id.btnTestLaunchDing -> {
                if (!DingLaunchPolicy.isLaunchAllowedNow()) {
                    val reason = DingLaunchPolicy.blockedReason()
                    PushDiagnostics.execution(requireContext(), reason)
                    ToastUtils.showLong(reason)
                } else {
                    context?.let { com.wxy.dailynote.utils.DesktopDingLauncher.launch(it) }
                }
            }
            R.id.pushLayout -> {
                parentFragmentManager
                    .beginTransaction()
                    .replace(R.id.fragmentContainer, newInstance())
                    .commit()
            }
            R.id.rlVersion -> {
                // undone
            }
            R.id.testLayout -> {
                val action = DingSignAction()
                if (actionJob?.isCompleted.let { it != null && !it }) {
                    toast("有正在运行的任务")
                    return
                }
                actionJob = launchWithExpHandler {
                    activity?.let { action.run(it) }
                }
                actionJob?.invokeOnCompletion {
                    Utils.showAlertDialog(
                        activity, "执行日志", action.message.toString(),
                        "确定", true
                    )
                }
            }
            R.id.permissionLayout -> {
                parentFragmentManager
                    .beginTransaction()
                    .replace(R.id.fragmentContainer, PermissionFragment())
                    .commit()
            }
        }
    }

    override fun setupTopBarLayout() {
    }
}
