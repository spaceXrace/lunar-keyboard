package dev.lunar.keyboard

object KeyboardLayouts {

    private data class Row1Def(val ch: String, val digit: String, val accents: List<String>)

    fun build(
        mode: LayoutMode,
        shift: ShiftState,
        dockTop: Boolean,
        alphaDe: Boolean,
        pasteText: String?,
        fieldKind: FieldKind,
        actionIcon: KeyIcon,
        voiceAvailable: Boolean = false,
    ): KeyboardLayout {
        val shifted = shift != ShiftState.OFF
        val strip = buildStripKeys(mode, dockTop, alphaDe, pasteText, fieldKind, voiceAvailable)
        val rows = when (mode) {
            LayoutMode.ALPHA_DE -> alphaRows(de = true, shift = shift, shifted = shifted, actionIcon = actionIcon)
            LayoutMode.ALPHA_EN -> alphaRows(de = false, shift = shift, shifted = shifted, actionIcon = actionIcon)
            LayoutMode.SYMBOLS_1 -> symbolsOneRows(actionIcon)
            LayoutMode.SYMBOLS_2 -> symbolsTwoRows(actionIcon)
            LayoutMode.NUMPAD -> numpadRows(phone = fieldKind == FieldKind.PHONE, actionIcon = actionIcon)
        }
        return KeyboardLayout(
            mode = mode,
            stripKeys = strip,
            rows = rows,
            sideInsetRow = if (mode.isAlpha) 1 else -1,
        )
    }

    private fun buildStripKeys(
        mode: LayoutMode,
        dockTop: Boolean,
        alphaDe: Boolean,
        pasteText: String?,
        fieldKind: FieldKind,
        voiceAvailable: Boolean,
    ): List<KeySpec> {
        val keys = ArrayList<KeySpec>()
        keys += KeySpec(
            id = "strip:lang",
            type = KeyType.LANG,
            label = if (alphaDe) "DE" else "EN",
        )
        if (voiceAvailable) {
            keys += KeySpec(
                id = "strip:voice",
                type = KeyType.VOICE,
                icon = KeyIcon.MIC,
            )
        }
        if (!pasteText.isNullOrEmpty()) {
            val clipped = if (pasteText.length > 12) pasteText.take(12) + "\u2026" else pasteText
            val label = "\"$clipped\""
            keys += KeySpec(
                id = "strip:paste",
                type = KeyType.PASTE,
                label = label,
                text = pasteText,
                icon = KeyIcon.PASTE,
            )
        }
        if (mode != LayoutMode.NUMPAD) {
            val chips: List<String> = when (fieldKind) {
                FieldKind.EMAIL -> listOf("@gmail.com", "@icloud.com", "@outlook.com")
                FieldKind.URI -> listOf("https://", "www.")
                else -> emptyList()
            }
            chips.forEachIndexed { index, chip ->
                keys += KeySpec(
                    id = "strip:chip:$index:$chip",
                    type = KeyType.CHIP,
                    label = chip,
                    text = chip,
                )
            }
        }
        keys += KeySpec(
            id = "strip:cursor_left",
            type = KeyType.CURSOR_LEFT,
            icon = KeyIcon.CURSOR_LEFT,
            autofire = true,
        )
        keys += KeySpec(
            id = "strip:cursor_right",
            type = KeyType.CURSOR_RIGHT,
            icon = KeyIcon.CURSOR_RIGHT,
            autofire = true,
        )
        keys += KeySpec(
            id = "strip:dock",
            type = KeyType.DOCK,
            icon = if (dockTop) KeyIcon.DOCK_BOTTOM else KeyIcon.DOCK_TOP,
        )
        keys += KeySpec(
            id = "strip:hide",
            type = KeyType.HIDE,
            icon = KeyIcon.HIDE_KEYBOARD,
        )
        return keys
    }

