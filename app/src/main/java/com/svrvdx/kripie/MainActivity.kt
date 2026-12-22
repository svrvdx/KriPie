package com.svrvdx.kripie

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.svrvdx.kripie.model.*
import com.svrvdx.kripie.overlay.PieMenuView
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
fun KriPieScreen() {
    val context = LocalContext.current
    var config by remember { mutableStateOf(ConfigStorage.load(context)) }
    var hasOverlayPerm by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var jsonText by remember { mutableStateOf(ConfigStorage.toJson(config)) }
    var statusMsg by remember { mutableStateOf("Нажмите кнопкой стилуса или тапните в поле превью ниже") }

    // Навигация по уровням меню в редакторе (null = корневой уровень, id папки = редактируем внутри неё)
    var currentFolderId by remember { mutableStateOf<String?>(null) }
    var editingItem by remember { mutableStateOf<PieItem?>(null) }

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

    val activeFolder = remember(config, currentFolderId) {
        currentFolderId?.let { id -> config.rootItems.find { it.id == id } }
    }
    val activeItems = activeFolder?.children ?: config.rootItems

    fun updateActiveItems(newList: List<PieItem>) {
        if (activeFolder == null) {
            applyAndSave(config.copy(rootItems = newList))
        } else {
            val updatedRoots = config.rootItems.map {
                if (it.id == activeFolder.id) it.copy(children = newList) else it
            }
            applyAndSave(config.copy(rootItems = updatedRoots))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("KriPie — Настройки и Превью", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!hasOverlayPerm) {
                    Button(onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                        )
                    }) { Text("Разрешить оверлей") }
                }
                Button(onClick = {
                    hasOverlayPerm = Settings.canDrawOverlays(context)
                    if (hasOverlayPerm) {
                        context.startForegroundService(Intent(context, PieOverlayService::class.java))
                        statusMsg = "Сервис запущен"
                    }
                }) { Text("Запустить сервис") }
            }
        }

        // Живой интерактивный холст-превью
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(310.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF141418))
                .border(1.dp, Color(0xFF2E2E38), RoundedCornerShape(16.dp))
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    lateinit var preview: PieMenuView
                    preview = PieMenuView(
                        context = ctx,
                        onSelectItem = { item ->
                            statusMsg = "Выбрано: ${item.label} (${item.cmd}: ${item.value})"
                            preview.prepareForStylus(config.rootItems, preview.baseBrushSize, preview.baseBrushOpacity)
                        },
                        onAdjustBrush = { cmd, value ->
                            if (cmd == "brush_size") {
                                preview.baseBrushSize = value.toFloatOrNull() ?: preview.baseBrushSize
                                statusMsg = "Размер кисти: $value px"
                            } else if (cmd == "brush_opacity") {
                                preview.baseBrushOpacity = value.toIntOrNull() ?: preview.baseBrushOpacity
                                statusMsg = "Непрозрачность: $value%"
                            }
                        },
                        onDismiss = {
                            preview.prepareForStylus(config.rootItems, preview.baseBrushSize, preview.baseBrushOpacity)
                        }
                    ).apply {
                        style = config.style
                        enableDragGestures = config.style.enableDragGestures
                        setOnGenericMotionListener { _, ev ->
                            if (ev.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0 ||
                                ev.buttonState and MotionEvent.BUTTON_TERTIARY != 0
                            ) {
                                showImmediatelyAt(ev.x, ev.y, config.rootItems, baseBrushSize, baseBrushOpacity)
                                true
                            } else false
                        }
                        prepareForStylus(config.rootItems, 24f, 100)
                    }
                    preview
                },
                update = { view ->
                    view.style = config.style
                    view.enableDragGestures = config.style.enableDragGestures
                }
            )
            Text(
                text = statusMsg,
                color = Color(0xFFCCCCCC),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
            )
        }

        // Переключатели и цвета в 3 колонки
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = config.style.flipLeft,
                onClick = { applyAndSave(config.copy(style = config.style.copy(flipLeft = !config.style.flipLeft))) },
                label = { Text(if (config.style.flipLeft) "◀ Влево (Правша)" else "Вправо (Левша) ▶") },
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = config.style.enableDragGestures,
                onClick = { applyAndSave(config.copy(style = config.style.copy(enableDragGestures = !config.style.enableDragGestures))) },
                label = { Text("Жесты: Размер / Прозр.") },
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = config.style.showCenterButton,
                onClick = { applyAndSave(config.copy(style = config.style.copy(showCenterButton = !config.style.showCenterButton))) },
                label = { Text("Центр (✕)") },
                modifier = Modifier.weight(1f)
            )
        }

        // Ползунки в 3 колонки
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CompactSlider("Ширина X: ${config.style.radiusXDp.toInt()}", config.style.radiusXDp, 70f..240f, Modifier.weight(1f)) {
                applyAndSave(config.copy(style = config.style.copy(radiusXDp = it)))
            }
            CompactSlider("Высота Y: ${config.style.radiusYDp.toInt()}", config.style.radiusYDp, 120f..360f, Modifier.weight(1f)) {
                applyAndSave(config.copy(style = config.style.copy(radiusYDp = it)))
            }
            CompactSlider("Узел: ${config.style.nodeRadiusDp.toInt()}", config.style.nodeRadiusDp, 22f..52f, Modifier.weight(1f)) {
                applyAndSave(config.copy(style = config.style.copy(nodeRadiusDp = it)))
            }
        }

        HorizontalDivider()

        // Заголовок конструктора кнопок с навигацией в подменю
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (activeFolder != null) {
                    FilledTonalButton(onClick = { currentFolderId = null }) {
                        Text("◂ Назад")
                    }
                    Text("Папка: ${activeFolder.label}", style = MaterialTheme.typography.titleMedium)
                } else {
                    Text("Кнопки меню (${activeItems.size})", style = MaterialTheme.typography.titleMedium)
                }
            }
            Button(onClick = {
                val created = PieItem(UUID.randomUUID().toString(), "Новая", "action", "edit_undo")
                updateActiveItems(activeItems + created)
                editingItem = created
            }) { Text("+ Добавить кнопку") }
        }

        // Сетка кнопок в 2 колонки с цветовым индикатором, порядком и открытием папок
        activeItems.chunked(2).forEach { pair ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { item ->
                    val globalIdx = activeItems.indexOf(item)
                    val dotColor = item.colorHex?.let {
                        runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull()
                    } ?: Color(0xFF4A90E2)

                    Card(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier.padding(10.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { editingItem = item },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                                Column {
                                    Text(item.label, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        if (item.cmd == "submenu") "Подменю (${item.children.size} кн.)" else "${item.cmd}: ${item.value}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.Gray
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (item.cmd == "submenu" && activeFolder == null) {
                                    TextButton(onClick = { currentFolderId = item.id }) { Text("Открыть") }
                                }
                                IconButton(
                                    onClick = {
                                        if (globalIdx > 0) {
                                            val mut = activeItems.toMutableList()
                                            val tmp = mut[globalIdx - 1]
                                            mut[globalIdx - 1] = mut[globalIdx]
                                            mut[globalIdx] = tmp
                                            updateActiveItems(mut)
                                        }
                                    },
                                    enabled = globalIdx > 0
                                ) { Text("▲") }
                                IconButton(
                                    onClick = {
                                        if (globalIdx < activeItems.lastIndex) {
                                            val mut = activeItems.toMutableList()
                                            val tmp = mut[globalIdx + 1]
                                            mut[globalIdx + 1] = mut[globalIdx]
                                            mut[globalIdx] = tmp
                                            updateActiveItems(mut)
                                        }
                                    },
                                    enabled = globalIdx < activeItems.lastIndex
                                ) { Text("▼") }
                                IconButton(onClick = { editingItem = item }) { Text("✎") }
                                IconButton(onClick = {
                                    updateActiveItems(activeItems.filterNot { it.id == item.id })
                                }) { Text("✕") }
                            }
                        }
                    }
                }
                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }
    }

    // Удобный диалог настройки кнопки: выбор из каталога команд + свой ввод + палитра цвета
    editingItem?.let { target ->
        var label by remember { mutableStateOf(target.label) }
        var cmd by remember { mutableStateOf(target.cmd) }
        var value by remember { mutableStateOf(target.value) }
        var colorHex by remember { mutableStateOf(target.colorHex) }
        var searchQuery by remember { mutableStateOf("") }
        var selectedCategory by remember { mutableStateOf("Все") }

        val categories = remember { listOf("Все") + KRITA_COMMAND_PRESETS.map { it.category }.distinct() }
        val filteredPresets = remember(searchQuery, selectedCategory) {
            KRITA_COMMAND_PRESETS.filter { preset ->
                (selectedCategory == "Все" || preset.category == selectedCategory) &&
                        (searchQuery.isBlank() ||
                                preset.title.contains(searchQuery, ignoreCase = true) ||
                                preset.value.contains(searchQuery, ignoreCase = true))
            }
        }

        AlertDialog(
            onDismissRequest = { editingItem = null },
            title = { Text("Настройка кнопки") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 1. Палитра цвета кнопки
                    Text("Цвет кнопки:", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BUTTON_COLOR_PALETTE.forEach { (hex, _) ->
                            val swatchColor = hex?.let {
                                runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull()
                            } ?: Color(0xFF2C2C34)
                            val isSelected = colorHex == hex
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .border(
                                        width = if (isSelected) 3.dp else 1.dp,
                                        color = if (isSelected) Color.White else Color.Gray,
                                        shape = CircleShape
                                    )
                                    .clickable { colorHex = hex }
                            )
                        }
                    }

                    // 2. Поля названия и своей команды
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = label,
                            onValueChange = { label = it },
                            label = { Text("Название на кнопке") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = cmd,
                            onValueChange = { cmd = it },
                            label = { Text("Тип (cmd)") },
                            modifier = Modifier.weight(0.7f),
                            singleLine = true
                        )
                    }
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it },
                        label = { Text("Значение команды Krita (своё или из списка ниже)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    HorizontalDivider()

                    // 3. Каталог всех встроенных команд Krita с поиском и категориями
                    Text("Выбрать готовую команду Krita:", style = MaterialTheme.typography.labelMedium)
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Поиск (напр. ластик, слой, mirror, undo)...") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        categories.forEach { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = cat },
                                label = { Text(cat) }
                            )
                        }
                    }

                    filteredPresets.forEach { preset ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    cmd = preset.cmd
                                    value = preset.value
                                    if (label == "Новая" || label.isBlank()) {
                                        label = preset.title.substringBefore(" (")
                                    }
                                },
                            color = if (value == preset.value && cmd == preset.cmd) Color(0xFF263849) else Color(0xFF1E1E24)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(preset.title, style = MaterialTheme.typography.bodyMedium)
                                    Text("${preset.cmd} → ${preset.value.ifEmpty { "папка" }}", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                                }
                                Text(preset.category, style = MaterialTheme.typography.labelSmall, color = Color(0xFF4A90E2))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val updatedList = activeItems.map {
                        if (it.id == target.id) it.copy(label = label, cmd = cmd, value = value, colorHex = colorHex) else it
                    }
                    updateActiveItems(updatedList)
                    editingItem = null
                }) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { editingItem = null }) { Text("Отмена") }
            }
        )
    }
}

@Composable
fun CompactSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, modifier: Modifier = Modifier, onChange: (Float) -> Unit) {
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}
