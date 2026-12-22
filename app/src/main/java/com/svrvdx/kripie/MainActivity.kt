package com.svrvdx.kripie

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.svrvdx.kripie.model.AppConfig
import com.svrvdx.kripie.model.ConfigStorage
import com.svrvdx.kripie.model.FanSide
import com.svrvdx.kripie.model.PieItem
import com.svrvdx.kripie.model.SectorShape
import com.svrvdx.kripie.model.kritaCommandPresets
import com.svrvdx.kripie.overlay.PieOverlayService
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    KriPieScreen()
                }
            }
        }
    }
}

@Composable
fun CompactSlider(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.height(28.dp)
        )
    }
}

@Composable
fun CompactSwitch(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.size(20.dp)
        )
        Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun KriPieScreen() {
    val context = LocalContext.current
    var config by remember { mutableStateOf(ConfigStorage.load(context)) }
    var hasOverlayPerm by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var jsonText by remember { mutableStateOf(ConfigStorage.toJson(config)) }
    var statusMsg by remember { mutableStateOf("") }

    var editingItem by remember { mutableStateOf<PieItem?>(null) }
    var editingParentId by remember { mutableStateOf<String?>(null) }

    fun applyAndSave(updated: AppConfig) {
        config = updated
        jsonText = ConfigStorage.toJson(updated)
        ConfigStorage.save(context, updated)
        context.startForegroundService(
            Intent(context, PieOverlayService::class.java).apply {
                action = PieOverlayService.ACTION_RELOAD_CONFIG
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Шапка и управление сервисом
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "KriPie",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            if (!hasOverlayPerm) {
                Button(onClick = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    context.startActivity(intent)
                }) { Text("Поверх окон") }
            }
            Button(onClick = {
                hasOverlayPerm = Settings.canDrawOverlays(context)
                if (hasOverlayPerm) {
                    context.startForegroundService(Intent(context, PieOverlayService::class.java))
                    statusMsg = "Сервис активен"
                }
            }) { Text("Старт") }
            OutlinedButton(onClick = {
                context.startForegroundService(
                    Intent(context, PieOverlayService::class.java).apply {
                        action = PieOverlayService.ACTION_TEST_SHOW
                    }
                )
            }) { Text("Тест меню") }
        }

        if (statusMsg.isNotEmpty()) {
            Text(statusMsg, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
        }

        HorizontalDivider()

        // Конструктор кнопок меню
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "Кнопки меню (${config.rootItems.size} шт.)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Button(
                onClick = {
                    val newItem = PieItem(
                        id = UUID.randomUUID().toString().take(8),
                        label = "Новая",
                        cmd = "action",
                        value = "edit_undo"
                    )
                    applyAndSave(config.copy(rootItems = config.rootItems + newItem))
                    editingParentId = null
                    editingItem = newItem
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text("+ Добавить кнопку", fontSize = 13.sp)
            }
        }

        // Список кнопок в 2 колонки
        val rows = config.rootItems.chunked(2)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowItems.forEach { item ->
                        val index = config.rootItems.indexOf(item)
                        Card(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    editingParentId = null
                                    editingItem = item
                                },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val badgeColor = item.colorHex?.let {
                                    runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull()
                                } ?: MaterialTheme.colorScheme.primary
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(badgeColor)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${index + 1}. ${item.label}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        if (item.cmd == "submenu") "Подменю (${item.children.size} кнопок)" else "${item.cmd}: ${item.value}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                // Кнопки перемещения вверх/вниз и удаления
                                TextButton(
                                    onClick = {
                                        if (index > 0) {
                                            val mutable = config.rootItems.toMutableList()
                                            val moved = mutable.removeAt(index)
                                            mutable.add(index - 1, moved)
                                            applyAndSave(config.copy(rootItems = mutable))
                                        }
                                    },
                                    contentPadding = PaddingValues(0.dp),
                                    modifier = Modifier.size(28.dp)
                                ) { Text("▲", fontSize = 11.sp) }

                                TextButton(
                                    onClick = {
                                        if (index < config.rootItems.lastIndex) {
                                            val mutable = config.rootItems.toMutableList()
                                            val moved = mutable.removeAt(index)
                                            mutable.add(index + 1, moved)
                                            applyAndSave(config.copy(rootItems = mutable))
                                        }
                                    },
                                    contentPadding = PaddingValues(0.dp),
                                    modifier = Modifier.size(28.dp)
                                ) { Text("▼", fontSize = 11.sp) }

                                TextButton(
                                    onClick = {
                                        if (config.rootItems.size > 1) {
                                            applyAndSave(config.copy(rootItems = config.rootItems.filterNot { it.id == item.id }))
                                        }
                                    },
                                    contentPadding = PaddingValues(0.dp),
                                    modifier = Modifier.size(28.dp)
                                ) { Text("✕", color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                            }
                        }
                    }
                    if (rowItems.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        HorizontalDivider()

        // Форма и геометрия (компактно в 2-3 колонки)
        Text("Форма и внешний вид", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SectorShape.entries.forEach { shape ->
                val title = when (shape) {
                    SectorShape.HALF_OVAL -> "Полуовал"
                    SectorShape.WEDGE -> "Дольки"
                    SectorShape.CIRCLE -> "Круги"
                    SectorShape.CAPSULE -> "Капсулы"
                }
                FilterChip(
                    selected = config.style.shape == shape,
                    onClick = { applyAndSave(config.copy(style = config.style.copy(shape = shape))) },
                    label = { Text(title, fontSize = 12.sp) }
                )
            }
        }

        if (config.style.shape == SectorShape.HALF_OVAL) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = config.style.fanSide == FanSide.LEFT,
                    onClick = { applyAndSave(config.copy(style = config.style.copy(fanSide = FanSide.LEFT))) },
                    label = { Text("◀ Правша", fontSize = 12.sp) }
                )
                FilterChip(
                    selected = config.style.fanSide == FanSide.RIGHT,
                    onClick = { applyAndSave(config.copy(style = config.style.copy(fanSide = FanSide.RIGHT))) },
                    label = { Text("Левша ▶", fontSize = 12.sp) }
                )
                CompactSwitch(
                    label = "Авто-переворот",
                    checked = config.style.autoFlipAtEdge,
                    onCheckedChange = { applyAndSave(config.copy(style = config.style.copy(autoFlipAtEdge = it))) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Переключатели элементов в 3 колонки
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CompactSwitch(
                label = "Центр (✕)",
                checked = config.style.showCenterButton,
                onCheckedChange = { applyAndSave(config.copy(style = config.style.copy(showCenterButton = it))) },
                modifier = Modifier.weight(1f)
            )
            if (config.style.shape == SectorShape.HALF_OVAL) {
                CompactSwitch(
                    label = "Спицы-линии",
                    checked = config.style.showSpokes,
                    onCheckedChange = { applyAndSave(config.copy(style = config.style.copy(showSpokes = it))) },
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.weight(1f))
        }

        // Ползунки геометрии в 3 ряда / 3 колонки
        if (config.style.shape == SectorShape.HALF_OVAL) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CompactSlider(
                    title = "Ширина X",
                    valueText = "${config.style.radiusXDp.toInt()} dp",
                    value = config.style.radiusXDp,
                    range = 70f..240f,
                    onValueChange = { applyAndSave(config.copy(style = config.style.copy(radiusXDp = it))) },
                    modifier = Modifier.weight(1f)
                )
                CompactSlider(
                    title = "Высота Y",
                    valueText = "${config.style.radiusYDp.toInt()} dp",
                    value = config.style.radiusYDp,
                    range = 100f..340f,
                    onValueChange = { applyAndSave(config.copy(style = config.style.copy(radiusYDp = it))) },
                    modifier = Modifier.weight(1f)
                )
                CompactSlider(
                    title = "Угол веера",
                    valueText = "${config.style.fanSpanDegrees.toInt()}°",
                    value = config.style.fanSpanDegrees,
                    range = 70f..180f,
                    onValueChange = { applyAndSave(config.copy(style = config.style.copy(fanSpanDegrees = it))) },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CompactSlider(
                    title = "Размер кнопок",
                    valueText = "${config.style.nodeRadiusDp.toInt()} dp",
                    value = config.style.nodeRadiusDp,
                    range = 20f..52f,
                    onValueChange = { applyAndSave(config.copy(style = config.style.copy(nodeRadiusDp = it))) },
                    modifier = Modifier.weight(1f)
                )
                CompactSlider(
                    title = "Шрифт",
                    valueText = "${config.style.fontSizeSp.toInt()} sp",
                    value = config.style.fontSizeSp,
                    range = 9f..18f,
                    onValueChange = { applyAndSave(config.copy(style = config.style.copy(fontSizeSp = it))) },
                    modifier = Modifier.weight(1f)
                )
                CompactSlider(
                    title = "Толщина спиц",
                    valueText = "${String.format("%.1f", config.style.spokeWidthDp)}",
                    value = config.style.spokeWidthDp,
                    range = 1f..6f,
                    onValueChange = { applyAndSave(config.copy(style = config.style.copy(spokeWidthDp = it))) },
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CompactSlider(
                    title = "Внеш. радиус",
                    valueText = "${config.style.outerRadiusDp.toInt()} dp",
                    value = config.style.outerRadiusDp,
                    range = 110f..280f,
                    onValueChange = { applyAndSave(config.copy(style = config.style.copy(outerRadiusDp = it))) },
                    modifier = Modifier.weight(1f)
                )
                CompactSlider(
                    title = "Внутр. радиус",
                    valueText = "${config.style.innerRadiusDp.toInt()} dp",
                    value = config.style.innerRadiusDp,
                    range = 30f..110f,
                    onValueChange = { applyAndSave(config.copy(style = config.style.copy(innerRadiusDp = it))) },
                    modifier = Modifier.weight(1f)
                )
                CompactSlider(
                    title = "Шрифт",
                    valueText = "${config.style.fontSizeSp.toInt()} sp",
                    value = config.style.fontSizeSp,
                    range = 9f..18f,
                    onValueChange = { applyAndSave(config.copy(style = config.style.copy(fontSizeSp = it))) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Смещение центра в 2 колонки
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CompactSlider(
                title = "Сдвиг X",
                valueText = "${config.style.offsetXDp.toInt()} dp",
                value = config.style.offsetXDp,
                range = -120f..120f,
                onValueChange = { applyAndSave(config.copy(style = config.style.copy(offsetXDp = it))) },
                modifier = Modifier.weight(1f)
            )
            CompactSlider(
                title = "Сдвиг Y",
                valueText = "${config.style.offsetYDp.toInt()} dp",
                value = config.style.offsetYDp,
                range = -120f..120f,
                onValueChange = { applyAndSave(config.copy(style = config.style.copy(offsetYDp = it))) },
                modifier = Modifier.weight(1f)
            )
        }

        HorizontalDivider()

        // Рандомизатор мазков в 2-3 колонки
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Рандомизатор (stroke_ended)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            CompactSwitch(
                label = "Включить",
                checked = config.randomizer.enabled,
                onCheckedChange = { applyAndSave(config.copy(randomizer = config.randomizer.copy(enabled = it))) }
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompactSwitch(
                label = "Размер (${config.randomizer.minSize.toInt()}..${config.randomizer.maxSize.toInt()})",
                checked = config.randomizer.randomizeSize,
                onCheckedChange = { applyAndSave(config.copy(randomizer = config.randomizer.copy(randomizeSize = it))) },
                modifier = Modifier.weight(1f)
            )
            CompactSwitch(
                label = "Угол (0..359°)",
                checked = config.randomizer.randomizeAngle,
                onCheckedChange = { applyAndSave(config.copy(randomizer = config.randomizer.copy(randomizeAngle = it))) },
                modifier = Modifier.weight(1f)
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompactSwitch(
                label = "Прозрачность (${config.randomizer.minOpacity}..${config.randomizer.maxOpacity}%)",
                checked = config.randomizer.randomizeOpacity,
                onCheckedChange = { applyAndSave(config.copy(randomizer = config.randomizer.copy(randomizeOpacity = it))) },
                modifier = Modifier.weight(1f)
            )
            CompactSwitch(
                label = "Оттенок FG (±${config.randomizer.hueJitter}°)",
                checked = config.randomizer.randomizeFgHue,
                onCheckedChange = { applyAndSave(config.copy(randomizer = config.randomizer.copy(randomizeFgHue = it))) },
                modifier = Modifier.weight(1f)
            )
        }

        HorizontalDivider()

        // JSON экспорт/импорт
        Text("JSON конфигурации", style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(
            value = jsonText,
            onValueChange = { jsonText = it },
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp),
            textStyle = MaterialTheme.typography.bodySmall
        )
        Button(onClick = {
            runCatching { ConfigStorage.fromJson(jsonText) }
                .onSuccess {
                    applyAndSave(it)
                    statusMsg = "JSON применён"
                }
                .onFailure { statusMsg = "Ошибка JSON: ${it.message}" }
        }) { Text("Применить JSON") }
    }

    // Диалог редактирования кнопки (и её подменю)
    editingItem?.let { current ->
        ItemEditorDialog(
            item = current,
            isSubmenuChild = editingParentId != null,
            onDismiss = { editingItem = null },
            onSave = { updatedItem ->
                val parentId = editingParentId
                val nextRoot = if (parentId == null) {
                    config.rootItems.map { if (it.id == updatedItem.id) updatedItem else it }
                } else {
                    config.rootItems.map { parent ->
                        if (parent.id == parentId) {
                            parent.copy(children = parent.children.map { child ->
                                if (child.id == updatedItem.id) updatedItem else child
                            })
                        } else parent
                    }
                }
                applyAndSave(config.copy(rootItems = nextRoot))
                editingItem = null
            }
        )
    }
}

@Composable
fun ItemEditorDialog(
    item: PieItem,
    isSubmenuChild: Boolean,
    onDismiss: () -> Unit,
    onSave: (PieItem) -> Unit
) {
    var label by remember { mutableStateOf(item.label) }
    var cmd by remember { mutableStateOf(item.cmd) }
    var value by remember { mutableStateOf(item.value) }
    var colorHex by remember { mutableStateOf(item.colorHex.orEmpty()) }
    var children by remember { mutableStateOf(item.children) }

    val colorSwatches = listOf(
        "" to 0xDF1E1E24.toInt(),
        "#E63B82F6" to 0xE63B82F6.toInt(),
        "#E6EF4444" to 0xE6EF4444.toInt(),
        "#E610B981" to 0xE610B981.toInt(),
        "#E6F59E0B" to 0xE6F59E0B.toInt(),
        "#E68B5CF6" to 0xE68B5CF6.toInt()
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Настройка кнопки") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Название на кнопке") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Быстрый выбор команды Krita:", style = MaterialTheme.typography.labelMedium)
                val availablePresets = if (isSubmenuChild) {
                    kritaCommandPresets.filterNot { it.cmd == "submenu" }
                } else {
                    kritaCommandPresets
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    availablePresets.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            pair.forEach { preset ->
                                OutlinedButton(
                                    onClick = {
                                        cmd = preset.cmd
                                        value = preset.value
                                        if (label == "Новая" || label.isBlank()) {
                                            label = preset.title.substringBefore(" (")
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(preset.title, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = cmd,
                        onValueChange = { cmd = it },
                        label = { Text("cmd") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it },
                        label = { Text("value") },
                        singleLine = true,
                        enabled = cmd != "submenu",
                        modifier = Modifier.weight(1.4f)
                    )
                }

                Text("Цвет кнопки:", style = MaterialTheme.typography.labelMedium)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    colorSwatches.forEach { (hex, intColor) ->
                        val selected = colorHex.equals(hex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color(intColor))
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) Color.White else Color.Gray,
                                    shape = CircleShape
                                )
                                .clickable { colorHex = hex }
                        )
                    }
                }

                // Редактирование вложенных кнопок, если выбран тип submenu
                if (cmd == "submenu" && !isSubmenuChild) {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Кнопки внутри папки (${children.size}):", style = MaterialTheme.typography.labelLarge)
                        TextButton(onClick = {
                            children = children + PieItem(
                                id = UUID.randomUUID().toString().take(8),
                                label = "Действие",
                                cmd = "action",
                                value = "add_new_paint_layer"
                            )
                        }) { Text("+ Добавить") }
                    }

                    children.forEachIndexed { cIdx, child ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = child.label,
                                onValueChange = { newLbl ->
                                    children = children.toMutableList().also { it[cIdx] = child.copy(label = newLbl) }
                                },
                                label = { Text("Имя") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = child.value,
                                onValueChange = { newVal ->
                                    children = children.toMutableList().also { it[cIdx] = child.copy(value = newVal) }
                                },
                                label = { Text("action") },
                                singleLine = true,
                                modifier = Modifier.weight(1.2f)
                            )
                            TextButton(
                                onClick = { children = children.filterNot { it.id == child.id } },
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(28.dp)
                            ) { Text("✕", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    item.copy(
                        label = label.ifBlank { "Кнопка" },
                        cmd = cmd.trim(),
                        value = value.trim(),
                        colorHex = colorHex.takeIf { it.isNotBlank() },
                        children = if (cmd == "submenu") children else emptyList()
                    )
                )
            }) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}
