package studio.touchline.football

import android.annotation.SuppressLint
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.badlogic.gdx.backends.android.AndroidApplication
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration
import studio.touchline.core.MatchLength

class MatchActivity : AndroidApplication() {
    private lateinit var scene: MatchScene
    private val app get() = application as FootballApp
    private var mode = Mode.LOCAL
    private var backCallback: OnBackInvokedCallback? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = intent.getStringExtra(MODE)?.let { runCatching { Mode.valueOf(it) }.getOrNull() } ?: Mode.LOCAL
        if (mode != Mode.LOCAL && app.nearby.state.value.status != LinkStatus.CONNECTED) {
            finish()
            return
        }
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC)
        val duration = intent.getIntExtra(DURATION, MatchLength.DEFAULT)
            .takeIf(MatchLength::valid) ?: MatchLength.DEFAULT
        if (BuildConfig.DEBUG) {
            intent.getStringExtra(LatencyTrace.EXTRA)
                ?.filter { it.isLetterOrDigit() || it == '_' || it == '-' }?.take(48)
                ?.takeIf { it.isNotEmpty() }?.let { label ->
                    app.latencyTrace = LatencyTrace(mode, label).also {
                        if (mode != Mode.LOCAL) app.nearby.recordBandwidth(it)
                    }
                }
        }
        scene = MatchScene(mode, app, duration, ::exitMatch)
        initialize(scene, AndroidApplicationConfiguration().apply {
            useImmersiveMode = true
            useWakelock = true
            numSamples = 0
            disableAudio = false
        })
        if (Build.VERSION.SDK_INT >= 33) {
            val callback = OnBackInvokedCallback(::handleBack)
            backCallback = callback
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
        }
    }

    override fun onResume() {
        super.onResume()
        if (mode != Mode.LOCAL) holdLowLatencyWifi()
    }

    override fun onPause() {
        releaseLowLatencyWifi()
        super.onPause()
    }

    /**
     * Keeps the Wi-Fi radio out of power-save while a nearby match is on screen. In power-save the radio sleeps
     * between beacons (about 100 ms apart) and the access point holds packets until it wakes, which shows up as
     * latency spikes of that size. Android only honours the low-latency mode for a foreground app with the screen on,
     * which is exactly a match; elsewhere it quietly does nothing.
     */
    private fun holdLowLatencyWifi() {
        if (wifiLock?.isHeld == true) return
        val manager = applicationContext.getSystemService(WIFI_SERVICE) as? WifiManager ?: return
        val lockMode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        else @Suppress("DEPRECATION") WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifiLock = runCatching {
            manager.createWifiLock(lockMode, "touchline:match").apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
    }

    private fun releaseLowLatencyWifi() {
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wifiLock = null
    }

    @SuppressLint("GestureBackNavigation") // Android 13 and later use the registered platform dispatcher.
    @Deprecated("Platform back callback for Android 12 and earlier.")
    override fun onBackPressed() = handleBack()

    private fun handleBack() {
        if (::scene.isInitialized) com.badlogic.gdx.Gdx.app.postRunnable(scene::back)
        else exitMatch()
    }

    private fun exitMatch() {
        runOnUiThread {
            if (mode != Mode.LOCAL) app.nearby.leave()
            finish()
        }
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback?.let(onBackInvokedDispatcher::unregisterOnBackInvokedCallback)
            backCallback = null
        }
        if (isFinishing && mode != Mode.LOCAL &&
            (application as FootballApp).nearby.state.value.status != LinkStatus.IDLE) {
            app.nearby.leave()
        }
        super.onDestroy()
    }

    companion object {
        const val MODE = "match_mode"
        const val DURATION = "match_duration"
    }
}
