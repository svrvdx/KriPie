package com.svrvdx.kripie

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.svrvdx.kripie.model.ConfigStorage
import com.svrvdx.kripie.model.FanSide
import com.svrvdx.kripie.model.SectorShape
import com.svrvdx.kripie.overlay.PieOverlayService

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
    var statusMsg by remember { mutableStateOf("") }

    fun applyAndSave(updated: com.svrvdx.kripie.model.AppConfig) {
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
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("KriPie — Pie Menu для Krita", style = MaterialTheme.typography.headlineSmall)

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!hasOverlayPerm) {
                Button(onClick = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    context.startActivity(intent)
                }) {
                    Text("Разрешить поверх окон")
                }
            }
            Button(onClick = {
                hasOverlayPerm = Settings.canDrawOverlays(context)
                if (hasOverlayPerm) {
                    context.startForegroundService(Intent(context, PieOverlayService::class.java))
                    statusMsg = "Сервис запущен"
                }
            }) {
                Text("Запустить сервис")
            }
            OutlinedButton(onClick = {
                context.startForegroundService(
                    Intent(context, PieOverlayService::class.java).apply {
                        action = PieOverlayService.ACTION_TEST_SHOW
                    }
                )
            }) {
                Text("Тест меню")
            }
        }

        if (statusMsg.isNotEmpty()) {
            Text(statusMsg, color = MaterialTheme.colorScheme.primary)
        }

        HorizontalDivider()
        Text("Калибровка координат S Pen", style = MaterialTheme.typography.titleMedium)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = config.style.scaleCoordsByDensity,
                onCheckedChange = { applyAndSave(config.copy(style = config.style.copy(scaleCoordsByDensity = it))) }
            )
            Text("Масштабировать координаты Krita на density экрана")
        }

        Text("Коррекция смещения X: ${config.style.offsetXDp.toInt()} dp")
        Slider(
            value = config.style.offsetXDp,
            onValueChange = { applyAndSave(config.copy(style = config.style.copy(offsetXDp = it))) },
            valueRange = -150f..150f
        )

        Text("Коррекция смещения Y: ${config.style.offsetYDp.toInt()} dp")
        Slider(
            value = config.style.offsetYDp,
            onValueChange = { applyAndSave(config.copy(style = config.style.copy(offsetYDp = it))) },
            valueRange = -150f..150f
        )

        HorizontalDivider()
        Text("Форма и ориентация меню", style = MaterialTheme.typography.titleMedium)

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
                    label = { Text(title) }
                )
            }
        }

        if (config.style.shape == SectorShape.HALF_OVAL) {
            Text("Сторона раскрытия (правша / левша):", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = config.style.fanSide == FanSide.LEFT,
                    onClick = { applyAndSave(config.copy(style = config.style.copy(fanSide = FanSide.LEFT))) },
                    label = { Text("◀ Влево (Правша)") }
                )
                FilterChip(
                    selected = config.style.fanSide == FanSide.RIGHT,
                    onClick = { applyAndSave(config.copy(style = config.style.copy(fanSide = FanSide.RIGHT))) },
                    label = { Text("Вправо (Левша) ▶") }
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = config.style.autoFlipAtEdge,
                    onCheckedChange = { applyAndSave(config.copy(style = config.style.copy(autoFlipAtEdge = it))) }
                )
                Text("Авто-переворот у края экрана")
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = config.style.showSpokes,
                    onCheckedChange = { applyAndSave(config.copy(style = config.style.copy(showSpokes = it))) }
                )
                Text("Показывать спицы от центра")
            }

            Text("Ширина полуовала (Radius X): ${config.style.radiusXDp.toInt()} dp")
            Slider(
                value = config.style.radiusXDp,
                onValueChange = { applyAndSave(config.copy(style = config.style.copy(radiusXDp = it))) },
                valueRange = 80f..220f
            )

            Text("Высота полуовала (Radius Y): ${config.style.radiusYDp.toInt()} dp")
            Slider(
                value = config.style.radiusYDp,
                onValueChange = { applyAndSave(config.copy(style = config.style.copy(radiusYDp = it))) },
                valueRange = 120f..320f
            )

            Text("Угол веера: ${config.style.fanSpanDegrees.toInt()}°")
            Slider(
                value = config.style.fanSpanDegrees,
                onValueChange = { applyAndSave(config.copy(style = config.style.copy(fanSpanDegrees = it))) },
                valueRange = 90f..180f
            )

            Text("Размер кнопок: ${config.style.nodeRadiusDp.toInt()} dp")
            Slider(
                value = config.style.nodeRadiusDp,
                onValueChange = { applyAndSave(config.copy(style = config.style.copy(nodeRadiusDp = it))) },
                valueRange = 20f..48f
            )
        } else {
            Text("Внешний радиус: ${config.style.outerRadiusDp.toInt()} dp")
            Slider(
                value = config.style.outerRadiusDp,
                onValueChange = { applyAndSave(config.copy(style = config.style.copy(outerRadiusDp = it))) },
                valueRange = 110f..280f
            )

            Text("Внутренний радиус: ${config.style.innerRadiusDp.toInt()} dp")
            Slider(
                value = config.style.innerRadiusDp,
                onValueChange = { applyAndSave(config.copy(style = config.style.copy(innerRadiusDp = it))) },
                valueRange = 30f..110f
            )
        }

        HorizontalDivider()
        Text("Рандомизатор мазков (stroke_ended)", style = MaterialTheme.typography.titleMedium)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = config.randomizer.enabled,
                onCheckedChange = { applyAndSave(config.copy(randomizer = config.randomizer.copy(enabled = it))) }
            )
            Text("Включить авто-рандомизацию")
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = config.randomizer.randomizeSize,
                onCheckedChange = { applyAndSave(config.copy(randomizer = config.randomizer.copy(randomizeSize = it))) }
            )
            Text("Размер кисти (${config.randomizer.minSize.toInt()}..${config.randomizer.maxSize.toInt()})")
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = config.randomizer.randomizeAngle,
                onCheckedChange = { applyAndSave(config.copy(randomizer = config.randomizer.copy(randomizeAngle = it))) }
            )
            Text("Угол кисти (0..359°)")
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = config.randomizer.randomizeOpacity,
                onCheckedChange = { applyAndSave(config.copy(randomizer = config.randomizer.copy(randomizeOpacity = it))) }
            )
            Text("Непрозрачность (${config.randomizer.minOpacity}..${config.randomizer.maxOpacity}%)")
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = config.randomizer.randomizeFgHue,
                onCheckedChange = { applyAndSave(config.copy(randomizer = config.randomizer.copy(randomizeFgHue = it))) }
            )
            Text("Сдвиг оттенка FG (±${config.randomizer.hueJitter}°)")
        }

        HorizontalDivider()
        Text("Конфигурация JSON (меню и команды)", style = MaterialTheme.typography.titleMedium)

        OutlinedTextField(
            value = jsonText,
            onValueChange = { jsonText = it },
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp),
            textStyle = MaterialTheme.typography.bodySmall
        )

        Button(onClick = {
            runCatching { ConfigStorage.fromJson(jsonText) }
                .onSuccess {
                    applyAndSave(it)
                    statusMsg = "JSON применён!"
                }
                .onFailure {
                    statusMsg = "Ошибка JSON: ${it.message}"
                }
        }) {
            Text("Применить JSON")
        }
    }
}
