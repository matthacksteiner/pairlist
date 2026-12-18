package app.pairlist.ui

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings

// Everything else in the app uses the system's own haptics through LocalHapticFeedback. Only holding the plus button
// gets a pattern of its own: ticks that grow stronger and closer together until the hold counts.

// One tick of the ramp: the wait before it in ms and its strength from 0 to 1.
data class Tick(val delay: Int, val scale: Float)

// How long a press lasts before the ramp starts, so a quick tap never feels it.
const val rampStart = 100

// Ticks that fit into [duration] ms, each playing for [length] ms: the gaps shrink from 70 to 25 ms, the strength rises to 0.8.
fun rampTicks(duration: Int, length: Int): List<Tick> {
	if (duration <= 0 || length > duration) return emptyList()
	val delays = mutableListOf(0)
	var gap = 70
	var used = length
	while (used + gap + length <= duration) {
		delays += gap
		used += gap + length
		gap = (gap - 10).coerceAtLeast(25)
	}
	val last = delays.size - 1
	return delays.mapIndexed { i, delay -> Tick(delay, if (last == 0) .8f else .15f + .65f * i / last) }
}

private fun vibrator(context: Context): Vibrator? =
	if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
	else context.getSystemService(Vibrator::class.java)

// Until when the ramp that was started last still runs, in uptime ms. 0 when none runs.
private var rampUntil = 0L

// How long one tick lasts where the device has no tick primitive and the ramp is a waveform of short pulses.
private const val pulse = 20

// Plays the ramp over [duration] ms. Android 13 and later apply the user's touch feedback setting through the usage;
// before that the setting is read here. Tick primitives are only relied on from Android 12, which can tell whether
// the device plays them and for how long. Otherwise the ramp is a waveform of pulses, or nothing without amplitude control.
fun startRamp(context: Context, duration: Int) {
	val vibrator = vibrator(context) ?: return
	if (!vibrator.hasVibrator()) return
	if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
		Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 0) return
	val tick = VibrationEffect.Composition.PRIMITIVE_TICK
	val primitive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && vibrator.areAllPrimitivesSupported(tick)
	if (!primitive && !vibrator.hasAmplitudeControl()) return
	val length = if (primitive) vibrator.getPrimitiveDurations(tick)[0] else pulse
	val ticks = rampTicks(duration, length)
	if (ticks.isEmpty()) return
	val effect = if (primitive) {
		val composition = VibrationEffect.startComposition()
		for (t in ticks) composition.addPrimitive(tick, t.scale, t.delay)
		composition.compose()
	} else {
		// A silent gap, then a pulse at the tick's strength.
		val timings = LongArray(ticks.size * 2) { i -> if (i % 2 == 0) ticks[i / 2].delay.toLong() else pulse.toLong() }
		val amplitudes = IntArray(ticks.size * 2) { i -> if (i % 2 == 0) 0 else (ticks[i / 2].scale * 255).toInt().coerceIn(1, 255) }
		VibrationEffect.createWaveform(timings, amplitudes, -1)
	}
	if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
		vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
	else vibrator.vibrate(effect)
	rampUntil = SystemClock.uptimeMillis() + ticks.sumOf { it.delay + length }
}

// Stops the ramp if it still runs. A vibration that came after it, like the click of the long press, plays on.
fun stopRamp(context: Context) {
	if (SystemClock.uptimeMillis() >= rampUntil) return
	rampUntil = 0L
	vibrator(context)?.cancel()
}
