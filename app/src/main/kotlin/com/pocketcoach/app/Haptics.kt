package com.pocketcoach.app

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.pocketcoach.engine.sim.GameEvent

/**
 * Game-day vibration patterns from the style guide. Uses rich haptic primitives on phones that
 * support them (the Pixel 9 Pro does) and falls back to simple waveforms elsewhere.
 */
class Haptics(context: Context) {
    var enabled = true

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private fun primitivesOk(vararg ids: Int): Boolean =
        Build.VERSION.SDK_INT >= 31 && vibrator?.areAllPrimitivesSupported(*ids) == true

    private fun play(effect: VibrationEffect?) {
        if (!enabled || effect == null) return
        runCatching { vibrator?.vibrate(effect) }
    }

    private fun composition(vararg steps: Triple<Int, Float, Int>): VibrationEffect? {
        if (Build.VERSION.SDK_INT < 31) return null
        if (!primitivesOk(*steps.map { it.first }.toIntArray())) return null
        val c = VibrationEffect.startComposition()
        for ((id, scale, delay) in steps) c.addPrimitive(id, scale, delay)
        return c.compose()
    }

    private fun wave(timings: LongArray, amps: IntArray) = VibrationEffect.createWaveform(timings, amps, -1)

    fun tick() = play(
        composition(Triple(VibrationEffect.Composition.PRIMITIVE_TICK, 0.6f, 0))
            ?: VibrationEffect.createOneShot(12, 80)
    )

    fun snap() = play(
        composition(Triple(VibrationEffect.Composition.PRIMITIVE_CLICK, 1f, 0))
            ?: VibrationEffect.createOneShot(25, 200)
    )

    fun hit(strength: Float) = play(
        composition(Triple(VibrationEffect.Composition.PRIMITIVE_THUD, strength.coerceIn(0.2f, 1f), 0))
            ?: VibrationEffect.createOneShot(60, (120 + 135 * strength).toInt().coerceIn(1, 255))
    )

    fun touchdown() = play(
        composition(
            Triple(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.5f, 0),
            Triple(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.8f, 120),
            Triple(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 1f, 120),
            Triple(VibrationEffect.Composition.PRIMITIVE_CLICK, 1f, 150),
        ) ?: wave(longArrayOf(0, 60, 80, 80, 80, 140), intArrayOf(0, 120, 0, 180, 0, 255))
    )

    fun turnoverAgainst() = play(
        composition(
            Triple(VibrationEffect.Composition.PRIMITIVE_THUD, 1f, 0),
            Triple(VibrationEffect.Composition.PRIMITIVE_THUD, 1f, 90),
        ) ?: wave(longArrayOf(0, 70, 70, 70), intArrayOf(0, 255, 0, 255))
    )

    fun heartbeat(fast: Boolean) = play(
        composition(
            Triple(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.9f, 0),
            Triple(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.6f, if (fast) 90 else 140),
        ) ?: wave(longArrayOf(0, 30, 110, 25), intArrayOf(0, 140, 0, 90))
    )

    fun kickGood() = play(
        composition(
            Triple(VibrationEffect.Composition.PRIMITIVE_SLOW_RISE, 0.6f, 0),
            Triple(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.9f, 60),
        ) ?: wave(longArrayOf(0, 300, 40, 30), intArrayOf(0, 60, 0, 200))
    )

    private var lastRumble = 0L

    /** Road crowd at full roar: a low, rolling buzz under your thumbs (at most every few seconds). */
    fun crowdRumble(noise: Float) {
        val now = System.currentTimeMillis()
        if (now - lastRumble < 4000) return
        lastRumble = now
        val s = ((noise - 0.6f) * 1.6f).coerceIn(0.3f, 1f)
        play(
            composition(
                Triple(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, s, 0),
                Triple(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, s * 0.8f, 60),
                Triple(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, s, 60),
                Triple(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, s * 0.7f, 60),
                Triple(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, s * 0.9f, 60),
            ) ?: wave(longArrayOf(0, 40, 30, 40, 30, 40), intArrayOf(0, (80 * s).toInt() + 20, 0, (90 * s).toInt() + 20, 0, (70 * s).toInt() + 20))
        )
    }

    /** False start: a sharp double buzz. */
    fun flag() = play(
        composition(
            Triple(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.8f, 0),
            Triple(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.8f, 70),
        ) ?: wave(longArrayOf(0, 25, 60, 25), intArrayOf(0, 200, 0, 200))
    )

    /** React to a finished play. [userTeamScored] / [userTeamLostBall] decide the mood. */
    fun react(events: Set<GameEvent>, userGood: Boolean) {
        if (GameEvent.CROWD_SURGE in events) { lastRumble = 0L; crowdRumble(1f) }
        when {
            GameEvent.FALSE_START in events -> flag()
            GameEvent.TOUCHDOWN in events && userGood -> touchdown()
            GameEvent.TURNOVER in events && !userGood -> turnoverAgainst()
            GameEvent.FIELD_GOAL in events -> kickGood()
            GameEvent.SACK in events -> hit(1f)
            GameEvent.BIG_HIT in events -> hit(0.8f)
            GameEvent.TOUCHDOWN in events || GameEvent.TURNOVER in events -> hit(0.6f)
            GameEvent.FIRST_DOWN in events -> tick()
        }
    }
}
