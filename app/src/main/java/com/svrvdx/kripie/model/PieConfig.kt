package com.svrvdx.kripie.model

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
enum class SectorShape { HALF_OVAL, WEDGE, CIRCLE, CAPSULE }

@Serializable
data class PieItem(
    val id: String,
    val label: String,
    val cmd: String = "action",
    val value: String = "",
    val colorHex: String? = null,
    val children: List<PieItem> = emptyList()
)

@Serializable
data class PieStyle(
    val shape: SectorShape = SectorShape.HALF_OVAL,
    val radiusXDp: Float = 135f,
    val radiusYDp: Float = 225f,
    val arcSpanDegrees: Float = 150f,
    val nodeRadiusDp: Float = 34f,
    val flipLeft: Boolean = true,
    val autoFlipEdge: Boolean = true,
    val showSpokes: Boolean = true,
    val spokeWidthDp: Float = 2f,
    val showCenterButton: Boolean = true,
    val enableDragGestures: Boolean = true,
    val innerRadiusDp: Float = 54f,
    val outerRadiusDp: Float = 170f,
    val gapDegrees: Float = 3f,
    val cornerRadiusDp: Float = 14f,
    val bgColorHex: String = "#E01E1E24",
    val activeColorHex: String = "#F04A90E2",
    val textColorHex: String = "#FFFFFFFF",
    val fontSizeSp: Float = 13f
)

@Serializable
data class RandomizerConfig(
    val enabled: Boolean = false,
    val randomizeSize: Boolean = false,
    val minSize: Float = 5f,
    val maxSize: Float = 40f,
    val randomizeAngle: Boolean = false,
    val minAngle: Int = 0,
    val maxAngle: Int = 359,
    val randomizeOpacity: Boolean = false,
    val minOpacity: Int = 40,
    val maxOpacity: Int = 100,
    val randomizeFgHue: Boolean = false,
    val hueJitter: Int = 15
)

@Serializable
data class AppConfig(
    val style: PieStyle = PieStyle(),
    val rootItems: List<PieItem> = defaultPieItems(),
    val randomizer: RandomizerConfig = RandomizerConfig()
)

object ConfigStorage {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    fun load(context: Context): AppConfig {
        val file = File(context.filesDir, "kripie_config.json")
        if (!file.exists()) return AppConfig()
        return runCatching { json.decodeFromString<AppConfig>(file.readText()) }.getOrDefault(AppConfig())
    }

    fun save(context: Context, config: AppConfig) {
        val file = File(context.filesDir, "kripie_config.json")
        file.writeText(json.encodeToString(config))
    }

    fun toJson(config: AppConfig): String = json.encodeToString(config)
    fun fromJson(raw: String): AppConfig = json.decodeFromString(raw)
}

fun defaultPieItems(): List<PieItem> = listOf(
    PieItem("1", "Ластик", "action", "erase_action"),
    PieItem("2", "Отмена", "action", "edit_undo"),
    PieItem("3", "Повтор", "action", "edit_redo"),
    PieItem(
        id = "4",
        label = "Слои ▸",
        cmd = "submenu",
        children = listOf(
            PieItem("4_1", "+ Слой", "action", "add_new_paint_layer"),
            PieItem("4_2", "Дубль", "action", "duplicatelayer"),
            PieItem("4_3", "Слить", "action", "merge_layer"),
            PieItem("4_4", "Очистить", "action", "clear")
        )
    ),
    PieItem("5", "Зеркало", "action", "mirror_canvas"),
    PieItem("6", "Холст", "action", "view_show_canvas_only")
)
