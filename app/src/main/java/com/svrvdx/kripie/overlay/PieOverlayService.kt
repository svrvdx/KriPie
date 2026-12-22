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

    private var toolbarView: View? = null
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
                if (toolbarView == null) hideOverlay()
                if (item.cmd.isNotBlank() && item.value.isNotBlank()) {
                    bridge.sendCommand(item.cmd, item.value)
                }
            },
            onAdjustBrush = { cmd, value ->
                bridge.sendCommand(cmd, value)
            },
            onRequestEdit = {
                openInPlaceEditor()
            },
            onEditItemDirectly = { clickedItem, nodeX, nodeY ->
                if (clickedItem.cmd == "submenu") {
                    activeFolderId = clickedItem.id
                    closeItemPopup()
                    rebuildToolbar()
                } else {
                    showItemPopoverNear(clickedItem, nodeX, nodeY)
                }
            },
            onDismiss = {
                if (toolbarView == null) hideOverlay()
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
                    is KritaEvent.MiddleClick -> if (toolbarView == null) armOverlayForStylus()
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

    private var toolbarContainer: LinearLayout? = null

    private fun openInPlaceEditor() {
        if (toolbarView != null) return
        val dm = resources.displayMetrics
        val pinX = dm.widthPixels * 0.5f
        val pinY = dm.heightPixels * 0.52f

        activeFolderId = null
        pieView.visibility = View.VISIBLE
        pieView.showPinnedAt(pinX, pinY, config.rootItems)

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(0xEE18181E.toInt())
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), 0xFFFFB74D.toInt())
            }
        }
        toolbarContainer = bar
        rebuildToolbar()

        val barParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(16)
        }

        toolbarView = bar
        windowManager.addView(bar, barParams)
    }

    private fun rebuildToolbar() {
        val bar = toolbarContainer ?: return
        bar.removeAllViews()

        val folder = activeFolderId?.let { id -> config.rootItems.find { it.id == id } }
        val items = folder?.children ?: config.rootItems

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row1.addView(TextView(this).apply {
            text = "Тапните по любой кнопке круга для настройки   "
            setTextColor(0xFFFFB74D.toInt())
            textSize = 13f
        })
        if (folder != null) {
            row1.addView(Button(this).apply {
                text = "◂ Назад"
                setOnClickListener {
                    activeFolderId = null
                    closeItemPopup()
                    val dm = resources.displayMetrics
                    pieView.showPinnedAt(dm.widthPixels * 0.5f, dm.heightPixels * 0.52f, config.rootItems)
                    rebuildToolbar()
                }
            })
        }
        row1.addView(Button(this).apply {
            text = "+ Кнопка"
            setOnClickListener {
                val created = PieItem(UUID.randomUUID().toString(), "Новая", "action", "edit_undo")
                val updatedList = items + created
                if (folder == null) {
                    saveAndSync(config.copy(rootItems = updatedList))
                } else {
                    saveAndSync(config.copy(rootItems = config.rootItems.map {
                        if (it.id == folder.id) it.copy(children = updatedList) else it
                    }))
                }
                val dm = resources.displayMetrics
                showItemPopoverNear(created, dm.widthPixels * 0.5f, dm.heightPixels * 0.5f)
            }
        })
        row1.addView(Button(this).apply {
            text = if (config.style.flipLeft) "◀ Влево" else "Вправо ▶"
            setOnClickListener {
                saveAndSync(config.copy(style = config.style.copy(flipLeft = !config.style.flipLeft)))
                rebuildToolbar()
            }
        })
        row1.addView(Button(this).apply {
            text = if (config.style.showCenterButton) "Центр: ВКЛ" else "Центр: ВЫКЛ"
            setOnClickListener {
                saveAndSync(config.copy(style = config.style.copy(showCenterButton = !config.style.showCenterButton)))
                rebuildToolbar()
            }
        })
        row1.addView(Button(this).apply {
            text = "Готово ✓"
            setOnClickListener { closeInPlaceEditor() }
        })
        bar.addView(row1)

        // Компактная строка быстрых размеров дуги и узлов
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun addMiniSlider(title: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(6), 0, dp(6), 0)
                layoutParams = LinearLayout.LayoutParams(dp(135), LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            val tv = TextView(this).apply {
                text = "$title: $value"
                setTextColor(Color.LTGRAY)
                textSize = 11f
            }
            val sb = SeekBar(this).apply {
                this.max = max - min
                progress = (value - min).coerceIn(0, max - min)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                        if (fromUser) {
                            val v = min + p
                            tv.text = "$title: $v"
                            onChange(v)
                        }
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
            }
            box.addView(tv)
            box.addView(sb)
            row2.addView(box)
        }

        addMiniSlider("Ширина X", config.style.radiusXDp.toInt(), 60, 260) { v ->
            saveAndSync(config.copy(style = config.style.copy(radiusXDp = v.toFloat())))
        }
        addMiniSlider("Высота Y", config.style.radiusYDp.toInt(), 100, 380) { v ->
            saveAndSync(config.copy(style = config.style.copy(radiusYDp = v.toFloat())))
        }
        addMiniSlider("Узел", config.style.nodeRadiusDp.toInt(), 20, 56) { v ->
            saveAndSync(config.copy(style = config.style.copy(nodeRadiusDp = v.toFloat())))
        }
        addMiniSlider("Шрифт", config.style.fontSizeSp.toInt(), 9, 22) { v ->
            saveAndSync(config.copy(style = config.style.copy(fontSizeSp = v.toFloat())))
        }
        bar.addView(row2)
    }

    // Всплывающая карточка настройки прямо рядом с нажатой кнопкой веера!
    private fun showItemPopoverNear(target: PieItem, nodeX: Float, nodeY: Float) {
        closeItemPopup()
        pieView.editingItemId = target.id

        val dm = resources.displayMetrics
        val popW = dp(330)
        val popH = dp(390)
        val offset = dp(52)

        // Размещаем карточку с противоположной стороны от кнопки, чтобы она не перекрывала её саму
        val rawX = if (nodeX > dm.widthPixels * 0.5f) {
            nodeX - popW - offset
        } else {
            nodeX + offset
        }
        val posX = rawX.toInt().coerceIn(dp(12), (dm.widthPixels - popW - dp(12)).coerceAtLeast(dp(12)))
        val posY = (nodeY - popH * 0.45f).toInt().coerceIn(dp(95), (dm.heightPixels - popH - dp(16)).coerceAtLeast(dp(95)))

        val folder = activeFolderId?.let { id -> config.rootItems.find { it.id == id } }
        val items = folder?.children ?: config.rootItems

        fun replaceItems(newItems: List<PieItem>) {
            if (folder == null) {
                saveAndSync(config.copy(rootItems = newItems))
            } else {
                saveAndSync(config.copy(rootItems = config.rootItems.map {
                    if (it.id == folder.id) it.copy(children = newItems) else it
                }))
            }
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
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
            text = "Кнопка: ${target.label}"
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

        // Перемещение и удаление
        val idx = items.indexOfFirst { it.id == target.id }
        val actRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actRow.addView(Button(this).apply {
            text = "▲"
            isEnabled = idx > 0
            setOnClickListener {
                val mut = items.toMutableList()
                val t = mut[idx - 1]; mut[idx - 1] = mut[idx]; mut[idx] = t
                replaceItems(mut)
                showItemPopoverNear(target, nodeX, nodeY)
            }
        })
        actRow.addView(Button(this).apply {
            text = "▼"
            isEnabled = idx >= 0 && idx < items.lastIndex
            setOnClickListener {
                val mut = items.toMutableList()
                val t = mut[idx + 1]; mut[idx + 1] = mut[idx]; mut[idx] = t
                replaceItems(mut)
                showItemPopoverNear(target, nodeX, nodeY)
            }
        })
        actRow.addView(Button(this).apply {
            text = "Удалить"
            setOnClickListener {
                replaceItems(items.filterNot { it.id == target.id })
                closeItemPopup()
            }
        })
        inner.addView(actRow)

        // Палитра цветов
        val colorScroll = HorizontalScrollView(this)
        val colorRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        BUTTON_COLOR_PALETTE.forEach { (hex, title) ->
            colorRow.addView(Button(this).apply {
                text = if (target.colorHex == hex) "✓ $title" else title
                hex?.let { setBackgroundColor(Color.parseColor(it)) }
                setTextColor(Color.WHITE)
                setOnClickListener {
                    val updated = target.copy(colorHex = hex)
                    replaceItems(items.map { if (it.id == target.id) updated else it })
                    showItemPopoverNear(updated, nodeX, nodeY)
                }
            })
        }
        colorScroll.addView(colorRow)
        inner.addView(colorScroll)

        // Поля текста и команды
        val labelEdit = EditText(this).apply {
            setText(target.label)
            hint = "Название"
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
            text = "Сохранить текст и команду ✓"
            setOnClickListener {
                val updated = target.copy(
                    label = labelEdit.text.toString(),
                    cmd = cmdEdit.text.toString(),
                    value = valEdit.text.toString()
                )
                replaceItems(items.map { if (it.id == target.id) updated else it })
                showItemPopoverNear(updated, nodeX, nodeY)
            }
        })

        // Выбор из списка команд Krita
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
                        replaceItems(items.map { if (it.id == target.id) updated else it })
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

    private fun closeInPlaceEditor() {
        closeItemPopup()
        toolbarContainer = null
        toolbarView?.let {
            runCatching { windowManager.removeView(it) }
            toolbarView = null
        }
        hideOverlay()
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
        closeInPlaceEditor()
        bridge.unregister()
        if (isOverlayAttached) {
            runCatching { windowManager.removeView(pieView) }
        }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
