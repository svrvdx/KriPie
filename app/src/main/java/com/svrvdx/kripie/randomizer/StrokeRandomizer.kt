package com.svrvdx.kripie.randomizer

import android.graphics.Color
import com.svrvdx.kripie.ipc.KritaBridge
import com.svrvdx.kripie.ipc.KritaState
import com.svrvdx.kripie.model.RandomizerConfig
import java.util.Locale
import kotlin.random.Random

class StrokeRandomizer(private val bridge: KritaBridge) {

    fun onStrokeEnded(config: RandomizerConfig, state: KritaState) {
        if (!config.enabled) return

        if (config.randomizeSize && config.maxSize > config.minSize) {
            val nextSize = Random.nextFloat() * (config.maxSize - config.minSize) + config.minSize
            bridge.sendCommand("brush_size", String.format(Locale.US, "%.1f", nextSize))
        }

        if (config.randomizeAngle && config.maxAngle > config.minAngle) {
            val nextAngle = Random.nextInt(config.minAngle, config.maxAngle + 1)
            bridge.sendCommand("brush_angle", nextAngle.toString())
        }

        if (config.randomizeOpacity && config.maxOpacity > config.minOpacity) {
            val nextOpacity = Random.nextInt(config.minOpacity, config.maxOpacity + 1)
            bridge.sendCommand("brush_opacity", nextOpacity.toString())
        }

        if (config.randomizeFgHue && config.hueJitter > 0) {
            val shifted = shiftHue(state.fgColor, config.hueJitter)
            bridge.sendCommand("fg_color", shifted)
        }
    }

    private fun shiftHue(hex: String, jitter: Int): String {
        val color = runCatching { Color.parseColor(hex) }.getOrNull() ?: return hex
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        val delta = Random.nextInt(-jitter, jitter + 1).toFloat()
        hsv[0] = (hsv[0] + delta + 360f) % 360f
        val out = Color.HSVToColor(hsv)
        return String.format("#%06X", 0xFFFFFF and out)
    }
}
