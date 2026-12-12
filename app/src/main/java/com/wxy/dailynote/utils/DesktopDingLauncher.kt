package com.wxy.dailynote.utils

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityNodeInfo
import com.wxy.dailynote.service.BaseAccessibilityService

/** Launches by clicking an exact DingTalk icon on the current home screen. */
object DesktopDingLauncher {
    private val handler = Handler(Looper.getMainLooper())
    private var generation = 0

    @JvmStatic fun launch(context: Context) {
        handler.post {
            val request = ++generation
            fun report(message: String) { PushDiagnostics.execution(context, message) }
            if (!DingLaunchPolicy.isLaunchAllowedNow()) {
                report(DingLaunchPolicy.blockedReason()); return@post
            }
            val service = BaseAccessibilityService.instance
            if (service == null) { report("Accessibility service unavailable"); return@post }
            val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            if (keyguard.isKeyguardLocked) { report("Unlock phone before clicking DingTalk icon"); return@post }
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val homePackage = context.packageManager.resolveActivity(homeIntent, 0)?.activityInfo?.packageName
            if (homePackage == null || !service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)) {
                report("Unable to return to home screen"); return@post
            }
            fun findIcon(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if (node.isVisibleToUser && (node.text?.toString() == "\u9489\u9489" || node.contentDescription?.toString() == "\u9489\u9489")) return node
                for (i in 0 until node.childCount) {
                    val child = node.getChild(i) ?: continue
                    val found = findIcon(child)
                    if (found != null) return found
                }
                return null
            }
            fun attempt(remaining: Int) {
                if (request != generation) return
                if (!DingLaunchPolicy.isLaunchAllowedNow() || keyguard.isKeyguardLocked) {
                    report("Desktop launch blocked by time window or lock screen"); return
                }
                val root = service.rootInActiveWindow
                if (root?.packageName?.toString() == homePackage) {
                    var node = findIcon(root)
                    repeat(4) {
                        val current = node
                        if (current != null && current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                            report("DingTalk desktop icon clicked; check-in not verified"); return
                        }
                        node = current?.parent
                    }
                }
                if (remaining > 0) handler.postDelayed({ attempt(remaining - 1) }, 500)
                else report("DingTalk icon not found on current home screen")
            }
            handler.postDelayed({ attempt(8) }, 600)
        }
    }
}
