package com.svrvdx.kripie.overlay

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.text.Editable
import android.text.TextWatcher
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
    private var editorOverlayView: View? = null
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
                if (editorOverlayView == null) hideOverlay()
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
            onDismiss = {
                if (editorOverlayView == null) hideOverlay()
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
                    is KritaEvent.MiddleClick -> if (editorOverlayView == null) armOverlayForStylus()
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
                pieView.updatePinnedItems(config.rootItems)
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
        pieView.isPreviewPinned = false
        pieView.visibility = View.VISIBLE
        pieView.prepareForStylus(config.rootItems, st.brushSize, st.brushOpacity)
    }

    private fun hideOverlay() {
        pieView.isPreviewPinned = false
        pieView.visibility = View.GONE
    }

    private fun saveAndSync(updated: AppConfig) {
        config = updated
        ConfigStorage.save(this, updated)
        pieView.style = updated.style
        pieView.enableDragGestures = updated.style.enableDragGestures
        pieView.updatePinnedItems(updated.rootItems)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // Плавающий живой редактор прямо поверх Krita (с клавиатурным фокусом для ввода команд)
    private fun openInPlaceEditor() {
        if (editorOverlayView != null) return
        val dm = resources.displayMetrics
        val pinX = if (config.style.flipLeft) dm.widthPixels * 0.34f else dm.widthPixels * 0.16f
        val pinY = dm.heightPixels * 0.5f

        pieView.visibility = View.VISIBLE
        pieView.showPinnedAt(pinX, pinY, config.rootItems)

        var activeFolderId: String? = null
        var selectedItemId: String? = config.rootItems.firstOrNull()?.id

        val rootCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = GradientDrawable().apply {
                setColor(0xF218181E.toInt())
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), 0xFF3A3A48.toInt())
            }
        }

        // Верхняя панель заголовка
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTxt = TextView(this).apply {
            text = "Редактор KriPie (поверх Krita)"
            setTextColor(Color.WHITE)
            textSize = 16f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = Button(this).apply {
            text = "Готово ✓"
            setOnClickListener { closeInPlaceEditor() }
        }
        header.addView(titleTxt)
        header.addView(closeBtn)
        rootCard.addView(header)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(content)
        rootCard.addView(scroll)

        fun rebuildEditorBody() {
            content.removeAllViews()

            // 1. Быстрые переключатели стороны, жестов и центра
            val togglesRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val flipBtn = Button(this).apply {
                text = if (config.style.flipLeft) "◀ Влево (Правша)" else "Вправо (Левша) ▶"
                setOnClickListener {
                    saveAndSync(config.copy(style = config.style.copy(flipLeft = !config.style.flipLeft)))
                    val newPinX = if (config.style.flipLeft) dm.widthPixels * 0.34f else dm.widthPixels * 0.16f
                    pieView.showPinnedAt(newPinX, pinY, config.rootItems)
                    rebuildEditorBody()
                }
            }
            val centerBtn = Button(this).apply {
                text = if (config.style.showCenterButton) "Центр (✕): ВКЛ" else "Центр (✕): ВЫКЛ"
                setOnClickListener {
                    saveAndSync(config.copy(style = config.style.copy(showCenterButton = !config.style.showCenterButton)))
                    rebuildEditorBody()
                }
            }
            togglesRow.addView(flipBtn)
            togglesRow.addView(centerBtn)
            content.addView(togglesRow)

            // 2. Ползунки размеров в реальном времени
            fun addLiveSlider(label: String, current: Int, min: Int, max: Int, onUpdate: (Int) -> Unit) {
                val lbl = TextView(this).apply {
                    text = "$label: $current"
                    setTextColor(0xFFCCCCCC.toInt())
                    textSize = 12f
                }
                val sb = SeekBar(this).apply {
                    this.max = max - min
                    progress = (current - min).coerceIn(0, max - min)
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                            if (fromUser) {
                                val v = min + p
                                lbl.text = "$label: $v"
                                onUpdate(v)
                            }
                        }
                        override fun onStartTrackingTouch(s: SeekBar?) {}
                        override fun onStopTrackingTouch(s: SeekBar?) {}
                    })
                }
                content.addView(lbl)
                content.addView(sb)
            }

            addLiveSlider("Ширина дуги X (dp)", config.style.radiusXDp.toInt(), 60, 260) { v ->
                saveAndSync(config.copy(style = config.style.copy(radiusXDp = v.toFloat())))
            }
            addLiveSlider("Высота дуги Y (dp)", config.style.radiusYDp.toInt(), 100, 380) { v ->
                saveAndSync(config.copy(style = config.style.copy(radiusYDp = v.toFloat())))
            }
            addLiveSlider("Размер кнопок (dp)", config.style.nodeRadiusDp.toInt(), 20, 56) { v ->
                saveAndSync(config.copy(style = config.style.copy(nodeRadiusDp = v.toFloat())))
            }
            addLiveSlider("Размер шрифта (sp)", config.style.fontSizeSp.toInt(), 9, 22) { v ->
                saveAndSync(config.copy(style = config.style.copy(fontSizeSp = v.toFloat())))
            }

            // 3. Список кнопок и выбор активной для редактирования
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

            val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            if (folder != null) {
                bar.addView(Button(this).apply {
                    text = "◂ Из папки (${folder.label})"
                    setOnClickListener {
                        activeFolderId = null
                        selectedItemId = config.rootItems.firstOrNull()?.id
                        rebuildEditorBody()
                    }
                })
            }
            bar.addView(Button(this).apply {
                text = "+ Добавить кнопку"
                setOnClickListener {
                    val created = PieItem(UUID.randomUUID().toString(), "Новая", "action", "edit_undo")
                    replaceItems(items + created)
                    selectedItemId = created.id
                    rebuildEditorBody()
                }
            })
            content.addView(bar)

            // Чипы выбора кнопки
            val chipsScroll = HorizontalScrollView(this)
            val chipsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            items.forEach { item ->
                val isSel = item.id == selectedItemId
                chipsRow.addView(Button(this).apply {
                    text = if (isSel) "● ${item.label}" else item.label
                    setOnClickListener {
                        selectedItemId = item.id
                        rebuildEditorBody()
                    }
                })
            }
            chipsScroll.addView(chipsRow)
            content.addView(chipsScroll)

            // 4. Редактор выбранной кнопки
            val target = items.find { it.id == selectedItemId } ?: items.firstOrNull()
            if (target != null) {
                val idx = items.indexOf(target)
                val navRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                navRow.addView(Button(this).apply {
                    text = "▲ Выше"
                    isEnabled = idx > 0
                    setOnClickListener {
                        val mut = items.toMutableList()
                        val t = mut[idx - 1]; mut[idx - 1] = mut[idx]; mut[idx] = t
                        replaceItems(mut); rebuildEditorBody()
                    }
                })
                navRow.addView(Button(this).apply {
                    text = "▼ Ниже"
                    isEnabled = idx < items.lastIndex
                    setOnClickListener {
                        val mut = items.toMutableList()
                        val t = mut[idx + 1]; mut[idx + 1] = mut[idx]; mut[idx] = t
                        replaceItems(mut); rebuildEditorBody()
                    }
                })
                if (target.cmd == "submenu" && folder == null) {
                    navRow.addView(Button(this).apply {
                        text = "Открыть папку ▸"
                        setOnClickListener {
                            activeFolderId = target.id
                            selectedItemId = target.children.firstOrNull()?.id
                            rebuildEditorBody()
                        }
                    })
                }
                navRow.addView(Button(this).apply {
                    text = "Удалить ✕"
                    setOnClickListener {
                        val filtered = items.filterNot { it.id == target.id }
                        replaceItems(filtered)
                        selectedItemId = filtered.firstOrNull()?.id
                        rebuildEditorBody()
                    }
                })
                content.addView(navRow)

                // Палитра цвета кнопки
                val colorScroll = HorizontalScrollView(this)
                val colorRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                BUTTON_COLOR_PALETTE.forEach { (hex, title) ->
                    colorRow.addView(Button(this).apply {
                        text = if (target.colorHex == hex) "✓ $title" else title
                        hex?.let { setBackgroundColor(Color.parseColor(it)) }
                        setTextColor(Color.WHITE)
                        setOnClickListener {
                            replaceItems(items.map { if (it.id == target.id) it.copy(colorHex = hex) else it })
                            rebuildEditorBody()
                        }
                    })
                }
                colorScroll.addView(colorRow)
                content.addView(colorScroll)

                // Поля названия, типа и значения команды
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
                    hint = "Команда Krita (напр. erase_action)"
                    setTextColor(Color.WHITE)
                    setHintTextColor(Color.GRAY)
                }
                val applyTextBtn = Button(this).apply {
                    text = "Применить текст и команду"
                    setOnClickListener {
                        replaceItems(items.map {
                            if (it.id == target.id) it.copy(
                                label = labelEdit.text.toString(),
                                cmd = cmdEdit.text.toString(),
                                value = valEdit.text.toString()
                            ) else it
                        })
                        rebuildEditorBody()
                    }
                }
                content.addView(labelEdit)
                content.addView(cmdEdit)
                content.addView(valEdit)
                content.addView(applyTextBtn)

                // Выбор из списка готовых команд Krita (Spinner)
                val presetTitles = listOf("— Выбрать из списка команд Krita —") + KRITA_COMMAND_PRESETS.map { "${it.category}: ${it.title}" }
                val spinner = Spinner(this).apply {
                    adapter = ArrayAdapter(this@PieOverlayService, android.R.layout.simple_spinner_dropdown_item, presetTitles)
                    onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                        override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                            if (pos > 0) {
                                val preset = KRITA_COMMAND_PRESETS[pos - 1]
                                cmdEdit.setText(preset.cmd)
                                valEdit.setText(preset.value)
                                if (labelEdit.text.toString() == "Новая" || labelEdit.text.isBlank()) {
                                    labelEdit.setText(preset.title.substringBefore(" ("))
                                }
                                replaceItems(items.map {
                                    if (it.id == target.id) it.copy(
                                        label = labelEdit.text.toString(),
                                        cmd = preset.cmd,
                                        value = preset.value
                                    ) else it
                                })
                                rebuildEditorBody()
                            }
                        }
                        override fun onNothingSelected(p: AdapterView<*>?) {}
                    }
                }
                content.addView(spinner)
            }
        }

        rebuildEditorBody()

        val editorParams = WindowManager.LayoutParams(
            (dm.widthPixels * 0.48f).toInt(),
            (dm.heightPixels * 0.78f).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            x = dp(16)
        }

        editorOverlayView = rootCard
        windowManager.addView(rootCard, editorParams)
    }

    private fun closeInPlaceEditor() {
        editorOverlayView?.let {
            runCatching { windowManager.removeView(it) }
            editorOverlayView = null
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
