package com.svrvdx.kripie.overlay

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.IBinder
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.svrvdx.kripie.ipc.KritaBridge
import com.svrvdx.kripie.ipc.KritaEvent
import com.svrvdx.kripie.model.AppConfig
import com.svrvdx.kripie.model.ConfigStorage
import com.svrvdx.kripie.randomizer.StrokeRandomizer
import kotlinx.coroutines.*

class PieOverlayService : Service() {

    companion object {
        const val ACTION_RELOAD_CONFIG = "com.svrvdx.kripie.RELOAD_CONFIG"
        const val ACTION_TEST_SHOW = "com.svrvdx.kripie.TEST_SHOW"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private lateinit var bridge: KritaBridge
    private lateinit var randomizer: StrokeRandomizer
    private lateinit var pieView: PieMenuView
    private var config: AppConfig = AppConfig()
    private var isOverlayAttached = false

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        config = ConfigStorage.load(this)
        bridge = KritaBridge(this)
        randomizer = StrokeRandomizer(bridge)

        pieView = PieMenuView(
            context = this,
            onSelectItem = { item ->
                hideOverlay()
                if (item.cmd.isNotBlank() && item.value.isNotBlank()) {
                    bridge.sendCommand(item.cmd, item.value)
                }
            },
            onAdjustBrush = { cmd, value ->
                bridge.sendCommand(cmd, value)
            },
            onDismiss = { hideOverlay() }
        ).apply {
            style = config.style
            visibility = View.GONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        windowManager.addView(pieView, params)
        isOverlayAttached = true

        bridge.register()
        scope.launch {
            bridge.events.collect { event ->
                when (event) {
                    is KritaEvent.MiddleClick -> armOverlayForStylus()
                    is KritaEvent.StrokeEnded -> randomizer.onStrokeEnded(config.randomizer, bridge.state.value)
                    is KritaEvent.StateUpdated -> Unit
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_RELOAD_CONFIG -> {
                config = ConfigStorage.load(this)
                pieView.style = config.style
            }
            ACTION_TEST_SHOW -> {
                val dm = resources.displayMetrics
                val st = bridge.state.value
                pieView.visibility = View.VISIBLE
                pieView.post {
                    pieView.showImmediatelyAt(dm.widthPixels / 2f, dm.heightPixels / 2f, config.rootItems, st.brushSize, st.brushOpacity)
                }
            }
        }
        return START_STICKY
    }

    private fun armOverlayForStylus() {
        val st = bridge.state.value
        pieView.visibility = View.VISIBLE
        pieView.prepareForStylus(config.rootItems, st.brushSize, st.brushOpacity)
    }

    private fun hideOverlay() {
        pieView.visibility = View.GONE
    }

    private fun startForegroundNotification() {
        val channelId = "kripie_overlay_channel"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(channelId, "KriPie Overlay", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = Notification.Builder(this, channelId)
            .setContentTitle("KriPie активен")
            .setContentText("Ожидание S Pen в Krita")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .build()
        startForeground(101, notification)
    }

    override fun onDestroy() {
        bridge.unregister()
        if (isOverlayAttached) {
            runCatching { windowManager.removeView(pieView) }
        }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
