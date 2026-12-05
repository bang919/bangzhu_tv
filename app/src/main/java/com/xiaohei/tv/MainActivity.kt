package com.xiaohei.tv

import android.os.Bundle
import android.os.Build
import android.graphics.Color
import android.app.UiModeManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.lifecycleScope
import com.xiaohei.tv.clash.observeVpnSchedule
import com.xiaohei.tv.ui.XiaoheiTvApp
import com.xiaohei.tv.ui.theme.XiaoheiTheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job

// Compose's TV default pivots the focused item to 30% of the viewport, which makes rows jump
// on every focus move; use minimal scrolling instead.
private val MinimalBringIntoViewSpec = object : BringIntoViewSpec {}

@OptIn(ExperimentalFoundationApi::class)
class MainActivity : ComponentActivity() {
    internal val isTvDevice: Boolean by lazy {
        (BuildConfig.DEBUG && intent.getBooleanExtra("simulate_tv", false)) ||
            (getSystemService(Context.UI_MODE_SERVICE) as UiModeManager).currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    }
    internal var keyEventObserver: ((keyCode: Int, repeatCount: Int) -> Unit)? = null
    internal var playerBackHandler: (() -> Unit)? = null
    private var vpnScheduleJob: Job? = null

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val playerBack = playerBackHandler
        if (event.keyCode == KeyEvent.KEYCODE_BACK && playerBack != null) {
            // Handle TV Back before a focused view or the system can consume it.
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) playerBack()
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            keyEventObserver?.invoke(event.keyCode, event.repeatCount)
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isTv = isTvDevice
        requestedOrientation = if (isTv) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        WindowCompat.setDecorFitsSystemWindows(window, !isTv)
        window.navigationBarColor = Color.BLACK
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightNavigationBars = false
        if (isTv) WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            XiaoheiTheme {
                CompositionLocalProvider(
                    LocalBringIntoViewSpec provides MinimalBringIntoViewSpec,
                ) {
                    XiaoheiTvApp(viewModel())
                }
            }
        }
        (application as XiaoheiApp).container.gaze.attach(this)
    }

    override fun onStart() {
        super.onStart()
        val container = (application as XiaoheiApp).container
        container.clash.setAppInForeground(true)
        vpnScheduleJob = lifecycleScope.launch {
            observeVpnSchedule(this@MainActivity, container.settings, container.clash)
        }
    }

    override fun onResume() {
        super.onResume()
        (application as XiaoheiApp).container.gaze.resume()
    }

    override fun onPause() {
        (application as XiaoheiApp).container.gaze.pause()
        super.onPause()
    }

    override fun onStop() {
        (application as XiaoheiApp).container.clash.setAppInForeground(false)
        vpnScheduleJob?.cancel()
        vpnScheduleJob = null
        super.onStop()
    }

    override fun onDestroy() {
        (application as XiaoheiApp).container.gaze.detach(this)
        super.onDestroy()
    }
}
