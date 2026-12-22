package com.svrvdx.kripie.overlay

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*
import com.svrvdx.kripie.ipc.KritaBridge
import com.svrvdx.kripie.ipc.KritaEvent
import com.svrvdx.kripie.model.*
import com.svrvdx.kripie.randomizer.StrokeRandomizer
import kotlinx.coroutines.*
import java.util.UUID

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

    private var itemPopupView: View? = null
    private var config: AppConfig = AppConfig()
    private var isOverlayAttached = false
    private var activeFolderId: String? = null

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
                if (!pieView.isEditModeActive) hideOverlay()
                if (item.cmd.isNotBlank() && item.value.isNotBlank()) {
                    bridge.sendCommand(item.cmd, item.value)
                }
            },
            onAdjustBrush = { cmd, value ->
                bridge.sendCommand(cmd, value)
            },
            onRequestEdit = {
                enterEditMode()
            },
            onFinishEdit = {
                exitEditMode()
            },
            onEditItemDirectly = { clickedItem, nodeX, nodeY ->
                if (clickedItem.cmd == "submenu") {
                    activeFolderId = clickedItem.id
                    closeItemPopup()
                } else {
                    showItemPopoverNear(clickedItem, nodeX, nodeY)
                }
            },
            onMoveItem = { idx, delta ->
                val items = getCurrentEditableItems()
                val newIdx = idx + delta
                if (idx in items.indices && newIdx in items.indices) {
                    val mut = items.toMutableList()
                    val t = mut[newIdx]; mut[newIdx] = mut[idx]; mut[idx] = t
                    replaceCurrentEditableItems(mut)
                }
            },
            onDeleteItem = { idx ->
                val items = getCurrentEditableItems()
                if (idx in items.indices) {
                    val target = items[idx]
                    if (pieView.editingItemId == target.id) closeItemPopup()
                    replaceCurrentEditableItems(items.filterIndexed { i, _ -> i != idx })
                }
            },
            onAddItem = {
                val items = getCurrentEditableItems()
                val created = PieItem(UUID.randomUUID().toString(), "Новая", "action", "edit_undo")
                replaceCurrentEditableItems(items + created)
                val dm = resources.displayMetrics
                showItemPopoverNear(created, dm.widthPixels * 0.5f, dm.heightPixels * 0.5f)
            },
            onUpdateStyle = { newStyle ->
                saveAndSync(config.copy(style = newStyle))
            },
            onDismiss = {
                if (!pieView.isEditModeActive) hideOverlay()
            }
        ).apply {
            style = config.style
            enableDragGestures = config.style.enableDragGestures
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
                    is KritaEvent.MiddleClick -> if (!pieView.isEditModeActive) armOverlayForStylus()
                    is KritaEvent.StrokeEnded -> randomizer.onStrokeEnded(config.randomizer, bridge.state.value)
                    is KritaEvent.StateUpdated -> Unit
                }
            }
        }
    }

    private fun getCurrentEditableItems(): List<PieItem> {
        val folder = activeFolderId?.let { id -> config.rootItems.find { it.id == id } }
        return folder?.children ?: config.rootItems
    }

    private fun replaceCurrentEditableItems(newItems: List<PieItem>) {
        val folder = activeFolderId?.let { id -> config.rootItems.find { it.id == id } }
        if (folder == null) {
            saveAndSync(config.copy(rootItems = newItems))
        } else {
            saveAndSync(config.copy(rootItems = config.rootItems.map {
                if (it.id == folder.id) it.copy(children = newItems) else it
            }))
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_RELOAD_CONFIG -> {
                config = ConfigStorage.load(this)
                pieView.style = config.style
                pieView.enableDragGestures = config.style.enableDragGestures
                pieView.refreshItems(config.rootItems)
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
        pieView.isEditModeActive = false
        pieView.editingItemId = null
        pieView.visibility = View.VISIBLE
        pieView.prepareForStylus(config.rootItems, st.brushSize, st.brushOpacity)
    }

    private fun hideOverlay() {
        pieView.isEditModeActive = false
        pieView.editingItemId = null
        pieView.visibility = View.GONE
    }

    private fun saveAndSync(updated: AppConfig) {
        config = updated
        ConfigStorage.save(this, updated)
        pieView.style = updated.style
        pieView.enableDragGestures = updated.style.enableDragGestures
        pieView.refreshItems(updated.rootItems)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun enterEditMode() {
        val dm = resources.displayMetrics
        activeFolderId = null
        pieView.visibility = View.VISIBLE
        pieView.showPinnedAt(dm.widthPixels * 0.5f, dm.heightPixels * 0.5f, config.rootItems)
    }

    private fun exitEditMode() {
        closeItemPopup()
        hideOverlay()
    }

    private fun showItemPopoverNear(target: PieItem, nodeX: Float, nodeY: Float) {
        closeItemPopup()
        pieView.editingItemId = target.id

        val dm = resources.displayMetrics
        val popW = dp(310)
        val popH = dp(330)
        val offset = dp(65)

        val rawX = if (nodeX > dm.widthPixels * 0.5f) nodeX - popW - offset else nodeX + offset
        val posX = rawX.toInt().coerceIn(dp(12), (dm.widthPixels - popW - dp(12)).coerceAtLeast(dp(12)))
        val posY = (nodeY - popH * 0.45f).toInt().coerceIn(dp(24), (dm.heightPixels - popH - dp(24)).coerceAtLeast(dp(24)))

        val items = getCurrentEditableItems()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(0xF51A1A22.toInt())
                cornerRadius = dp(16).toFloat()
                setStroke(dp(2), 0xFF4CC9FF.toInt())
            }
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topBar.addView(TextView(this).apply {
            text = "Настройка: ${target.label}"
            setTextColor(0xFF4CC9FF.toInt())
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        topBar.addView(Button(this).apply {
            text = "✕"
            setOnClickListener { closeItemPopup() }
        })
        card.addView(topBar)

        val scroll = ScrollView(this)
        val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(inner)
        card.addView(scroll)

        val colorScroll = HorizontalScrollView(this)
        val colorRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        BUTTON_COLOR_PALETTE.forEach { (hex, title) ->
            colorRow.addView(Button(this).apply {
                text = if (target.colorHex == hex) "✓ $title" else title
                hex?.let { setBackgroundColor(Color.parseColor(it)) }
                setTextColor(Color.WHITE)
                setOnClickListener {
                    val updated = target.copy(colorHex = hex)
                    replaceCurrentEditableItems(items.map { if (it.id == target.id) updated else it })
                    showItemPopoverNear(updated, nodeX, nodeY)
                }
            })
        }
        colorScroll.addView(colorRow)
        inner.addView(colorScroll)

        val labelEdit = EditText(this).apply {
            setText(target.label)
            hint = "Название на кнопке"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        val cmdEdit = EditText(this).apply {
            setText(target.cmd)
            hint = "Тип (action / brush_size / submenu)"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        val valEdit = EditText(this).apply {
            setText(target.value)
            hint = "Команда Krita"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        inner.addView(labelEdit)
        inner.addView(cmdEdit)
        inner.addView(valEdit)

        inner.addView(Button(this).apply {
            text = "Применить ✓"
            setOnClickListener {
                val updated = target.copy(
                    label = labelEdit.text.toString(),
                    cmd = cmdEdit.text.toString(),
                    value = valEdit.text.toString()
                )
                replaceCurrentEditableItems(items.map { if (it.id == target.id) updated else it })
                closeItemPopup()
            }
        })

        val presetTitles = listOf("— Выбрать из списка команд Krita —") + KRITA_COMMAND_PRESETS.map { "${it.category}: ${it.title}" }
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@PieOverlayService, android.R.layout.simple_spinner_dropdown_item, presetTitles)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    if (pos > 0) {
                        val preset = KRITA_COMMAND_PRESETS[pos - 1]
                        val nextLabel = if (labelEdit.text.toString() == "Новая" || labelEdit.text.isBlank()) {
                            preset.title.substringBefore(" (")
                        } else labelEdit.text.toString()
                        val updated = target.copy(label = nextLabel, cmd = preset.cmd, value = preset.value)
                        replaceCurrentEditableItems(items.map { if (it.id == target.id) updated else it })
                        showItemPopoverNear(updated, nodeX, nodeY)
                    }
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }
        inner.addView(spinner)

        val popParams = WindowManager.LayoutParams(
            popW,
            popH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = posX
            y = posY
        }

        itemPopupView = card
        windowManager.addView(card, popParams)
    }

    private fun closeItemPopup() {
        pieView.editingItemId = null
        itemPopupView?.let {
            runCatching { windowManager.removeView(it) }
            itemPopupView = null
        }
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
        closeItemPopup()
        bridge.unregister()
        if (isOverlayAttached) {
            runCatching { windowManager.removeView(pieView) }
        }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
