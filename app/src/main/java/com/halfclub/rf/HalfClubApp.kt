package com.halfclub.rf

import android.app.Application
import com.halfclub.rf.core.storage.SdrPreferences
import com.halfclub.rf.core.usb.UsbRepository

class HalfClubApp : Application() {
    val preferences: SdrPreferences by lazy { SdrPreferences(this) }
    val usbRepository: UsbRepository by lazy { UsbRepository(this) }
}
