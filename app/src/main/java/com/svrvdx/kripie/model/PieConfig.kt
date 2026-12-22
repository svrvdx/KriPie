package com.svrvdx.kripie.model

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
enum class SectorShape { HALF_OVAL, WEDGE, CIRCLE, CAPSULE }

@Serializable
enum class FanSide { LEFT, RIGHT }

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
    val fanSide: FanSide = FanSide.LEFT,
    val autoFlipAtEdge: Boolean = true,
    val showCenterButton: Boolean = true,
    val scaleCoordsByDensity: Boolean = true,
    val offsetXDp: Float = 0f,
    val offsetYDp: Float = 0f,
    val radiusXDp: Float = 135f,
    val radiusYDp: Float = 210f,
    val fanSpanDegrees: Float = 165f,
    val nodeRadiusDp: Float = 34f,
    val showSpokes: Boolean = true,
    val spokeWidthDp: Float = 3f,
    val innerRadiusDp: Float = 54f,
    val outerRadiusDp: Float = 170f,
    val gapDegrees: Float = 3f,
    val cornerRadiusDp: Float = 14f,
    val bgColorHex: String = "#DF1E1E24",
    val activeColorHex: String = "#F04A90E2",
    val spokeColorHex: String = "#CC2A2A32",
    val textColorHex: String = "#FFFFFFFF",
    val fontSizeSp: Float = 12f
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

data class KritaPresetCommand(val title: String, val cmd: String, val value: String)

val kritaCommandPresets = listOf(
    KritaPresetCommand("Ластик (перекл.)", "action", "erase_action"),
    KritaPresetCommand("Отмена (Undo)", "action", "edit_undo"),
    KritaPresetCommand("Повтор (Redo)", "action", "edit_redo"),
    KritaPresetCommand("Очистить слой", "action", "clear"),
    KritaPresetCommand("Зеркало холста", "action", "mirror_canvas"),
    KritaPresetCommand("Только холст (Tab)", "action", "view_show_canvas_only"),
    KritaPresetCommand("Поменять цвета FG/BG", "action", "swap_selection_colors"),
    KritaPresetCommand("Новый слой", "action", "add_new_paint_layer"),
    KritaPresetCommand("Дублировать слой", "action", "duplicatelayer"),
    KritaPresetCommand("Слить слой вниз", "action", "merge_layer"),
    KritaPresetCommand("Сброс зума 100%", "action", "zoom_to_100pct"),
    KritaPresetCommand("Вписать холст", "action", "view_zoom_in"),
    KritaPresetCommand("Размер кисти = 20", "brush_size", "20"),
    KritaPresetCommand("Непрозрачность = 100%", "brush_opacity", "100"),
    KritaPresetCommand("Непрозрачность = 50%", "brush_opacity", "50"),
    KritaPresetCommand("Папка (Подменю)", "submenu", "")
)

fun defaultPieItems(): List<PieItem> = listOf(
    PieItem("1", "Ластик", "action", "erase_action"),
    PieItem("2", "Отмена", "action", "edit_undo"),
    PieItem(
        id = "3",
        label = "Слои ▸",
        cmd = "submenu",
        children = listOf(
            PieItem("3_1", "+ Слой", "action", "add_new_paint_layer"),
            PieItem("3_2", "Дубль", "action", "duplicatelayer"),
            PieItem("3_3", "Слить", "action", "merge_layer"),
            PieItem("3_4", "Очистить", "action", "clear")
        )
    ),
    PieItem("4", "Повтор", "action", "edit_redo"),
    PieItem("5", "Зеркало", "action", "mirror_canvas")
)
