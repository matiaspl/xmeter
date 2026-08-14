package com.mstarzak.xmeter

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.mstarzak.xmeter.ui.XMeterApp
import com.mstarzak.xmeter.ui.theme.XMeterTheme

class MainActivity : ComponentActivity() {
    private val meterViewModel: MeterViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            XMeterTheme {
                XMeterApp(meterViewModel)
            }
        }
        if (intent?.action == android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            meterViewModel.rescan()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        meterViewModel.rescan()
    }

    override fun onStart() {
        super.onStart()
        meterViewModel.setActive(true)
    }

    override fun onStop() {
        meterViewModel.setActive(false)
        super.onStop()
    }
}
