package com.svrvdx.kripie

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.svrvdx.kripie.overlay.PieOverlayService

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    KriPieMinimalScreen()
                }
            }
        }
    }
}

@Composable
fun KriPieMinimalScreen() {
    val context = LocalContext.current
    var hasOverlayPerm by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var statusText by remember {
        mutableStateOf(
            if (Settings.canDrawOverlays(context)) "Разрешение выдано. Можно запускать сервис."
            else "Выдайте разрешение поверх окон для работы оверлея."
        )
    }

    LaunchedEffect(Unit) {
        hasOverlayPerm = Settings.canDrawOverlays(context)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.widthIn(max = 360.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "KriPie",
                style = MaterialTheme.typography.headlineMedium
            )

            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Button(
                onClick = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    context.startActivity(intent)
                    statusText = "После включения переключателя вернитесь и нажмите «Запустить сервис»"
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (hasOverlayPerm) "Разрешение поверх окон ✓" else "Выдать разрешение поверх окон")
            }

            Button(
                onClick = {
                    hasOverlayPerm = Settings.canDrawOverlays(context)
                    if (hasOverlayPerm) {
                        context.startForegroundService(Intent(context, PieOverlayService::class.java))
                        statusText = "Сервис оверлея запущен"
                    } else {
                        statusText = "Сначала выдайте разрешение поверх окон"
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Запустить сервис")
            }
        }
    }
}
