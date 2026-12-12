package com.wxy.dailynote

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import com.blankj.utilcode.util.ScreenUtils
import com.wxy.dailynote.utils.HeartbeatReporter
import com.wxy.dailynote.utils.SendMailUtil
import com.wxy.dailynote.utils.Utils

class BatteryLevelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (Intent.ACTION_BATTERY_LOW == action) {
            val emailAddress = Utils.readEmailAddress()
            val manager = context.getSystemService(AndroidxBaseActivity.BATTERY_SERVICE) as BatteryManager
            val curBatteryCurrent = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            val curBattery = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val deviceId = HeartbeatReporter.deviceId(context)
            val screenLock = ScreenUtils.isScreenLock()
            val message = "警告！低电量！设备ID: $deviceId 是否锁屏：$screenLock " +
                "当前电流：$curBatteryCurrent mA  当前电量百分比：$curBattery %"
            SendMailUtil.send(emailAddress, message)
        }
    }
}
