package com.svrvdx.kripie.model

data class KritaCommandPreset(
    val title: String,
    val category: String,
    val cmd: String,
    val value: String
)

val KRITA_COMMAND_PRESETS = listOf(
    // Инструменты и режимы
    KritaCommandPreset("Ластик (вкл/выкл)", "Инструменты", "action", "erase_action"),
    KritaCommandPreset("Свободная кисть", "Инструменты", "action", "KritaShape/KisToolBrush"),
    KritaCommandPreset("Линия", "Инструменты", "action", "KritaShape/KisToolLine"),
    KritaCommandPreset("Прямоугольник", "Инструменты", "action", "KritaShape/KisToolRectangle"),
    KritaCommandPreset("Эллипс", "Инструменты", "action", "KritaShape/KisToolEllipse"),
    KritaCommandPreset("Заливка", "Инструменты", "action", "KritaFill/KisToolFill"),
    KritaCommandPreset("Градиент", "Инструменты", "action", "KritaFill/KisToolGradient"),
    KritaCommandPreset("Пипетка", "Инструменты", "action", "KritaSelected/KisToolColorSampler"),
    KritaCommandPreset("Трансформация", "Инструменты", "action", "KisToolTransform"),
    KritaCommandPreset("Перемещение", "Инструменты", "action", "KritaTransform/KisToolMove"),
    KritaCommandPreset("Кадрирование", "Инструменты", "action", "KisToolCrop"),

    // Правка и выделение
    KritaCommandPreset("Отменить (Undo)", "Правка", "action", "edit_undo"),
    KritaCommandPreset("Повторить (Redo)", "Правка", "action", "edit_redo"),
    KritaCommandPreset("Очистить слой", "Правка", "action", "clear"),
    KritaCommandPreset("Вырезать", "Правка", "action", "edit_cut"),
    KritaCommandPreset("Копировать", "Правка", "action", "edit_copy"),
    KritaCommandPreset("Вставить", "Правка", "action", "edit_paste"),
    KritaCommandPreset("Лассо (выделение)", "Выделение", "action", "KisToolSelectOutline"),
    KritaCommandPreset("Волшебная палочка", "Выделение", "action", "KisToolSelectContiguous"),
    KritaCommandPreset("Снять выделение", "Выделение", "action", "deselect"),
    KritaCommandPreset("Инвертировать выделение", "Выделение", "action", "invert_selection"),

    // Слои
    KritaCommandPreset("Новый обычный слой", "Слои", "action", "add_new_paint_layer"),
    KritaCommandPreset("Новый векторный слой", "Слои", "action", "add_new_shape_layer"),
    KritaCommandPreset("Дублировать слой", "Слои", "action", "duplicatelayer"),
    KritaCommandPreset("Объединить с нижним", "Слои", "action", "merge_layer"),
    KritaCommandPreset("Удалить слой", "Слои", "action", "remove_layer"),
    KritaCommandPreset("Альфа-замок (Inherit Alpha)", "Слои", "action", "toggle_layer_inherit_alpha"),
    KritaCommandPreset("Блокировка слоя", "Слои", "action", "toggle_layer_lock"),
    KritaCommandPreset("Скрыть/показать слой", "Слои", "action", "toggle_layer_visibility"),

    // Холст и вид
    KritaCommandPreset("Только холст (Tab)", "Холст", "action", "view_show_canvas_only"),
    KritaCommandPreset("Отразить холст по горизонтали", "Холст", "action", "mirror_canvas"),
    KritaCommandPreset("Сбросить поворот холста", "Холст", "action", "reset_canvas_rotation"),
    KritaCommandPreset("Повернуть по часовой", "Холст", "action", "rotate_canvas_right"),
    KritaCommandPreset("Повернуть против часовой", "Холст", "action", "rotate_canvas_left"),
    KritaCommandPreset("Подогнать под экран", "Холст", "action", "zoom_to_100pct"),

    // Цвет и кисть
    KritaCommandPreset("Поменять цвета FG / BG", "Цвет", "action", "swap_selection_colors"),
    KritaCommandPreset("Сбросить цвета (Ч/Б)", "Цвет", "action", "reset_fg_bg"),
    KritaCommandPreset("Осветлить цвет", "Цвет", "action", "make_brush_color_lighter"),
    KritaCommandPreset("Затемнить цвет", "Цвет", "action", "make_brush_color_darker"),
    KritaCommandPreset("Увеличить размер кисти", "Кисть", "action", "increase_brush_size"),
    KritaCommandPreset("Уменьшить размер кисти", "Кисть", "action", "decrease_brush_size"),
    KritaCommandPreset("Размер кисти = 10 px", "Кисть", "brush_size", "10"),
    KritaCommandPreset("Размер кисти = 50 px", "Кисть", "brush_size", "50"),
    KritaCommandPreset("Непрозрачность = 100%", "Кисть", "brush_opacity", "100"),
    KritaCommandPreset("Непрозрачность = 50%", "Кисть", "brush_opacity", "50"),

    // Папка
    KritaCommandPreset("Подменю (папка кнопок)", "Структура", "submenu", "")
)

val BUTTON_COLOR_PALETTE = listOf(
    null to "По умолчанию",
    "#E6D32F2F" to "Красный",
    "#E6E65100" to "Оранжевый",
    "#E6F9A825" to "Жёлтый",
    "#E62E7D32" to "Зелёный",
    "#E600838F" to "Бирюзовый",
    "#E61565C0" to "Синий",
    "#E66A1B9A" to "Фиолетовый",
    "#E6AD1457" to "Розовый",
    "#E637474F" to "Графит"
)