    private fun alphaRows(
        de: Boolean,
        shift: ShiftState,
        shifted: Boolean,
        actionIcon: KeyIcon,
    ): List<List<KeySpec>> {
        val row1Defs = listOf(
            Row1Def("q", "1", emptyList()),
            Row1Def("w", "2", emptyList()),
            Row1Def("e", "3", listOf("\u20AC", "\u00E9", "\u00E8", "\u00EA")),
            Row1Def("r", "4", emptyList()),
            Row1Def("t", "5", emptyList()),
            Row1Def(if (de) "z" else "y", "6", emptyList()),
            Row1Def("u", "7", listOf("\u00FC", "\u00F9", "\u00FA", "\u00FB")),
            Row1Def("i", "8", listOf("\u00ED", "\u00EC", "\u00EE")),
            Row1Def("o", "9", listOf("\u00F6", "\u00F2", "\u00F3", "\u00F4")),
            Row1Def("p", "0", emptyList()),
        )
        val row1 = row1Defs.mapIndexed { col, def ->
            val label = if (shifted) def.ch.uppercase() else def.ch
            KeySpec(
                id = "a1:$col:${def.ch}",
                type = KeyType.CHAR,
                label = label,
                text = label,
                alternates = listOf(def.digit) + def.accents,
                subHint = def.digit,
            )
        }

        val row2Defs = listOf(
            "a" to listOf("\u00E4", "\u00E0", "\u00E1", "\u00E2", "@"),
            "s" to listOf("\u00DF", "$", "\u00A7"),
            "d" to emptyList<String>(),
            "f" to emptyList<String>(),
            "g" to emptyList<String>(),
            "h" to emptyList<String>(),
            "j" to emptyList<String>(),
            "k" to emptyList<String>(),
            "l" to emptyList<String>(),
        )
        val row2 = row2Defs.mapIndexed { col, (ch, alts) ->
            val label = if (shifted) ch.uppercase() else ch
            KeySpec(
                id = "a2:$col:$ch",
                type = KeyType.CHAR,
                label = label,
                text = label,
                alternates = alts,
            )
        }

        val row3Chars = (if (de) "yxcvbnm" else "zxcvbnm").map { it.toString() }
        val row3 = ArrayList<KeySpec>()
        row3 += KeySpec(
            id = "a3:shift",
            type = KeyType.SHIFT,
            weight = 1.5f,
            icon = when (shift) {
                ShiftState.OFF -> KeyIcon.SHIFT_OFF
                ShiftState.ONCE -> KeyIcon.SHIFT_ON
                ShiftState.CAPS_LOCK -> KeyIcon.CAPS_LOCK
            },
        )
        row3Chars.forEachIndexed { col, ch ->
            val label = if (shifted) ch.uppercase() else ch
            val alts = when (ch) {
                "c" -> listOf("\u00E7", "\u00A9")
                "n" -> listOf("\u00F1")
                else -> emptyList()
            }
            row3 += KeySpec(
                id = "a3:$col:$ch",
                type = KeyType.CHAR,
                label = label,
                text = label,
                alternates = alts,
            )
        }
        row3 += KeySpec(
            id = "a3:backspace",
            type = KeyType.BACKSPACE,
            weight = 1.5f,
            icon = KeyIcon.BACKSPACE,
            autofire = true,
        )

        val dotAlts = if (de) {
            listOf(".de", ".com", ".net", ".org", "/", ":")
        } else {
            listOf(".com", ".net", ".org", ".de", "/", ":")
        }
        val row4 = listOf(
            KeySpec(id = "a4:sym", type = KeyType.SYMBOLS, label = "?123", weight = 1.4f),
            KeySpec(id = "a4:comma", type = KeyType.CHAR, label = ",", text = ",", weight = 1.0f),
            KeySpec(id = "a4:space", type = KeyType.SPACE, weight = 4.4f),
            KeySpec(
                id = "a4:dot",
                type = KeyType.CHAR,
                label = ".",
                text = ".",
                weight = 1.0f,
                alternates = dotAlts,
            ),
            KeySpec(id = "a4:action", type = KeyType.ACTION, weight = 1.6f, icon = actionIcon),
        )
        return listOf(row1, row2, row3, row4)
    }

