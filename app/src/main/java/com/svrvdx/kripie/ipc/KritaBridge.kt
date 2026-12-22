package com.svrvdx.kripie.ipc

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

data class KritaState(
    val brushSize: Float = 10f,
    val brushOpacity: Int = 100,
    val brushFlow: Int = 100,
    val brushAngle: Int = 0,
    val fgColor: String = "#000000",
    val bgColor: String = "#FFFFFF",
    val activeTool: String = "",
    val activePreset: String = "",
    val activeLayer: String = "",
    val isEraser: Boolean = false
)

sealed interface KritaEvent {
    data class MiddleClick(val x: Float, val y: Float) : KritaEvent
    data object StrokeEnded : KritaEvent
    data class StateUpdated(val state: KritaState) : KritaEvent
}

class KritaBridge(private val context: Context) {

    companion object {
        const val ACTION_EVENT = "org.krita.android.EVENT"
        const val ACTION_COMMAND = "org.krita.android.COMMAND"
        const val KRITA_PACKAGE = "org.krita.debug"
    }

    private val _state = MutableStateFlow(KritaState())
    val state = _state.asStateFlow()

    private val _events = MutableSharedFlow<KritaEvent>(extraBufferCapacity = 32)
    val events = _events.asSharedFlow()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action != ACTION_EVENT) return
            val eventName = intent.getStringExtra("event_name") ?: return
            val value = intent.getStringExtra("value") ?: ""

            when (eventName) {
                "middle_click" -> {
                    val parts = value.split(",")
                    if (parts.size == 2) {
                        val x = parts[0].trim().toFloatOrNull()
                        val y = parts[1].trim().toFloatOrNull()
                        if (x != null && y != null) {
                            _events.tryEmit(KritaEvent.MiddleClick(x, y))
                        }
                    }
                }
                "stroke_ended" -> _events.tryEmit(KritaEvent.StrokeEnded)
                "brush_size" -> value.toFloatOrNull()?.let { updateState { copy(brushSize = it) } }
                "brush_opacity" -> value.toIntOrNull()?.let { updateState { copy(brushOpacity = it) } }
                "brush_flow" -> value.toIntOrNull()?.let { updateState { copy(brushFlow = it) } }
                "brush_angle" -> value.toIntOrNull()?.let { updateState { copy(brushAngle = it) } }
                "fg_color" -> if (value.startsWith("#")) updateState { copy(fgColor = value) }
                "bg_color" -> if (value.startsWith("#")) updateState { copy(bgColor = value) }
                "tool_changed" -> updateState { copy(activeTool = value) }
                "brush_preset_changed" -> updateState { copy(activePreset = value) }
                "active_layer_changed" -> updateState { copy(activeLayer = value) }
                "erase_action" -> {
                    val isEraser = intent.getBooleanExtra("state", value.toBooleanStrictOrNull() ?: false)
                    updateState { copy(isEraser = isEraser) }
                }
            }
        }
    }

    private inline fun updateState(block: KritaState.() -> KritaState) {
        val next = _state.value.block()
        _state.value = next
        _events.tryEmit(KritaEvent.StateUpdated(next))
    }

    fun register() {
        val filter = IntentFilter(ACTION_EVENT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
    }

    fun unregister() {
        runCatching { context.unregisterReceiver(receiver) }
    }

    fun sendCommand(cmd: String, value: String) {
        val intent = Intent(ACTION_COMMAND).apply {
            setPackage(KRITA_PACKAGE)
            putExtra("cmd", cmd)
            putExtra("value", value)
            addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
        }
        context.sendBroadcast(intent)
    }
}
