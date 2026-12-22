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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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

        // Живой интерактивный холст-превью внутри приложения
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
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
                                statusMsg = "Жест вверх/вниз → Размер кисти: $value px"
                            } else if (cmd == "brush_opacity") {
                                preview.baseBrushOpacity = value.toIntOrNull() ?: preview.baseBrushOpacity
                                statusMsg = "Жест влево/вправо → Непрозрачность: $value%"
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
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
            )
        }

        // Переключатели в 3 колонки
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

        // Редактор кнопок в 2 колонки
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Кнопки меню (${config.rootItems.size})", style = MaterialTheme.typography.titleMedium)
            Button(onClick = {
                val next = config.rootItems + PieItem(UUID.randomUUID().toString(), "Новая", "action", "edit_undo")
                applyAndSave(config.copy(rootItems = next))
            }) { Text("+ Добавить кнопку") }
        }

        config.rootItems.chunked(2).forEach { pair ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { item ->
                    Card(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier.padding(10.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.label, style = MaterialTheme.typography.titleSmall)
                                Text("${item.cmd}: ${item.value}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                            }
                            Row {
                                TextButton(onClick = { editingItem = item }) { Text("✎") }
                                TextButton(onClick = {
                                    applyAndSave(config.copy(rootItems = config.rootItems.filterNot { it.id == item.id }))
                                }) { Text("✕") }
                            }
                        }
                    }
                }
                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }
    }

    editingItem?.let { target ->
        var label by remember { mutableStateOf(target.label) }
        var cmd by remember { mutableStateOf(target.cmd) }
        var value by remember { mutableStateOf(target.value) }
        AlertDialog(
            onDismissRequest = { editingItem = null },
            title = { Text("Настройка кнопки") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Название") })
                    OutlinedTextField(value = cmd, onValueChange = { cmd = it }, label = { Text("Команда (action / brush_size / submenu)") })
                    OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text("Значение (напр. erase_action)") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    val updatedList = config.rootItems.map {
                        if (it.id == target.id) it.copy(label = label, cmd = cmd, value = value) else it
                    }
                    applyAndSave(config.copy(rootItems = updatedList))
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
