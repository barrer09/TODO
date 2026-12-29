package com.drift.todo.ui.field

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * C8 motion vocabulary and budget:
 * - Four named primitives: Drift (sine sway), Settle (spring 0.86 / 380), Appear (tween 420ms),
 *   and Breath (4700ms cycle).
 * - Hard budget: at most 3 continuous redrawing objects at once, amplitude <= 12dp, frequency <= 0.62Hz.
 * - Freezes whenever the user enables Reduce Motion, a modal is open, the Activity leaves STARTED
 *   (ON_STOP), system animator scale is 0, or Power Save Mode is active.
 */
object DriftMotion {
    const val MAX_CONCURRENT_CONTINUOUS_ANIMATORS: Int = 3
    const val MAX_DRIFT_AMPLITUDE_DP: Float = 12f
    const val MAX_DRIFT_FREQUENCY_HZ: Float = 0.62f

    const val SETTLE_DAMPING_RATIO: Float = 0.86f
    const val SETTLE_STIFFNESS: Float = 380f
    const val APPEAR_DURATION_MS: Int = 420
    const val BREATH_PERIOD_MS: Int = 4700

    fun <T> settleSpec(): SpringSpec<T> = spring(
        dampingRatio = SETTLE_DAMPING_RATIO,
        stiffness = SETTLE_STIFFNESS,
    )

    fun <T> appearSpec(): TweenSpec<T> = tween(durationMillis = APPEAR_DURATION_MS)

    /** Single truth for whether the continuous frame clock should advance. */
    fun shouldAnimate(
        globalEnabled: Boolean,
        animateMotion: Boolean,
        isStarted: Boolean,
        systemAnimatorScale: Float,
        isPowerSaveMode: Boolean,
    ): Boolean = globalEnabled &&
        animateMotion &&
        isStarted &&
        systemAnimatorScale > 0f &&
        !isPowerSaveMode

    /**
     * Picks at most [budget] item indices to participate in continuous Drift redraws,
     * spreading them across the field so motion stays atmospheric without waking every bubble.
     */
    fun selectContinuousIndices(
        totalCount: Int,
        budget: Int = MAX_CONCURRENT_CONTINUOUS_ANIMATORS,
    ): Set<Int> {
        val allowed = min(totalCount.coerceAtLeast(0), budget.coerceIn(0, MAX_CONCURRENT_CONTINUOUS_ANIMATORS))
        if (allowed == 0) return emptySet()
        if (totalCount <= allowed) return (0 until totalCount).toSet()
        val chosen = LinkedHashSet<Int>(allowed)
        for (slot in 0 until allowed) {
            val idx = ((slot.toFloat() * totalCount) / allowed).toInt().coerceIn(0, totalCount - 1)
            chosen.add(idx)
        }
        var fill = 0
        while (chosen.size < allowed && fill < totalCount) {
            chosen.add(fill++)
        }
        return chosen
    }

    /**
     * Bounded sine-wave drift displacement in pixels. Frequency is clamped to [MAX_DRIFT_FREQUENCY_HZ]
     * and amplitude is clamped to [maxAmplitudePx].
     */
    fun driftOffset(
        timeSec: Float,
        index: Int,
        desiredAmplitudePx: Float,
        maxAmplitudePx: Float,
    ): Pair<Float, Float> {
        val amp = desiredAmplitudePx.coerceIn(0f, maxAmplitudePx.coerceAtLeast(0f))
        if (amp == 0f || timeSec == 0f) return 0f to 0f
        val freqXHz = (0.085f + (index % 3) * 0.012f).coerceAtMost(MAX_DRIFT_FREQUENCY_HZ)
        val freqYHz = (0.072f + (index % 4) * 0.010f).coerceAtMost(MAX_DRIFT_FREQUENCY_HZ)
        val omegaX = (2.0 * PI * freqXHz).toFloat()
        val omegaY = (2.0 * PI * freqYHz).toFloat()
        val phaseX = index * 1.37f
        val phaseY = index * 2.13f + 0.7f
        val dx = (sin(timeSec * omegaX + phaseX) * 0.72f + cos(timeSec * omegaY * 0.7f + phaseY) * 0.28f) * amp
        val dy = (cos(timeSec * omegaY + phaseY) * 0.70f + sin(timeSec * omegaX * 0.6f + phaseX) * 0.25f) * amp
        return dx to dy
    }

    /** Normalized 0..1 breath oscillation with period [BREATH_PERIOD_MS]. */
    fun breathProgress(timeSec: Float): Float {
        val periodSec = BREATH_PERIOD_MS / 1000f
        val angle = (2.0 * PI * (timeSec / periodSec)).toFloat()
        return (sin(angle) + 1f) * 0.5f
    }
}

@Immutable
internal data class MotionEnvironment(
    val isStarted: Boolean,
    val systemAnimatorScale: Float,
    val isPowerSaveMode: Boolean,
)

internal fun readSystemAnimatorScale(context: Context): Float = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
}.getOrDefault(1f)

internal fun readPowerSaveMode(context: Context): Boolean = runCatching {
    context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
}.getOrDefault(false)

@Composable
internal fun rememberMotionEnvironment(): MotionEnvironment {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    var animatorScale by remember(context) { mutableFloatStateOf(readSystemAnimatorScale(context)) }
    var powerSave by remember(context) { mutableStateOf(readPowerSaveMode(context)) }

    DisposableEffect(lifecycleOwner, context) {
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> {
                    isStarted = true
                    animatorScale = readSystemAnimatorScale(context)
                    powerSave = readPowerSaveMode(context)
                }
                Lifecycle.Event.ON_STOP -> {
                    isStarted = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

        val powerReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                powerSave = readPowerSaveMode(context)
            }
        }
        val receiverRegistered = runCatching {
            ContextCompat.registerReceiver(
                context,
                powerReceiver,
                IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            true
        }.getOrDefault(false)

        val scaleObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                animatorScale = readSystemAnimatorScale(context)
            }
        }
        val observerRegistered = runCatching {
            context.contentResolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
                false,
                scaleObserver,
            )
            true
        }.getOrDefault(false)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            if (receiverRegistered) {
                runCatching { context.unregisterReceiver(powerReceiver) }
            }
            if (observerRegistered) {
                runCatching { context.contentResolver.unregisterContentObserver(scaleObserver) }
            }
        }
    }

    return MotionEnvironment(
        isStarted = isStarted,
        systemAnimatorScale = animatorScale,
        isPowerSaveMode = powerSave,
    )
}
