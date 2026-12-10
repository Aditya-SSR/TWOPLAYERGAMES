package studio.touchline.football

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.audio.Sound
import kotlin.math.roundToInt
import studio.touchline.core.Hit
import studio.touchline.core.Impact

class MatchFeedback(private val app: FootballApp) {
    private val sounds: Map<Hit, Sound> = Hit.entries.associateWith { kind ->
        Gdx.audio.newSound(Gdx.files.internal("audio/${kind.name.lowercase()}.wav"))
    }

    @Suppress("DEPRECATION")
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
        app.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    fun play(impact: Impact, screenX: Float, allowVibration: Boolean) {
        val settings = app.options.value
        val strength = impact.intensity.coerceIn(0f, 1f)
        if (settings.sound) {
            val volume = when (impact.type) {
                Hit.KICK -> 0.54f + 0.35f * strength
                Hit.WALL -> 0.23f + 0.24f * strength
                Hit.SAVE -> 0.56f
                Hit.GOAL -> 0.76f
                Hit.WHISTLE -> 0.40f
            }
            val pitch = if (impact.type == Hit.KICK) 1.13f - strength * 0.25f else 1f
            sounds[impact.type]?.play(volume, pitch, (screenX / 180f - 1f).coerceIn(-0.65f, 0.65f))
        }
        if (!allowVibration || !settings.haptics || vibrator?.hasVibrator() != true ||
            !systemHapticsAllowed()) return

        val effect = when (impact.type) {
            Hit.KICK -> pulse((12 + 17 * strength).roundToInt().toLong(), (78 + 150 * strength).roundToInt())
            Hit.SAVE -> pulse(19L, (73 + 72 * strength).roundToInt())
            Hit.WALL -> if (strength > 0.68f) pulse(10L, 90) else return
            Hit.GOAL -> if (vibrator.hasAmplitudeControl()) VibrationEffect.createWaveform(
                longArrayOf(0, 26, 35, 36), intArrayOf(0, 175, 0, 235), -1,
            ) else VibrationEffect.createWaveform(longArrayOf(0, 26, 35, 36), -1)
            Hit.WHISTLE -> return
        }
        if (Build.VERSION.SDK_INT >= 33) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        } else {
            vibrator.vibrate(effect)
        }
    }

    @Suppress("DEPRECATION")
    private fun systemHapticsAllowed() = Build.VERSION.SDK_INT >= 33 ||
        Settings.System.getInt(app.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0

    private fun pulse(duration: Long, amplitude: Int) = VibrationEffect.createOneShot(
        duration, if (vibrator?.hasAmplitudeControl() == true) amplitude else VibrationEffect.DEFAULT_AMPLITUDE,
    )

    fun stop() {
        sounds.values.forEach(Sound::stop)
        vibrator?.cancel()
    }

    fun dispose() {
        stop()
        sounds.values.forEach(Sound::dispose)
    }
}
