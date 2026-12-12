package com.wxy.dailynote.ui

import android.Manifest
import android.content.pm.PackageManager
import android.app.KeyguardManager
import android.os.Build
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import android.view.MenuItem
import android.view.WindowManager
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.viewpager2.widget.ViewPager2
import com.afollestad.materialdialogs.MaterialDialog
import com.blankj.utilcode.util.CacheDiskUtils
import com.blankj.utilcode.util.ImageUtils
import com.blankj.utilcode.util.IntentUtils
import com.blankj.utilcode.util.LogUtils
import com.blankj.utilcode.util.ScreenUtils
import com.blankj.utilcode.util.TimeUtils
import com.gyf.immersionbar.ImmersionBar
import com.wxy.dailynote.AndroidxBaseActivity
import com.wxy.dailynote.R
import com.wxy.dailynote.actions.DingSignAction
import com.wxy.dailynote.adapter.FragAdapter
import com.wxy.dailynote.databinding.ActivityMainBinding
import com.wxy.dailynote.service.BaseAccessibilityService
import com.wxy.dailynote.service.KeepAliveAlarmReceiver
import com.wxy.dailynote.service.PushKeepAliveService
import com.wxy.dailynote.ui.fragment.ScheduleFragment
import com.wxy.dailynote.ui.fragment.SettingsFragment
import com.wxy.dailynote.utils.AccessibilityUtil
import com.wxy.dailynote.utils.Constant
import com.wxy.dailynote.utils.DingLaunchPolicy
import com.wxy.dailynote.utils.MailSender
import com.wxy.dailynote.utils.SendMailUtil
import com.wxy.dailynote.utils.SendMailUtil.createMail
import com.wxy.dailynote.utils.SendMailUtil.send
import com.wxy.dailynote.utils.StatusBarColorUtil
import com.wxy.dailynote.utils.PushDiagnostics
import com.wxy.dailynote.utils.Utils
import com.wxy.dailynote.utils.launchWithExpHandler
import com.wxy.dailynote.utils.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : AndroidxBaseActivity<ActivityMainBinding?>() {
    private var menuItem: MenuItem? = null
    private var pendingCommand: Intent? = null
    private var commandActivityResumed = false
    private val fragmentList: MutableList<Fragment> = ArrayList()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            ContextCompat.startForegroundService(this, Intent(this, PushKeepAliveService::class.java))
        } catch (e: Exception) {
            Log.e("PushKeepAliveService", "Unable to start foreground service", e)
            PushDiagnostics.execution(this, "前台推送服务启动失败：${e.javaClass.simpleName}")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
        this.window.addFlags(
            WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD or
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )
    }

    override fun setupTopBarLayout() {
        StatusBarColorUtil.setColor(this, ContextCompat.getColor(this, R.color.colorAppThemeLight))
        ImmersionBar.with(this).statusBarDarkFont(false).init()
        viewBinding!!.titleView.text = "远程启动钉钉"
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        execAction(intent)
    }

    override fun initData() {
        execAction(intent)
        fragmentList.add(ScheduleFragment())
        fragmentList.add(SettingsFragment())
    }

    private fun execAction(intent: Intent) {
        if (!intent.hasExtra(EXTRA_ACTION)) return
        val action = intent.getStringExtra(EXTRA_ACTION)
        if (ACTION_WAKE_ONLY == action) {
            try {
                KeepAliveAlarmReceiver.scheduleNext(this)
                ContextCompat.startForegroundService(
                    this,
                    Intent(this, PushKeepAliveService::class.java)
                        .setAction(PushKeepAliveService.ACTION_WAKE_RECONNECT)
                )
                PushDiagnostics.execution(this, "设备唤醒成功，保活与长连接服务运行中")
            } catch (e: Exception) {
                PushDiagnostics.execution(this, "唤醒拉起服务失败：${e.javaClass.simpleName}")
            }
            return
        }
        pendingCommand = Intent(intent)
        PushDiagnostics.execution(this, "指令页面已启动")
        if (commandActivityResumed) viewBinding?.root?.post { runPendingCommand() }
    }

    override fun onPostResume() {
        super.onPostResume()
        commandActivityResumed = true
        runPendingCommand()
    }

    override fun onPause() {
        commandActivityResumed = false
        super.onPause()
    }

    private fun runPendingCommand() {
        val command = pendingCommand ?: return
        pendingCommand = null
        val keyguard = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        if (!keyguard.isKeyguardLocked) {
            performCommand(command)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PushDiagnostics.execution(this, "正在请求解除锁屏")
            keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    if (!isFinishing && !isDestroyed) performCommand(command)
                }
                override fun onDismissError() {
                    PushDiagnostics.execution(this@MainActivity, "解除锁屏失败")
                    toast("收到指令，但无法解锁，请检查锁屏显示权限并重试")
                }
                override fun onDismissCancelled() {
                    PushDiagnostics.execution(this@MainActivity, "解除锁屏已取消")
                    toast("已取消解锁，指令未执行")
                }
            })
        } else if (!keyguard.isKeyguardSecure) {
            keyguard.newKeyguardLock("dailyNote:command").disableKeyguard()
            performCommand(command)
        } else {
            toast("收到指令，请先解锁手机后重新发送")
        }
    }

    private fun performCommand(intent: Intent) {
        val action = intent.getStringExtra(EXTRA_ACTION)
        PushDiagnostics.execution(this, "开始执行：$action")
        if (ACTION_SEND_MAIL == action) {
            val emailAddress = Utils.readEmailAddress()
            Log.d("action", "sending email:$emailAddress")
            val emailMessage =
                "如果发送指令1分钟内收到，说明应用正常运行中。" + TimeUtils.getNowString()
            send(emailAddress, emailMessage)
        } else if (ACTION_LAUNCH_DING == action) {
            if (!DingLaunchPolicy.isLaunchAllowedNow()) {
                val reason = DingLaunchPolicy.blockedReason()
                PushDiagnostics.execution(this, reason)
                toast(reason)
                return
            }
            try {
                viewBinding!!.root.postDelayed({
                    if (!DingLaunchPolicy.isLaunchAllowedNow()) {
                        val reason = DingLaunchPolicy.blockedReason()
                        PushDiagnostics.execution(this, reason)
                        toast(reason)
                        return@postDelayed
                    }
                    Log.d("action", "trying to launch dingding")
                    com.wxy.dailynote.utils.DesktopDingLauncher.launch(this)
                }, 2000)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        } else if (ACTION_SCREENSHOT == action) {
            val emailAddress = Utils.readEmailAddress()
            GlobalScope.launch(Dispatchers.IO) {
                delay(2000)
                val screenBitmap = ScreenUtils.screenShot(this@MainActivity, false)
                val temp = filesDir.absolutePath + "screenShot${TimeUtils.getNowString()}.jpg"
                ImageUtils.save(screenBitmap, temp, Bitmap.CompressFormat.JPEG)
                val mailInfo = SendMailUtil.createAttachMail(
                    emailAddress, File(temp),
                    CacheDiskUtils.getInstance().getString("senderEmail", ""),
                    CacheDiskUtils.getInstance().getString("senderAuth", "")
                )
                LogUtils.d(
                    temp,
                    mailInfo.fromAddress,
                    mailInfo.toAddress,
                    mailInfo.attachFile?.absolutePath
                )
                MailSender().sendAccessoryMail(mailInfo)
            }

        }
    }

    public override fun initEvent() {
        viewBinding!!.bottomNavigation.setOnItemSelectedListener { item: MenuItem ->
            val itemId = item.itemId
            if (itemId == R.id.nav_auto_sign) {
                viewBinding!!.mViewPager.currentItem = 0
                viewBinding!!.titleView.text = "定时打卡"
            } else if (itemId == R.id.nav_settings) {
                viewBinding!!.mViewPager.currentItem = 1
                viewBinding!!.titleView.text = "设置"
            }
            false
        }
        val fragmentAdapter = FragAdapter(this, fragmentList)
        viewBinding!!.mViewPager.adapter = fragmentAdapter
        viewBinding!!.mViewPager.offscreenPageLimit = fragmentList.size
        viewBinding!!.mViewPager.registerOnPageChangeCallback(object :
            ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                if (menuItem != null) {
                    menuItem!!.isChecked = false
                } else {
                    viewBinding!!.bottomNavigation.menu.getItem(0).isChecked = false
                }
                menuItem = viewBinding!!.bottomNavigation.menu.getItem(position)
                menuItem!!.isChecked = true
            }
        })
        if (!Utils.isAppAvailable(Constant.DINGDING)) {
            MaterialDialog(this).show {
                title(text = "温馨提醒")
                message(text = "手机没有安装钉钉软件，无法自动打卡")
                positiveButton(text = "退出") {
                    finish()
                }
            }
        }
    }

    @Deprecated("Deprecated in Java", ReplaceWith("moveTaskToBack(false)"))
    override fun onBackPressed() {
        moveTaskToBack(false)
    }

    companion object {
        const val EXTRA_ACTION = "action"
        const val ACTION_SEND_MAIL = "sendMail"
        const val ACTION_LAUNCH_DING = "launchDing"
        const val ACTION_SCREENSHOT = "screenShot"
        const val ACTION_WAKE_ONLY = "wakeOnly"
    }
}