    private fun symbolsOneRows(actionIcon: KeyIcon): List<List<KeySpec>> {
        val row1 = "1234567890".mapIndexed { col, ch ->
            val s = ch.toString()
            KeySpec(id = "s1:1:$col:$s", type = KeyType.CHAR, label = s, text = s)
        }
        val row2Chars = listOf("@", "#", "\u20AC", "_", "&", "-", "+", "(", ")", "/")
        val row2 = row2Chars.mapIndexed { col, ch ->
            KeySpec(id = "s1:2:$col:$ch", type = KeyType.CHAR, label = ch, text = ch)
        }
        val row3Chars = listOf("*", "\"", "'", ":", ";", "!", "?")
        val row3 = ArrayList<KeySpec>()
        row3 += KeySpec(id = "s1:sym2", type = KeyType.SYMBOLS_2, label = "=\\<", weight = 1.5f)
        row3Chars.forEachIndexed { col, ch ->
            row3 += KeySpec(id = "s1:3:$col:$ch", type = KeyType.CHAR, label = ch, text = ch)
        }
        row3 += KeySpec(
            id = "s1:backspace",
            type = KeyType.BACKSPACE,
            weight = 1.5f,
            icon = KeyIcon.BACKSPACE,
            autofire = true,
        )
        val row4 = listOf(
            KeySpec(id = "s1:abc", type = KeyType.ABC, label = "ABC", weight = 1.4f),
            KeySpec(id = "s1:comma", type = KeyType.CHAR, label = ",", text = ",", weight = 1.0f),
            KeySpec(id = "s1:space", type = KeyType.SPACE, weight = 4.4f),
            KeySpec(id = "s1:dot", type = KeyType.CHAR, label = ".", text = ".", weight = 1.0f),
            KeySpec(id = "s1:action", type = KeyType.ACTION, weight = 1.6f, icon = actionIcon),
        )
        return listOf(row1, row2, row3, row4)
    }

    private fun symbolsTwoRows(actionIcon: KeyIcon): List<List<KeySpec>> {
        val row1Chars = listOf("~", "`", "|", "\u2022", "\u221A", "\u03C0", "\u00F7", "\u00D7", "\u00A7", "\u0394")
        val row1 = row1Chars.mapIndexed { col, ch ->
            KeySpec(id = "s2:1:$col:$ch", type = KeyType.CHAR, label = ch, text = ch)
        }
        val row2Chars = listOf("\u00A3", "\u00A2", "$", "\u00A5", "^", "\u00B0", "=", "{", "}", "\\")
        val row2 = row2Chars.mapIndexed { col, ch ->
            KeySpec(id = "s2:2:$col:$ch", type = KeyType.CHAR, label = ch, text = ch)
        }
        val row3Chars = listOf("%", "\u00A9", "\u00AE", "\u2122", "\u2713", "[", "]")
        val row3 = ArrayList<KeySpec>()
        row3 += KeySpec(id = "s2:sym1", type = KeyType.SYMBOLS, label = "?123", weight = 1.5f)
        row3Chars.forEachIndexed { col, ch ->
            row3 += KeySpec(id = "s2:3:$col:$ch", type = KeyType.CHAR, label = ch, text = ch)
        }
        row3 += KeySpec(
            id = "s2:backspace",
            type = KeyType.BACKSPACE,
            weight = 1.5f,
            icon = KeyIcon.BACKSPACE,
            autofire = true,
        )
        val row4 = listOf(
            KeySpec(id = "s2:abc", type = KeyType.ABC, label = "ABC", weight = 1.4f),
            KeySpec(id = "s2:lt", type = KeyType.CHAR, label = "<", text = "<", weight = 1.0f),
            KeySpec(id = "s2:space", type = KeyType.SPACE, weight = 4.4f),
            KeySpec(id = "s2:gt", type = KeyType.CHAR, label = ">", text = ">", weight = 1.0f),
            KeySpec(id = "s2:action", type = KeyType.ACTION, weight = 1.6f, icon = actionIcon),
        )
        return listOf(row1, row2, row3, row4)
    }

