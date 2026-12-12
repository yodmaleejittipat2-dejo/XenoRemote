package com.jittipat.xenoremote

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels

class MainActivity : ComponentActivity() {
    private val vm: RemoteVM by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { XenoApp(vm) }
    }

    override fun onStart() { super.onStart(); vm.onForeground(true) }
    override fun onStop() { super.onStop(); vm.onForeground(false) }

    // ปุ่มเพิ่ม/ลดเสียงของมือถือ = คุมเสียงทีวี (ตอนอยู่หน้ารีโมต)
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (vm.screen == Screen.REMOTE) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> { vm.key(Key.VOL_UP); return true }
                KeyEvent.KEYCODE_VOLUME_DOWN -> { vm.key(Key.VOL_DOWN); return true }
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}
