package studio.touchline.football

import android.annotation.SuppressLint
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
