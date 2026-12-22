package com.svrvdx.kripie.overlay

import android.app.*
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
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

    private class SpectrumBarView(
        context: Context,
        private val onColorPicked: (String) -> Unit
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = 0x88FFFFFF.toInt()
        }
        private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            color = Color.WHITE
        }
        private var selectedX = -1f

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w > 0) {
                val colors = intArrayOf(
                    Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN,
                    Color.BLUE, Color.MAGENTA, Color.RED, Color.WHITE, Color.DKGRAY
                )
                paint.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, colors, null, Shader.TileMode.CLAMP)
            }
        }

        override fun onDraw(canvas: Canvas) {
            val r = height / 2f
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, paint)
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, borderPaint)
            if (selectedX in 0f..width.toFloat()) {
                canvas.drawCircle(selectedX, height / 2f, height * 0.42f, markerPaint)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_MOVE) {
                if (width > 0) {
                    val x = event.x.coerceIn(0f, width.toFloat())
                    selectedX = x
                    val norm = x / width.toFloat()
                    val color = when {
                        norm < 0.78f -> {
                            val hue = (norm / 0.78f) * 360f
                            Color.HSVToColor(floatArrayOf(hue, 0.85f, 0.92f))
                        }
                        norm < 0.90f -> {
                            val v = ((norm - 0.78f) / 0.12f)
                            Color.HSVToColor(floatArrayOf(0f, 0f, 0.35f + v * 0.65f))
                        }
                        else -> 0xFF1E1E24.toInt()
                    }
                    val hex = String.format("#E6%06X", 0xFFFFFF and color)
                    onColorPicked(hex)
                    invalidate()
                }
                return true
            }
            return super.onTouchEvent(event)
        }
    }

    private fun showItemPopoverNear(target: PieItem, nodeX: Float, nodeY: Float) {
        closeItemPopup()
        pieView.editingItemId = target.id
        var currentTarget = target

        val dm = resources.displayMetrics
        val popW = dp(330)
        val popH = dp(470)
        val offset = dp(65)

        val rawX = if (nodeX > dm.widthPixels * 0.5f) nodeX - popW - offset else nodeX + offset
        val posX = rawX.toInt().coerceIn(dp(12), (dm.widthPixels - popW - dp(12)).coerceAtLeast(dp(12)))
        val posY = (nodeY - popH * 0.45f).toInt().coerceIn(dp(16), (dm.heightPixels - popH - dp(16)).coerceAtLeast(dp(16)))

        fun updateCurrentItem(updated: PieItem) {
            currentTarget = updated
            val items = getCurrentEditableItems()
            replaceCurrentEditableItems(items.map { if (it.id == updated.id) updated else it })
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(0xF716161E.toInt())
                cornerRadius = dp(16).toFloat()
                setStroke(dp(2), 0xFF4CC9FF.toInt())
            }
        }

        val titleView = TextView(this).apply {
            text = "Кнопка: ${currentTarget.label}"
            setTextColor(0xFF4CC9FF.toInt())
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topBar.addView(titleView)
        topBar.addView(Button(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            setOnClickListener { closeItemPopup() }
        })
        card.addView(topBar)

        val scroll = ScrollView(this)
        val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(inner)
        card.addView(scroll)

        // 1. Компактные круглые цвета БЕЗ подписей
        val swatchesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(6))
        }
        val hexEdit = EditText(this).apply {
            setText(currentTarget.colorHex ?: "#E01E1E24")
            hint = "#HEX"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val swatchViews = mutableListOf<View>()
        fun refreshSwatchBorders(selectedHex: String?) {
            BUTTON_COLOR_PALETTE.forEachIndexed { i, (hex, _) ->
                val v = swatchViews.getOrNull(i) ?: return@forEachIndexed
                val isSelected = selectedHex.equals(hex, ignoreCase = true)
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(hex?.let { runCatching { Color.parseColor(it) }.getOrDefault(0xFF2B2B36.toInt()) } ?: 0xFF2B2B36.toInt())
                    setStroke(dp(if (isSelected) 3 else 1), if (isSelected) Color.WHITE else 0x66FFFFFF)
                }
            }
        }

        BUTTON_COLOR_PALETTE.forEach { (hex, _) ->
            val dot = View(this).apply {
                val sz = dp(24)
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply { setMargins(dp(3), 0, dp(3), 0) }
                setOnClickListener {
                    val updated = currentTarget.copy(colorHex = hex)
                    updateCurrentItem(updated)
                    hexEdit.setText(hex ?: "#E01E1E24")
                    refreshSwatchBorders(hex)
                }
            }
            swatchViews.add(dot)
            swatchesRow.addView(dot)
        }
        refreshSwatchBorders(currentTarget.colorHex)
        inner.addView(swatchesRow)

        // 2. Полоса цветового спектра
        val spectrum = SpectrumBarView(this) { pickedHex ->
            val updated = currentTarget.copy(colorHex = pickedHex)
            updateCurrentItem(updated)
            hexEdit.setText(pickedHex)
            refreshSwatchBorders(pickedHex)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(24)).apply {
                setMargins(0, dp(2), 0, dp(6))
            }
        }
        inner.addView(spectrum)

        // 3. Поле HEX + кнопки Копировать / Вставить / Применить
        val hexRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        hexRow.addView(hexEdit)
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        hexRow.addView(Button(this).apply {
            text = "Копир."
            textSize = 11f
            setTextColor(Color.WHITE)
            setOnClickListener {
                clipboard.setPrimaryClip(ClipData.newPlainText("KriPie Color", hexEdit.text.toString()))
                Toast.makeText(this@PieOverlayService, "Скопировано: ${hexEdit.text}", Toast.LENGTH_SHORT).show()
            }
        })
        hexRow.addView(Button(this).apply {
            text = "Встав."
            textSize = 11f
            setTextColor(Color.WHITE)
            setOnClickListener {
                val clip = clipboard.primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
                if (clip.isNotEmpty()) {
                    val formatted = if (clip.startsWith("#")) clip else "#$clip"
                    if (runCatching { Color.parseColor(formatted) }.isSuccess) {
                        hexEdit.setText(formatted)
                        val updated = currentTarget.copy(colorHex = formatted)
                        updateCurrentItem(updated)
                        refreshSwatchBorders(formatted)
                    }
                }
            }
        })
        hexRow.addView(Button(this).apply {
            text = "ОК"
            textSize = 11f
            setTextColor(Color.WHITE)
            setOnClickListener {
                val raw = hexEdit.text.toString().trim()
                val formatted = if (raw.startsWith("#")) raw else "#$raw"
                if (runCatching { Color.parseColor(formatted) }.isSuccess) {
                    val updated = currentTarget.copy(colorHex = formatted)
                    updateCurrentItem(updated)
                    refreshSwatchBorders(formatted)
                }
            }
        })
        inner.addView(hexRow)

        // 4. Поля названия и команды (с белым читаемым текстом!)
        val labelEdit = EditText(this).apply {
            setText(currentTarget.label)
            hint = "Название на кнопке"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
        }
        val cmdEdit = EditText(this).apply {
            setText(currentTarget.cmd)
            hint = "Тип (action / brush_size / submenu)"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
        }
        val valEdit = EditText(this).apply {
            setText(currentTarget.value)
            hint = "Команда Krita"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
        }
        inner.addView(labelEdit)
        inner.addView(cmdEdit)
        inner.addView(valEdit)

        inner.addView(Button(this).apply {
            text = "Применить текст и команду ✓"
            setTextColor(Color.WHITE)
            setOnClickListener {
                val updated = currentTarget.copy(
                    label = labelEdit.text.toString(),
                    cmd = cmdEdit.text.toString(),
                    value = valEdit.text.toString()
                )
                updateCurrentItem(updated)
                closeItemPopup()
            }
        })

        // 5. Живой поиск по списку команд с белым читаемым текстом!
        val searchEdit = EditText(this).apply {
            hint = "🔍 Поиск команды (ластик, слой, undo...)"
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF90CAF9.toInt())
        }
        inner.addView(searchEdit)

        val presetsListContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        inner.addView(presetsListContainer)

        fun renderFilteredPresets(query: String) {
            presetsListContainer.removeAllViews()
            val q = query.trim().lowercase()
            val filtered = if (q.isEmpty()) {
                KRITA_COMMAND_PRESETS
            } else {
                KRITA_COMMAND_PRESETS.filter {
                    it.title.lowercase().contains(q) ||
                    it.value.lowercase().contains(q) ||
                    it.category.lowercase().contains(q)
                }
            }

            if (filtered.isEmpty()) {
                presetsListContainer.addView(TextView(this).apply {
                    text = "Ничего не найдено — впишите команду вручную выше"
                    setTextColor(Color.LTGRAY)
                    textSize = 12f
                    setPadding(dp(4), dp(6), dp(4), dp(6))
                })
                return
            }

            filtered.forEach { preset ->
                presetsListContainer.addView(TextView(this).apply {
                    text = "[${preset.category}] ${preset.title}  (${preset.value})"
                    setTextColor(Color.WHITE)
                    textSize = 13f
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    background = GradientDrawable().apply {
                        setColor(0xFF252532.toInt())
                        cornerRadius = dp(8).toFloat()
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { setMargins(0, dp(3), 0, dp(3)) }
                    setOnClickListener {
                        val nextLabel = if (labelEdit.text.toString() == "Новая" || labelEdit.text.isBlank()) {
                            preset.title.substringBefore(" (")
                        } else labelEdit.text.toString()
                        labelEdit.setText(nextLabel)
                        cmdEdit.setText(preset.cmd)
                        valEdit.setText(preset.value)
                        titleView.text = "Кнопка: $nextLabel"
                        val updated = currentTarget.copy(label = nextLabel, cmd = preset.cmd, value = preset.value)
                        updateCurrentItem(updated)
                    }
                })
            }
        }

        renderFilteredPresets("")
        searchEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderFilteredPresets(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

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