    fun leftPodRows(de: Boolean): List<List<KeySpec>> {
        fun key(id: String, label: String, alternates: List<String> = emptyList(), weight: Float = 1f) =
            KeySpec(
                id = "lp:$id",
                type = KeyType.CHAR,
                label = label,
                text = label,
                alternates = alternates,
                weight = weight,
            )

        val row1 = listOf(
            key("1:!", "!"),
            key("1:?", "?"),
            key("1:@", "@"),
        )
        val row2 = listOf(
            key("2:-", "-", listOf("+", "=", "\u2013", "\u2014")),
            key("2:_", "_"),
            key("2:/", "/", listOf("\\", "|", "~")),
        )
        val row3 = listOf(
            key("3::", ":", listOf(";", "(", ")", "[", "]")),
            key("3:'", "'", listOf("\"", "`", "\u201E", "\u201C")),
            key("3:#", "#", listOf("&", "\u20AC", "$", "%")),
        )
        val firstDomain = if (de) ".de" else ".org"
        val firstDomainAlts = if (de) {
            listOf(".at", ".ch", ".eu", ".net")
        } else {
            listOf(".de", ".net", ".io", ".tv")
        }
        val row4 = listOf(
            key("4:first", firstDomain, firstDomainAlts, weight = 1f),
            key("4:com", ".com", listOf(".de", ".net", ".org", ".tv", ".io"), weight = 2f),
        )
        return listOf(row1, row2, row3, row4)
    }

    fun rightPodRows(): List<List<KeySpec>> {
        fun digit(id: String, value: String, alternates: List<String> = emptyList(), weight: Float = 1f) =
            KeySpec(
                id = "rp:$id",
                type = KeyType.CHAR,
                label = value,
                text = value,
                alternates = alternates,
                weight = weight,
            )

        val row1 = listOf(digit("1:7", "7"), digit("1:8", "8"), digit("1:9", "9"))
        val row2 = listOf(digit("2:4", "4"), digit("2:5", "5"), digit("2:6", "6"))
        val row3 = listOf(digit("3:1", "1"), digit("3:2", "2"), digit("3:3", "3"))
        val row4 = listOf(
            digit("4:0", "0", weight = 2f),
            digit("4:dot", ".", listOf(",", ":", "-"), weight = 1f),
        )
        return listOf(row1, row2, row3, row4)
    }

    private fun numpadRows(phone: Boolean, actionIcon: KeyIcon): List<List<KeySpec>> {
        val row1 = listOf(
            KeySpec(id = "np:1", type = KeyType.CHAR, label = "1", text = "1"),
            KeySpec(id = "np:2", type = KeyType.CHAR, label = "2", text = "2"),
            KeySpec(id = "np:3", type = KeyType.CHAR, label = "3", text = "3"),
            KeySpec(id = "np:backspace", type = KeyType.BACKSPACE, icon = KeyIcon.BACKSPACE, autofire = true),
        )
        val row2 = listOf(
            KeySpec(id = "np:4", type = KeyType.CHAR, label = "4", text = "4"),
            KeySpec(id = "np:5", type = KeyType.CHAR, label = "5", text = "5"),
            KeySpec(id = "np:6", type = KeyType.CHAR, label = "6", text = "6"),
            KeySpec(id = "np:minus", type = KeyType.CHAR, label = "-", text = "-"),
        )
        val fourth = if (phone) "+" else "."
        val row3 = listOf(
            KeySpec(id = "np:7", type = KeyType.CHAR, label = "7", text = "7"),
            KeySpec(id = "np:8", type = KeyType.CHAR, label = "8", text = "8"),
            KeySpec(id = "np:9", type = KeyType.CHAR, label = "9", text = "9"),
            KeySpec(id = "np:fourth", type = KeyType.CHAR, label = fourth, text = fourth),
        )
        val row4 = listOf(
            KeySpec(id = "np:abc", type = KeyType.ABC, label = "ABC"),
            KeySpec(id = "np:0", type = KeyType.CHAR, label = "0", text = "0"),
            KeySpec(id = "np:space", type = KeyType.SPACE),
            KeySpec(id = "np:action", type = KeyType.ACTION, icon = actionIcon),
        )
        return listOf(row1, row2, row3, row4)
    }
}
