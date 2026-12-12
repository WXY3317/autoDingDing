package com.wxy.dailynote.ui.fragment

import androidx.databinding.ObservableBoolean
import com.wxy.dailynote.base.BaseViewModel

class PermissionVM : BaseViewModel() {
    val accessibilityEnable = ObservableBoolean()
    val bgStartEnable = ObservableBoolean()

}