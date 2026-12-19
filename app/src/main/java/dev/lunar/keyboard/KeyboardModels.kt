package dev.lunar.keyboard

enum class LayoutMode {
    ALPHA_DE,
    ALPHA_EN,
    SYMBOLS_1,
    SYMBOLS_2,
    NUMPAD;

    val isAlpha: Boolean
        get() = this == ALPHA_DE || this == ALPHA_EN
}

enum class ShiftState {
    OFF,
    ONCE,
    CAPS_LOCK,
}

enum class FieldKind {
    TEXT,
    EMAIL,
    URI,
    NUMBER,
    PHONE,
    PASSWORD,
}

enum class KeyboardLayoutLocale {
    DE,
    EN,
}

enum class KeyType {
    CHAR,
    SHIFT,
    BACKSPACE,
    SYMBOLS,
    SYMBOLS_2,
    ABC,
    SPACE,
    ACTION,
    LANG,
    VOICE,
    CHIP,
    PASTE,
    CURSOR_LEFT,
    CURSOR_RIGHT,
    DOCK,
    HIDE,
    SUGGESTION,
}

enum class KeyIcon {
    NONE,
    SHIFT_OFF,
    SHIFT_ON,
    CAPS_LOCK,
    BACKSPACE,
    SEARCH,
    GO,
    DONE,
    NEXT,
    SEND,
    RETURN,
    CURSOR_LEFT,
    CURSOR_RIGHT,
    DOCK_TOP,
    DOCK_BOTTOM,
    HIDE_KEYBOARD,
    PASTE,
    MIC,
}

data class SuggestionItem(
    val text: String,
    val replaceLength: Int,
    val isTitle: Boolean = false,
)

class KeySpec(
    val id: String,
    val type: KeyType,
    val label: String = "",
    val text: String? = null,
    val alternates: List<String> = emptyList(),
    val subHint: String? = null,
    val weight: Float = 1f,
    val icon: KeyIcon = KeyIcon.NONE,
    val autofire: Boolean = false,
    val suggestionIndex: Int = -1,
    val suggestionItem: SuggestionItem? = null,
)

class KeyboardLayout(
    val mode: LayoutMode,
    val stripKeys: List<KeySpec>,
    val rows: List<List<KeySpec>>,
    val sideInsetRow: Int = -1,
)
