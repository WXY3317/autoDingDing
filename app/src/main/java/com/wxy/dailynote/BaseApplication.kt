package com.wxy.dailynote

import android.app.Application
import android.content.Context
import cn.vove7.andro_accessibility_api.AccessibilityApi
import com.blankj.utilcode.util.CacheDiskUtils
import com.wxy.dailynote.greendao.DaoMaster
import com.wxy.dailynote.greendao.DaoMaster.DevOpenHelper
import com.wxy.dailynote.greendao.DaoSession
import com.wxy.dailynote.service.BaseAccessibilityService
import com.wxy.dailynote.service.GestureService
import com.wxy.dailynote.utils.Utils

class BaseApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        application = this
        Utils.init(this)
        // Preserve saved settings; seed empty fields from private build defaults.
        val cache = CacheDiskUtils.getInstance()
        if (cache.getString("senderEmail", "").isNullOrBlank() && BuildConfig.DEFAULT_MAIL_SENDER.isNotBlank()) {
            cache.put("senderEmail", BuildConfig.DEFAULT_MAIL_SENDER)
        }
        if (cache.getString("senderAuth", "").isNullOrBlank() && BuildConfig.DEFAULT_MAIL_AUTH.isNotBlank()) {
            cache.put("senderAuth", BuildConfig.DEFAULT_MAIL_AUTH)
        }
        if (Utils.readEmailAddress().isBlank() && BuildConfig.DEFAULT_MAIL_RECEIVER.isNotBlank()) {
            Utils.saveEmailAddress(BuildConfig.DEFAULT_MAIL_RECEIVER)
        }
        initDataBase()

        //辅助服务
        AccessibilityApi.apply {
            BASE_SERVICE_CLS = BaseAccessibilityService::class.java
            GESTURE_SERVICE_CLS = GestureService::class.java
        }
    }

    override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(base)
        application = this
    }

    private fun initDataBase() {
        val helper = DevOpenHelper(this, "DailyNoteRecord.db")
        val db = helper.writableDatabase
        val daoMaster = DaoMaster(db)
        daoSession = daoMaster.newSession()
    }

    companion object {
        @JvmStatic
        var daoSession: DaoSession? = null
            private set

        @Volatile
        var application: BaseApplication? = null
    }
}
