package dev.lunar.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Region
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

class LunarKeyboardView(context: Context) : View(context) {

    interface Listener {
        fun onCommitText(text: CharSequence)
        fun onBackspace()
        fun onBackspaceWord()
        fun onCursorMove(direction: Int)
        fun onEditorAction()
        fun onHideKeyboard()
        fun onLanguageChanged(alphaDe: Boolean)
        fun onDockChanged(dockTop: Boolean)
        fun shouldAutoCaps(): Boolean
        fun onSuggestionSelected(item: SuggestionItem)
        fun onVoiceToggle()
    }

    var listener: Listener? = null

    private val density = resources.displayMetrics.density
    private val scaledDensity = density * resources.configuration.fontScale
    private val typefaceMedium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val typefaceNormal = Typeface.create("sans-serif", Typeface.NORMAL)

    private fun dp(value: Float) = value * density
    private fun sp(value: Float) = value * scaledDensity

    // Pre-allocated paints (never allocated in onDraw).
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val keyRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
    }
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val cardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = max(1f, dp(1f))
        color = KeyboardColors.CARD_BORDER
    }
    private val popupBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = max(1f, dp(1f))
        color = KeyboardColors.POPUP_BORDER
    }
    private val focusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        color = KeyboardColors.ACCENT
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = typefaceMedium
        textSize = sp(17f)
        textAlign = Paint.Align.CENTER
    }
    private val funcLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = typefaceMedium
        textSize = sp(14f)
        textAlign = Paint.Align.CENTER
    }
    private val subHintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = typefaceNormal
        textSize = sp(9.5f)
        textAlign = Paint.Align.RIGHT
        color = KeyboardColors.SUBHINT
    }
    private val stripTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = typefaceMedium
        textSize = sp(12f)
        textAlign = Paint.Align.CENTER
    }
    private val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = typefaceMedium
        textSize = sp(12f)
        textAlign = Paint.Align.CENTER
        color = KeyboardColors.STRIP_TEXT
    }
    private val langPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = typefaceMedium
        textSize = sp(12f)
        textAlign = Paint.Align.CENTER
        color = KeyboardColors.LABEL
    }
    private val pasteTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = typefaceMedium
        textSize = sp(12f)
        textAlign = Paint.Align.CENTER
        color = KeyboardColors.ACCENT
    }
    private val spaceLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = typefaceNormal
        textSize = sp(11.5f)
        textAlign = Paint.Align.CENTER
        color = KeyboardColors.SPACE_LABEL
    }
    private val popupTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = typefaceMedium
        textSize = sp(19f)
        textAlign = Paint.Align.CENTER
    }
    private val suggestionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = typefaceMedium
        textSize = sp(13.5f)
        textAlign = Paint.Align.CENTER
    }
    private val voiceStatusPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = typefaceMedium
        textSize = sp(12.5f)
        textAlign = Paint.Align.CENTER
    }
    private val sideLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = typefaceMedium
        textSize = sp(13.5f)
        textAlign = Paint.Align.CENTER
    }
    private val iconRenderer = IconRenderer()

    private val labelBaselineOffset: Float
    private val funcBaselineOffset: Float
    private val smallBaselineOffset: Float
    private val spaceBaselineOffset: Float
    private val popupBaselineOffset: Float
    private val suggestionBaselineOffset: Float
    private val voiceBaselineOffset: Float
    private val sideBaselineOffset: Float
    private val subHintBaselineFromTop: Float

    init {
        setWillNotDraw(false)
        isFocusable = true
        isClickable = true
        labelBaselineOffset = -(labelPaint.fontMetrics.ascent + labelPaint.fontMetrics.descent) / 2f
        funcBaselineOffset = -(funcLabelPaint.fontMetrics.ascent + funcLabelPaint.fontMetrics.descent) / 2f
        smallBaselineOffset = -(chipPaint.fontMetrics.ascent + chipPaint.fontMetrics.descent) / 2f
        spaceBaselineOffset = -(spaceLabelPaint.fontMetrics.ascent + spaceLabelPaint.fontMetrics.descent) / 2f
        popupBaselineOffset = -(popupTextPaint.fontMetrics.ascent + popupTextPaint.fontMetrics.descent) / 2f
        suggestionBaselineOffset = -(suggestionPaint.fontMetrics.ascent + suggestionPaint.fontMetrics.descent) / 2f
        voiceBaselineOffset = -(voiceStatusPaint.fontMetrics.ascent + voiceStatusPaint.fontMetrics.descent) / 2f
        sideBaselineOffset = -(sideLabelPaint.fontMetrics.ascent + sideLabelPaint.fontMetrics.descent) / 2f
        subHintBaselineFromTop = dp(3f) - subHintPaint.fontMetrics.ascent
    }

    // Geometry (root view is full-width; pods float inside it with transparent headroom).
    val cardRect = RectF()
    private val leftPodRect = RectF()
    private val rightPodRect = RectF()
    private val popupRect = RectF()
    private val cardHeightPx = dp(226f)
    private val sidePodHeightPx = dp(188f)
    private val headroomPx = dp(56f)
    private val edgeMarginPx = dp(16f)
    private val rootHeightPx = edgeMarginPx + cardHeightPx + headroomPx
    private var sidePodsVisible = false

    // State.
    private var layoutMode = LayoutMode.ALPHA_DE
    private var shiftState = ShiftState.OFF
    private var alphaDe = true
    var dockTop: Boolean = false
        private set
    private var fieldKind = FieldKind.TEXT
    private var actionIcon = KeyIcon.RETURN
    private var pasteText: String? = null
    private var suggestions: List<SuggestionItem> = emptyList()
    private var voiceAvailable = false
    private var voiceListening = false
    private var voiceStatusText: String? = null
    private var voiceZoneLeft = 0f
    private var voiceZoneRight = 0f
    private var voicePillTop = 0f
    private var voicePillBottom = 0f

    private val entries = ArrayList<KeyEntry>()

    private class KeyEntry(
        val spec: KeySpec,
        val rect: RectF,
        val hit: RectF,
        val row: Int,
    ) {
        var hoverTarget = 0f
        var hoverAnim = 0f
        var pressTarget = 0f
        var pressAnim = 0f
        var pressed = false
    }

    // Pointer interaction state.
    private var activeEntry: KeyEntry? = null
    private var activePointerX = 0f
    private var activePointerY = 0f
    private var activeFiredOnDown = false
    private var longPressConsumed = false
    private var backspaceRepeatCount = 0
    private var cursorScrubMode = false
    private var backspaceScrubMode = false
    private var scrubAccumX = 0f
    private var scrubLastX = 0f
    private var backspaceScrubAccumX = 0f
    private var hoverEntry: KeyEntry? = null
    private var lastPointerX = 0f
    private var lastPointerY = 0f
    private var pointerKnown = false
    private var shiftDoubleTapTime = 0L

    // Sticky long-press popup.
    private var popupKey: KeyEntry? = null
    private var popupItems: List<String> = emptyList()
    private val popupItemRects = ArrayList<RectF>()
    private var popupHoverIndex = -1
    private var popupPressedIndex = -1
    private var popupFromHold = false

    // D-pad navigation state.
    private var dpadActive = false
    private var dpadFocused: KeyEntry? = null

    // Cached soft shadows (bitmap blurs with setShadowLayer rendered once on software canvas).
    private class ShadowPlate(val bitmap: Bitmap, val pad: Float)

    private var cardShadow: ShadowPlate? = null
    private var cardShadowWidth = 0f
    private var sideShadow: ShadowPlate? = null
    private var sideShadowWidth = 0f
    private var popupShadow: ShadowPlate? = null

    private val handler = Handler(Looper.getMainLooper())

    // Shared scratch rects for drawing (no per-frame allocations).
    private val tmpRect = RectF()
    private val focusRect = RectF()

    private val slopSq = dp(22f) * dp(22f)

    // ---------------------------------------------------------------------------------------------
    // Public API used by LunarImeService
    // ---------------------------------------------------------------------------------------------

    fun initState(alphaDe: Boolean, dockTop: Boolean) {
        this.alphaDe = alphaDe
        this.dockTop = dockTop
        layoutMode = if (alphaDe) LayoutMode.ALPHA_DE else LayoutMode.ALPHA_EN
        if (width > 0) {
            updateGeometry()
            rebuildLayout()
        }
        postInvalidateOnAnimation()
    }

    fun startInput(
        kind: FieldKind,
        action: KeyIcon,
        autoCaps: Boolean,
        paste: String?,
    ) {
        cancelInteractions()
        fieldKind = kind
        actionIcon = action
        pasteText = paste
        suggestions = emptyList()
        shiftDoubleTapTime = 0L
        val numpad = kind == FieldKind.NUMBER || kind == FieldKind.PHONE
        layoutMode = when {
            numpad -> LayoutMode.NUMPAD
            alphaDe -> LayoutMode.ALPHA_DE
            else -> LayoutMode.ALPHA_EN
        }
        shiftState = if (autoCaps && !numpad) ShiftState.ONCE else ShiftState.OFF
        updateGeometry()
        rebuildLayout()
        requestLayout()
        postInvalidateOnAnimation()
    }

    fun updatePasteText(newText: String?) {
        if (pasteText == newText) return
        pasteText = newText
        rebuildLayout()
        postInvalidateOnAnimation()
    }

    fun updateSuggestions(newSuggestions: List<SuggestionItem>) {
        if (suggestions == newSuggestions) return
        suggestions = newSuggestions
        if (width > 0 && cardRect.width() > 0f) {
            rebuildLayout()
            postInvalidateOnAnimation()
        }
    }

    fun setVoiceState(available: Boolean, listening: Boolean, statusText: String? = null) {
        val wasAvailable = voiceAvailable
        val wasStatusVisible = voiceListening || !voiceStatusText.isNullOrEmpty()
        voiceAvailable = available
        voiceListening = listening
        voiceStatusText = statusText
        val nowStatusVisible = voiceListening || !voiceStatusText.isNullOrEmpty()
        if (wasAvailable != voiceAvailable || wasStatusVisible != nowStatusVisible) {
            rebuildLayout()
        }
        postInvalidateOnAnimation()
    }

    private fun isVoiceStatusVisible(): Boolean =
        voiceListening || !voiceStatusText.isNullOrEmpty()

    fun applyTouchableRegion(region: Region) {
        if (cardRect.width() <= 0f) return
        region.set(
            cardRect.left.toInt(),
            cardRect.top.toInt(),
            cardRect.right.toInt(),
            cardRect.bottom.toInt(),
        )
        if (sidePodsVisible) {
            if (leftPodRect.width() > 0f) {
                region.op(
                    leftPodRect.left.toInt(),
                    leftPodRect.top.toInt(),
                    leftPodRect.right.toInt(),
                    leftPodRect.bottom.toInt(),
                    Region.Op.UNION,
                )
            }
            if (rightPodRect.width() > 0f) {
                region.op(
                    rightPodRect.left.toInt(),
                    rightPodRect.top.toInt(),
                    rightPodRect.right.toInt(),
                    rightPodRect.bottom.toInt(),
                    Region.Op.UNION,
                )
            }
        }
        if (popupKey != null && popupRect.width() > 0f) {
            region.op(
                popupRect.left.toInt(),
                popupRect.top.toInt(),
                popupRect.right.toInt(),
                popupRect.bottom.toInt(),
                Region.Op.UNION,
            )
        }
    }

    fun closePopupIfOpen(): Boolean {
        if (popupKey == null) return false
        closePopup()
        return true
    }

    fun cancelInteractions() {
        cancelLongPressTimer()
        cancelRepeat()
        hoverEntry?.let { it.hoverTarget = 0f }
        hoverEntry = null
        activeEntry?.let {
            it.pressed = false
            it.pressTarget = 0f
        }
        activeEntry = null
        activeFiredOnDown = false
        longPressConsumed = false
        backspaceRepeatCount = 0
        cursorScrubMode = false
        backspaceScrubMode = false
        scrubAccumX = 0f
        backspaceScrubAccumX = 0f
        if (popupKey != null) closePopupInternal(updateInsets = true)
        popupPressedIndex = -1
        popupFromHold = false
        postInvalidateOnAnimation()
    }

    private fun clearHoverAndPress() {
        cancelInteractions()
        pointerKnown = false
        dpadActive = false
        dpadFocused = null
        popupHoverIndex = -1
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) clearHoverAndPress()
    }

    override fun onDetachedFromWindow() {
        clearHoverAndPress()
        handler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    fun onReturnCommitted() {
        if (shiftState == ShiftState.CAPS_LOCK) return
        val auto = listener?.shouldAutoCaps() == true
        setShiftState(if (auto) ShiftState.ONCE else ShiftState.OFF, rebuild = true)
    }

    // ---------------------------------------------------------------------------------------------
    // Layout & measurement
    // ---------------------------------------------------------------------------------------------

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val measuredWidth = MeasureSpec.getSize(widthMeasureSpec).let {
            if (it > 0) it else resources.displayMetrics.widthPixels
        }
        val desiredHeight = rootHeightPx.toInt()
        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        val hSize = MeasureSpec.getSize(heightMeasureSpec)
        val measuredHeight = if (hMode == MeasureSpec.AT_MOST) min(desiredHeight, hSize) else desiredHeight
        setMeasuredDimension(measuredWidth, measuredHeight)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateGeometry()
        rebuildLayout()
    }

    private fun updateGeometry() {
        val w = (if (width > 0) width else resources.displayMetrics.widthPixels).toFloat()
        val screenWidthDp = w / density
        val numpad = layoutMode == LayoutMode.NUMPAD
        sidePodsVisible = !numpad && screenWidthDp >= SIDE_PODS_MIN_WIDTH_DP

        val desiredCenter: Float
        val sideWidth: Float
        val gap: Float
        if (sidePodsVisible) {
            val available = (w - dp(8f)).coerceAtLeast(dp(200f))
            val fullWidth = dp(916f)
            val scale = if (fullWidth > available) available / fullWidth else 1f
            sideWidth = dp(152f) * scale
            gap = dp(10f) * scale
            desiredCenter = dp(592f) * scale
        } else {
            sideWidth = 0f
            gap = 0f
            desiredCenter = if (numpad) dp(312f) else dp(592f)
        }
        val cw = min(desiredCenter, (w - dp(24f)).coerceAtLeast(dp(160f)))
        val cardTop = if (dockTop) edgeMarginPx else headroomPx
        val left = (w - cw) / 2f
        cardRect.set(left, cardTop, left + cw, cardTop + cardHeightPx)

        if (sidePodsVisible && sideWidth > 0f) {
            val sideTop = cardRect.bottom - sidePodHeightPx
            val leftPodRight = cardRect.left - gap
            leftPodRect.set(leftPodRight - sideWidth, sideTop, leftPodRight, cardRect.bottom)
            val rightPodLeft = cardRect.right + gap
            rightPodRect.set(rightPodLeft, sideTop, rightPodLeft + sideWidth, cardRect.bottom)
        } else {
            leftPodRect.setEmpty()
            rightPodRect.setEmpty()
        }

        if (cardShadow == null || cardShadowWidth != cw) {
            cardShadow?.bitmap?.recycle()
            cardShadow = buildShadowPlate(cw, cardHeightPx, dp(22f))
            cardShadowWidth = cw
        }
        if (sidePodsVisible && sideWidth > 0f && (sideShadow == null || sideShadowWidth != sideWidth)) {
            sideShadow?.bitmap?.recycle()
            sideShadow = buildShadowPlate(sideWidth, sidePodHeightPx, dp(22f))
            sideShadowWidth = sideWidth
        }
    }

    private fun buildShadowPlate(rectW: Float, rectH: Float, radius: Float): ShadowPlate {
        val pad = dp(24f)
        val dy = dp(4f)
        val bw = ceil(rectW + pad * 2f).toInt().coerceAtLeast(1)
        val bh = ceil(rectH + pad * 2f + dy).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.BLACK
        p.setShadowLayer(dp(14f), 0f, dy, 0x70000000)
        c.drawRoundRect(pad, pad, pad + rectW, pad + rectH, radius, radius, p)
        p.clearShadowLayer()
        p.color = Color.TRANSPARENT
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        c.drawRoundRect(pad, pad, pad + rectW, pad + rectH, radius, radius, p)
        p.xfermode = null
        return ShadowPlate(bitmap, pad)
    }

    private fun rebuildLayout() {
        if (width <= 0 || cardRect.width() <= 0f) return
        if (popupKey != null) closePopupInternal(updateInsets = true)

        // Preserve an active pressed key (e.g. held Backspace) across suggestion-driven rebuilds.
        val prevActiveId = activeEntry?.spec?.id
        val prevPressed = activeEntry?.pressed == true
        val prevFired = activeFiredOnDown

        val newLayout = KeyboardLayouts.build(
            mode = layoutMode,
            shift = shiftState,
            dockTop = dockTop,
            alphaDe = alphaDe,
            pasteText = pasteText,
            fieldKind = fieldKind,
            actionIcon = actionIcon,
            voiceAvailable = voiceAvailable,
        )
        entries.clear()
        hoverEntry = null
        activeEntry = null
        activeFiredOnDown = false

        val padSide = dp(8f)
        val gap = dp(5f)
        val pillTop = cardRect.top + dp(8f) + dp(3f)
        val pillBottom = pillTop + dp(26f)

        // Split strip keys: lang / voice / chips / right-side icon buttons.
        var langKey: KeySpec? = null
        var voiceKey: KeySpec? = null
        val chipKeys = ArrayList<KeySpec>()
        val rightKeys = ArrayList<KeySpec>()
        for (i in newLayout.stripKeys.indices) {
            val spec = newLayout.stripKeys[i]
            when (spec.type) {
                KeyType.LANG -> langKey = spec
                KeyType.VOICE -> voiceKey = spec
                KeyType.CHIP, KeyType.PASTE -> chipKeys.add(spec)
                else -> rightKeys.add(spec)
            }
        }

        val rightW = dp(34f)
        val rightGroupWidth = rightKeys.size * rightW + max(0, rightKeys.size - 1) * gap
        val rightStart = cardRect.right - padSide - rightGroupWidth

        if (langKey != null) {
            addStripEntry(langKey, cardRect.left + padSide, pillTop, dp(42f), pillBottom, gap)
        }
        if (voiceKey != null) {
            addStripEntry(
                voiceKey,
                cardRect.left + padSide + dp(42f) + gap,
                pillTop,
                dp(34f),
                pillBottom,
                gap,
            )
        }

        var rx = rightStart
        for (i in rightKeys.indices) {
            addStripEntry(rightKeys[i], rx, pillTop, rightW, pillBottom, gap)
            rx += rightW + gap
        }

        val leftStripWidth = if (voiceKey != null) dp(42f) + gap + dp(34f) else dp(42f)
        val zoneStart = cardRect.left + padSide + leftStripWidth + dp(6f)
        val chipsLimit = rightStart - dp(6f)
        voiceZoneLeft = zoneStart
        voiceZoneRight = chipsLimit
        voicePillTop = pillTop
        voicePillBottom = pillBottom
        if (isVoiceStatusVisible()) {
            // The center zone renders the voice listening/status pill instead of suggestions/chips.
        } else if (layoutMode != LayoutMode.NUMPAD && suggestions.isNotEmpty()) {
            addSuggestionEntries(zoneStart, chipsLimit, pillTop, pillBottom)
        } else {
            var cx = zoneStart
            for (i in chipKeys.indices) {
                val spec = chipKeys[i]
                val isPaste = spec.type == KeyType.PASTE
                val textW = if (isPaste) pasteTextPaint.measureText(spec.label) else chipPaint.measureText(spec.label)
                val extra = if (isPaste) dp(22f) else dp(16f)
                val cw = max(dp(34f), textW + extra)
                if (cx + cw > chipsLimit + 0.5f) break
                addStripEntry(spec, cx, pillTop, cw, pillBottom, gap)
                cx += cw + gap
            }
        }

        // Center pod rows.
        addRows(
            rows = newLayout.rows,
            rowLeft = cardRect.left + padSide,
            rowRight = cardRect.right - padSide,
            startY = cardRect.top + dp(8f + 32f + 6f),
            sideInsetRow = newLayout.sideInsetRow,
        )

        // Mirror-symmetrical side pods, bottom-aligned with the center pod.
        if (sidePodsVisible) {
            addRows(
                rows = KeyboardLayouts.leftPodRows(alphaDe),
                rowLeft = leftPodRect.left + padSide,
                rowRight = leftPodRect.right - padSide,
                startY = leftPodRect.top + padSide,
                sideInsetRow = -1,
            )
            addRows(
                rows = KeyboardLayouts.rightPodRows(),
                rowLeft = rightPodRect.left + padSide,
                rowRight = rightPodRect.right - padSide,
                startY = rightPodRect.top + padSide,
                sideInsetRow = -1,
            )
        }

        // Restore active pressed key (e.g. Backspace hold / repeat) after a rebuild.
        if (prevActiveId != null && prevPressed && !cursorScrubMode && !backspaceScrubMode) {
            for (i in entries.indices) {
                val e = entries[i]
                if (e.spec.id == prevActiveId) {
                    activeEntry = e
                    e.pressed = true
                    e.pressTarget = 1f
                    e.pressAnim = 1f
                    activeFiredOnDown = prevFired
                    break
                }
            }
        }

        // Restore hover/focus after a rebuild.
        if (activeEntry != null) {
            updateHover(lastPointerX, lastPointerY)
        } else if (dpadActive) {
            dpadFocused = defaultFocusEntry()
        } else if (pointerKnown) {
            updateHover(lastPointerX, lastPointerY)
        }
        invalidate()
    }

    private fun addStripEntry(
        spec: KeySpec,
        left: Float,
        top: Float,
        width: Float,
        bottom: Float,
        gap: Float,
    ) {
        val rect = RectF(left, top, left + width, bottom)
        val hit = RectF(rect)
        val expand = gap / 2f
        hit.inset(-expand, -expand)
        entries.add(KeyEntry(spec, rect, hit, -1))
    }

    private fun addSuggestionEntries(startX: Float, endX: Float, top: Float, bottom: Float) {
        val available = endX - startX
        if (available <= dp(30f)) return
        val gap = dp(6f)
        val specs = ArrayList<KeySpec>(4)
        val widths = ArrayList<Float>(4)
        var used = 0f
        val count = min(4, suggestions.size)
        for (i in 0 until count) {
            val item = suggestions[i]
            val text = item.text
            val w = max(dp(34f), suggestionPaint.measureText(text) + dp(22f))
            val addition = if (specs.isEmpty()) w else w + gap
            if (used + addition > available + 0.5f) continue
            specs.add(
                KeySpec(
                    id = "sugg:$i:$text",
                    type = KeyType.SUGGESTION,
                    label = text,
                    text = text,
                    suggestionIndex = i,
                    suggestionItem = item,
                ),
            )
            widths.add(w)
            used += addition
        }
        if (specs.isEmpty() && suggestions.isNotEmpty()) {
            // Even the first (long title) suggestion is wider than available: ellipsize it cleanly.
            val item = suggestions[0]
            val maxLabelWidth = max(dp(4f), available - dp(22f))
            val ellipsized = TextUtils.ellipsize(
                item.text,
                suggestionPaint,
                maxLabelWidth,
                TextUtils.TruncateAt.END,
            ).toString()
            specs.add(
                KeySpec(
                    id = "sugg:0:${item.text}",
                    type = KeyType.SUGGESTION,
                    label = ellipsized,
                    text = item.text,
                    suggestionIndex = 0,
                    suggestionItem = item,
                ),
            )
            widths.add(available)
            used = available
        }
        if (specs.isEmpty()) return
        var x = startX + max(0f, (available - used) / 2f)
        for (i in specs.indices) {
            addStripEntry(specs[i], x, top, widths[i], bottom, gap)
            x += widths[i] + gap
        }
    }

    private fun addRows(
        rows: List<List<KeySpec>>,
        rowLeft: Float,
        rowRight: Float,
        startY: Float,
        sideInsetRow: Int,
    ) {
        val rowWidth = rowRight - rowLeft
        val rowHeight = dp(40f)
        val rowGap = dp(4f)
        var y = startY
        for (rowIndex in rows.indices) {
            val keys = rows[rowIndex]
            if (keys.isEmpty()) continue
            var totalWeight = 0f
            for (k in keys.indices) totalWeight += keys[k].weight
            val gapsTotal = rowGap * (keys.size - 1)
            val sideInset = if (rowIndex == sideInsetRow) {
                val standardPitch = (rowWidth - 9f * rowGap) / 10f
                0.5f * standardPitch
            } else {
                0f
            }
            val usable = rowWidth - 2f * sideInset
            val unit = (usable - gapsTotal) / totalWeight
            var x = rowLeft + sideInset
            for (col in keys.indices) {
                val spec = keys[col]
                val kw = unit * spec.weight
                val rect = RectF(x, y, x + kw, y + rowHeight)
                val hit = RectF(rect)
                hit.inset(-dp(2f), -dp(2f))
                entries.add(KeyEntry(spec, rect, hit, rowIndex))
                x += kw + rowGap
            }
            y += rowHeight + rowGap
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Hit testing
    // ---------------------------------------------------------------------------------------------

    private fun keyAt(x: Float, y: Float): KeyEntry? {
        var fallback: KeyEntry? = null
        for (i in entries.indices) {
            val e = entries[i]
            if (e.hit.contains(x, y)) {
                if (e.rect.contains(x, y)) return e
                fallback = e
            }
        }
        return fallback
    }

    private fun popupItemAt(x: Float, y: Float): Int {
        if (popupKey == null) return -1
        for (i in popupItemRects.indices) {
            if (popupItemRects[i].contains(x, y)) return i
        }
        return -1
    }

    // ---------------------------------------------------------------------------------------------
    // Hover / focus state
    // ---------------------------------------------------------------------------------------------

    private fun updateHover(x: Float, y: Float) {
        lastPointerX = x
        lastPointerY = y
        pointerKnown = true
        if (dpadActive || dpadFocused != null) {
            dpadActive = false
            dpadFocused = null
            postInvalidateOnAnimation()
        }
        if (popupKey != null) {
            val idx = popupItemAt(x, y)
            if (idx != popupHoverIndex) {
                popupHoverIndex = idx
                postInvalidateOnAnimation()
            }
            setHoverEntry(null)
            return
        }
        setHoverEntry(keyAt(x, y))
    }

    private fun setHoverEntry(entry: KeyEntry?) {
        if (hoverEntry === entry) return
        hoverEntry?.let { it.hoverTarget = 0f }
        hoverEntry = entry
        entry?.let { it.hoverTarget = 1f }
        postInvalidateOnAnimation()
    }

    private fun enterDpadMode() {
        if (!dpadActive) {
            dpadActive = true
            hoverEntry?.let { it.hoverTarget = 0f }
            hoverEntry = null
            popupHoverIndex = -1
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Animation timing / long press / auto-repeat
    // ---------------------------------------------------------------------------------------------

    private val longPressRunnable = Runnable {
        val entry = activeEntry ?: return@Runnable
        if (!entry.pressed) return@Runnable
        when {
            entry.spec.type == KeyType.SHIFT -> {
                longPressConsumed = true
                cancelRepeat()
                activeEntry = null
                entry.pressed = false
                entry.pressTarget = 0f
                shiftDoubleTapTime = 0L
                setShiftState(ShiftState.CAPS_LOCK, rebuild = true)
            }

            entry.spec.alternates.isNotEmpty() -> {
                longPressConsumed = true
                cancelRepeat()
                openPopup(entry)
            }
        }
    }

    private val repeatRunnable = object : Runnable {
        override fun run() {
            val entry = activeEntry ?: return
            if (!entry.pressed) return
            when (entry.spec.type) {
                KeyType.BACKSPACE -> {
                    if (backspaceScrubMode) return
                    backspaceRepeatCount++
                    val delay: Long
                    when {
                        backspaceRepeatCount <= 7 -> {
                            listener?.onBackspace()
                            delay = BACKSPACE_FAST_PERIOD_MS
                        }

                        backspaceRepeatCount <= 14 -> {
                            listener?.onBackspace()
                            delay = BACKSPACE_MEDIUM_PERIOD_MS
                        }

                        else -> {
                            listener?.onBackspaceWord()
                            delay = BACKSPACE_WORD_PERIOD_MS
                        }
                    }
                    handler.postDelayed(this, delay)
                }

                KeyType.CURSOR_LEFT, KeyType.CURSOR_RIGHT -> {
                    performKey(entry.spec)
                    handler.postDelayed(this, CURSOR_REPEAT_PERIOD_MS)
                }

                else -> Unit
            }
        }
    }

    private fun scheduleLongPress() {
        handler.removeCallbacks(longPressRunnable)
        handler.postDelayed(longPressRunnable, LONG_PRESS_MS)
    }

    private fun cancelLongPressTimer() {
        handler.removeCallbacks(longPressRunnable)
    }

    private fun startRepeat() {
        handler.removeCallbacks(repeatRunnable)
        handler.postDelayed(repeatRunnable, REPEAT_DELAY_MS)
    }

    private fun cancelRepeat() {
        handler.removeCallbacks(repeatRunnable)
    }

    // ---------------------------------------------------------------------------------------------
    // Popup
    // ---------------------------------------------------------------------------------------------

    private fun openPopup(entry: KeyEntry) {
        val alts = entry.spec.alternates
        if (alts.isEmpty()) return
        cancelRepeat()
        popupKey = entry
        popupItems = alts
        popupHoverIndex = -1
        popupPressedIndex = -1
        popupFromHold = true
        entry.pressed = false
        entry.pressTarget = 0f
        popupShadow?.bitmap?.recycle()
        popupShadow = null
        computePopupGeometry()
        requestLayout()
        postInvalidateOnAnimation()
    }

    private fun computePopupGeometry() {
        val entry = popupKey ?: return
        val items = popupItems
        if (items.isEmpty()) return
        val popupHeight = dp(42f)
        val horizontalPad = dp(6f)
        val itemPad = dp(18f)
        val minItemWidth = dp(40f)

        val widths = FloatArray(items.size)
        var total = horizontalPad * 2f
        for (i in items.indices) {
            val w = max(minItemWidth, popupTextPaint.measureText(items[i]) + itemPad)
            widths[i] = w
            total += w
        }
        val boundsLeft = if (sidePodsVisible) min(leftPodRect.left, cardRect.left) else cardRect.left
        val boundsRight = if (sidePodsVisible) max(rightPodRect.right, cardRect.right) else cardRect.right
        val maxWidth = max(dp(80f), (boundsRight - boundsLeft) - dp(8f))
        val scale = if (total > maxWidth) maxWidth / total else 1f
        val scaledPad = horizontalPad * scale
        val popupWidth = total * scale
        val cx = entry.rect.centerX()
        val minLeft = boundsLeft + dp(4f)
        val maxLeft = max(minLeft, boundsRight - popupWidth - dp(4f))
        val left = (cx - popupWidth / 2f).coerceIn(minLeft, maxLeft)
        val preferAbove = !(dockTop && entry.row == 0)
        val rawTop = if (preferAbove) {
            entry.rect.top - dp(10f) - popupHeight
        } else {
            entry.rect.bottom + dp(8f)
        }
        val clampedTop = rawTop.coerceIn(dp(2f), max(dp(2f), height - popupHeight - dp(2f)))
        popupRect.set(left, clampedTop, left + popupWidth, clampedTop + popupHeight)

        popupItemRects.clear()
        var x = left + scaledPad
        for (i in items.indices) {
            val w = widths[i] * scale
            popupItemRects.add(
                RectF(x, clampedTop + dp(3f), x + w, clampedTop + popupHeight - dp(3f)),
            )
            x += w
        }

        popupShadow?.bitmap?.recycle()
        popupShadow = buildShadowPlate(popupWidth, popupHeight, dp(21f))
    }

    private fun closePopupInternal(updateInsets: Boolean) {
        if (popupKey == null) return
        popupKey = null
        popupItems = emptyList()
        popupItemRects.clear()
        popupHoverIndex = -1
        popupPressedIndex = -1
        popupFromHold = false
        popupRect.setEmpty()
        popupShadow?.bitmap?.recycle()
        popupShadow = null
        if (updateInsets) requestLayout()
    }

    private fun closePopup() {
        closePopupInternal(updateInsets = true)
        postInvalidateOnAnimation()
    }

    private fun selectPopupItem(index: Int) {
        if (index !in popupItems.indices) return
        val text = popupItems[index]
        closePopupInternal(updateInsets = true)
        commitFromKey(text)
        postInvalidateOnAnimation()
    }

    // ---------------------------------------------------------------------------------------------
    // Key actions
    // ---------------------------------------------------------------------------------------------

    private fun performKey(spec: KeySpec) {
        when (spec.type) {
            KeyType.CHAR -> commitFromKey(spec.text ?: spec.label)
            KeyType.CHIP -> listener?.onCommitText(spec.text ?: spec.label)
            KeyType.PASTE -> listener?.onCommitText(spec.text ?: spec.label)
            KeyType.SUGGESTION -> {
                val item = spec.suggestionItem
                    ?: SuggestionItem(spec.text ?: spec.label, (spec.text ?: spec.label).length, isTitle = false)
                listener?.onSuggestionSelected(item)
            }
            KeyType.SPACE -> commitFromKey(" ")
            KeyType.SHIFT -> handleShiftTap()
            KeyType.BACKSPACE -> listener?.onBackspace()
            KeyType.CURSOR_LEFT -> listener?.onCursorMove(-1)
            KeyType.CURSOR_RIGHT -> listener?.onCursorMove(1)
            KeyType.SYMBOLS -> switchLayout(LayoutMode.SYMBOLS_1)
            KeyType.SYMBOLS_2 -> switchLayout(LayoutMode.SYMBOLS_2)
            KeyType.ABC -> switchLayout(if (alphaDe) LayoutMode.ALPHA_DE else LayoutMode.ALPHA_EN)
            KeyType.ACTION -> listener?.onEditorAction()
            KeyType.HIDE -> listener?.onHideKeyboard()
            KeyType.DOCK -> toggleDock()
            KeyType.LANG -> toggleLanguage()
            KeyType.VOICE -> listener?.onVoiceToggle()
        }
    }

    private fun commitFromKey(text: String) {
        listener?.onCommitText(text)
        handleShiftAfterCommit(text)
    }

    private fun handleShiftAfterCommit(text: String) {
        if (!layoutMode.isAlpha) return
        var next = shiftState
        if (next == ShiftState.ONCE) next = ShiftState.OFF
        if (next != ShiftState.CAPS_LOCK && isSentenceBoundary(text)) {
            if (listener?.shouldAutoCaps() == true) next = ShiftState.ONCE
        }
        if (next != shiftState) setShiftState(next, rebuild = true)
    }

    private fun isSentenceBoundary(text: String): Boolean {
        val last = text.lastOrNull() ?: return false
        return last == ' ' || last == '.' || last == '!' || last == '?' || last == '\n'
    }

    private fun handleShiftTap() {
        val now = SystemClock.uptimeMillis()
        when {
            shiftState == ShiftState.CAPS_LOCK -> {
                shiftDoubleTapTime = 0L
                setShiftState(ShiftState.OFF, rebuild = true)
            }

            shiftDoubleTapTime != 0L && now - shiftDoubleTapTime <= DOUBLE_TAP_MS -> {
                shiftDoubleTapTime = 0L
                setShiftState(ShiftState.CAPS_LOCK, rebuild = true)
            }

            else -> {
                shiftDoubleTapTime = now
                val next = if (shiftState == ShiftState.ONCE) ShiftState.OFF else ShiftState.ONCE
                setShiftState(next, rebuild = true)
            }
        }
    }

    private fun setShiftState(newState: ShiftState, rebuild: Boolean) {
        if (shiftState == newState) return
        shiftState = newState
        if (rebuild) rebuildLayout()
        postInvalidateOnAnimation()
    }

    private fun switchLayout(newMode: LayoutMode) {
        if (layoutMode == newMode) return
        if (!newMode.isAlpha && shiftState == ShiftState.ONCE) {
            shiftState = ShiftState.OFF
        }
        layoutMode = newMode
        if (newMode == LayoutMode.NUMPAD) suggestions = emptyList()
        if (popupKey != null) closePopupInternal(updateInsets = false)
        shiftDoubleTapTime = 0L
        updateGeometry()
        rebuildLayout()
        requestLayout()
        postInvalidateOnAnimation()
    }

    private fun toggleLanguage() {
        alphaDe = !alphaDe
        if (layoutMode.isAlpha) {
            layoutMode = if (alphaDe) LayoutMode.ALPHA_DE else LayoutMode.ALPHA_EN
        }
        if (popupKey != null) closePopupInternal(updateInsets = false)
        listener?.onLanguageChanged(alphaDe)
        rebuildLayout()
        postInvalidateOnAnimation()
    }

    private fun toggleDock() {
        dockTop = !dockTop
        listener?.onDockChanged(dockTop)
        if (popupKey != null) closePopupInternal(updateInsets = false)
        clearHoverAndPress()
        updateGeometry()
        rebuildLayout()
        requestLayout()
        postInvalidateOnAnimation()
    }

    // ---------------------------------------------------------------------------------------------
    // Touch / hover / generic motion
    // ---------------------------------------------------------------------------------------------

    private fun hitContainsExpanded(hit: RectF, x: Float, y: Float, margin: Float): Boolean {
        return x >= hit.left - margin && x <= hit.right + margin &&
            y >= hit.top - margin && y <= hit.bottom + margin
    }

    private fun cancelActivePress() {
        cancelLongPressTimer()
        cancelRepeat()
        activeEntry?.let {
            it.pressed = false
            it.pressTarget = 0f
        }
        activeEntry = null
        activeFiredOnDown = false
        longPressConsumed = false
        postInvalidateOnAnimation()
    }

    private fun beginCursorScrub(x: Float, initialDx: Float) {
        cancelLongPressTimer()
        cancelRepeat()
        activeEntry?.let {
            it.pressed = false
            it.pressTarget = 0f
        }
        activeEntry = null
        activeFiredOnDown = false
        longPressConsumed = false
        cursorScrubMode = true
        backspaceScrubMode = false
        scrubLastX = x
        scrubAccumX = initialDx
        applyCursorScrubSteps()
        postInvalidateOnAnimation()
    }

    private fun applyCursorScrubSteps() {
        val step = dp(11f)
        var guard = 0
        while (scrubAccumX >= step && guard < 16) {
            listener?.onCursorMove(1)
            scrubAccumX -= step
            guard++
        }
        while (scrubAccumX <= -step && guard < 32) {
            listener?.onCursorMove(-1)
            scrubAccumX += step
            guard++
        }
        if (guard > 0) postInvalidateOnAnimation()
    }

    private fun beginBackspaceScrub(x: Float) {
        cancelLongPressTimer()
        cancelRepeat()
        activeEntry?.let {
            it.pressed = false
            it.pressTarget = 0f
        }
        activeEntry = null
        activeFiredOnDown = false
        longPressConsumed = false
        backspaceScrubMode = true
        cursorScrubMode = false
        scrubLastX = x
        backspaceScrubAccumX = 0f
        postInvalidateOnAnimation()
    }

    private fun resetScrubState() {
        cursorScrubMode = false
        backspaceScrubMode = false
        scrubAccumX = 0f
        backspaceScrubAccumX = 0f
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_SCROLL -> return true

            MotionEvent.ACTION_DOWN -> {
                val x = event.x
                val y = event.y
                updateHover(x, y)
                cancelLongPressTimer()
                cancelRepeat()
                longPressConsumed = false
                activeFiredOnDown = false
                backspaceRepeatCount = 0
                resetScrubState()
                scrubLastX = x

                if (popupKey != null) {
                    val idx = popupItemAt(x, y)
                    popupFromHold = false
                    if (idx >= 0) {
                        popupPressedIndex = idx
                        popupHoverIndex = idx
                        postInvalidateOnAnimation()
                    } else if (!popupRect.contains(x, y)) {
                        closePopup()
                    }
                    return true
                }

                val entry = keyAt(x, y)
                if (entry != null) {
                    activeEntry = entry
                    activePointerX = x
                    activePointerY = y
                    entry.pressed = true
                    entry.pressTarget = 1f
                    if (entry.spec.autofire) {
                        performKey(entry.spec)
                        activeFiredOnDown = true
                        startRepeat()
                    }
                    if (entry.spec.type == KeyType.SHIFT || entry.spec.alternates.isNotEmpty()) {
                        scheduleLongPress()
                    }
                    postInvalidateOnAnimation()
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val x = event.x
                val y = event.y
                if (popupKey != null) {
                    val idx = popupItemAt(x, y)
                    if (idx != popupHoverIndex) {
                        popupHoverIndex = idx
                        postInvalidateOnAnimation()
                    }
                    return true
                }
                if (cursorScrubMode) {
                    val prevX = scrubLastX
                    scrubLastX = x
                    scrubAccumX += x - prevX
                    applyCursorScrubSteps()
                    return true
                }
                if (backspaceScrubMode) {
                    val prevX = scrubLastX
                    scrubLastX = x
                    val deltaX = x - prevX
                    if (deltaX < 0f) {
                        backspaceScrubAccumX += -deltaX
                        val step = dp(36f)
                        while (backspaceScrubAccumX >= step) {
                            listener?.onBackspaceWord()
                            backspaceScrubAccumX -= step
                        }
                    }
                    postInvalidateOnAnimation()
                    return true
                }
                val entry = activeEntry
                if (entry != null) {
                    val dx = x - activePointerX
                    val dy = y - activePointerY
                    when (entry.spec.type) {
                        KeyType.BACKSPACE -> {
                            if (dx < -dp(26f) && abs(dx) > abs(dy) * 1.2f) {
                                beginBackspaceScrub(x)
                            } else if (!hitContainsExpanded(entry.hit, x, y, dp(36f))) {
                                cancelActivePress()
                            }
                            return true
                        }

                        KeyType.CURSOR_LEFT, KeyType.CURSOR_RIGHT -> {
                            if (!hitContainsExpanded(entry.hit, x, y, dp(32f))) {
                                cancelActivePress()
                            }
                            return true
                        }

                        else -> {
                            if (entry.spec.type == KeyType.SPACE && abs(dx) > dp(12f)) {
                                beginCursorScrub(x, dx)
                                return true
                            }
                            if (entry.spec.type == KeyType.CHAR && entry.row >= 0) {
                                if (abs(dx) > dp(28f) && abs(dx) > abs(dy) * 1.35f) {
                                    beginCursorScrub(x, dx)
                                    return true
                                }
                                if (abs(dx) >= abs(dy)) {
                                    if (abs(dx) > dp(28f)) cancelActivePress()
                                } else if (dx * dx + dy * dy > slopSq) {
                                    cancelActivePress()
                                }
                                return true
                            }
                            if (dx * dx + dy * dy > slopSq) {
                                cancelActivePress()
                            }
                        }
                    }
                }
                updateHover(x, y)
                return true
            }

            MotionEvent.ACTION_UP -> {
                val x = event.x
                val y = event.y
                if (popupKey != null) {
                    val idx = popupItemAt(x, y)
                    if (idx >= 0 && (popupPressedIndex == idx || popupFromHold)) {
                        selectPopupItem(idx)
                    }
                    popupPressedIndex = -1
                    popupFromHold = false
                    cancelLongPressTimer()
                    cancelRepeat()
                    activeEntry?.let {
                        it.pressed = false
                        it.pressTarget = 0f
                    }
                    activeEntry = null
                    activeFiredOnDown = false
                    longPressConsumed = false
                    resetScrubState()
                    updateHover(x, y)
                    postInvalidateOnAnimation()
                    return true
                }

                cancelLongPressTimer()
                cancelRepeat()
                val wasScrubbing = cursorScrubMode || backspaceScrubMode
                resetScrubState()
                val entry = activeEntry
                activeEntry = null
                val firedOnDown = activeFiredOnDown
                activeFiredOnDown = false
                if (entry != null) {
                    entry.pressed = false
                    entry.pressTarget = 0f
                    if (!wasScrubbing && !longPressConsumed && !firedOnDown) {
                        performClick()
                        performKey(entry.spec)
                    }
                }
                longPressConsumed = false
                updateHover(x, y)
                postInvalidateOnAnimation()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                cancelLongPressTimer()
                cancelRepeat()
                activeEntry?.let {
                    it.pressed = false
                    it.pressTarget = 0f
                }
                activeEntry = null
                activeFiredOnDown = false
                longPressConsumed = false
                backspaceRepeatCount = 0
                resetScrubState()
                popupPressedIndex = -1
                popupFromHold = false
                if (popupKey != null) closePopup()
                postInvalidateOnAnimation()
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> updateHover(event.x, event.y)
            MotionEvent.ACTION_HOVER_EXIT -> {
                pointerKnown = false
                setHoverEntry(null)
            }
        }
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_SCROLL) return true
        if (event.isFromSource(InputDevice.SOURCE_CLASS_POINTER) &&
            (action == MotionEvent.ACTION_HOVER_MOVE || action == MotionEvent.ACTION_HOVER_ENTER)
        ) {
            updateHover(event.x, event.y)
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    // ---------------------------------------------------------------------------------------------
    // D-pad navigation
    // ---------------------------------------------------------------------------------------------

    fun handleDpadKey(keyCode: Int): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (popupKey != null) {
                movePopupSelection(if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1)
                enterDpadMode()
                return true
            }

            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> if (popupKey != null) {
                return true
            }

            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (popupKey != null) {
                val idx = if (popupHoverIndex >= 0) popupHoverIndex else 0
                selectPopupItem(idx)
                return true
            }

            else -> return false
        }

        enterDpadMode()
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> moveDpadFocus(-1, 0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> moveDpadFocus(1, 0)
            KeyEvent.KEYCODE_DPAD_UP -> moveDpadFocus(0, -1)
            KeyEvent.KEYCODE_DPAD_DOWN -> moveDpadFocus(0, 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                val target = dpadFocused ?: defaultFocusEntry()
                if (target != null) {
                    dpadFocused = target
                    performClick()
                    performKey(target.spec)
                }
            }
        }
        postInvalidateOnAnimation()
        return true
    }

    private fun movePopupSelection(delta: Int) {
        if (popupItems.isEmpty()) return
        val current = if (popupHoverIndex < 0) 0 else popupHoverIndex
        popupHoverIndex = (current + delta).coerceIn(0, popupItems.size - 1)
        postInvalidateOnAnimation()
    }

    private fun defaultFocusEntry(): KeyEntry? {
        for (i in entries.indices) {
            val e = entries[i]
            if (e.row >= 0 && e.spec.type == KeyType.CHAR) return e
        }
        for (i in entries.indices) {
            if (entries[i].row >= 0) return entries[i]
        }
        return entries.firstOrNull()
    }

    private fun moveDpadFocus(dx: Int, dy: Int) {
        val current = dpadFocused ?: defaultFocusEntry()?.also {
            dpadFocused = it
            return
        } ?: return
        if (dy != 0) {
            val curRow = current.row
            val targetRow = curRow + dy
            if (targetRow < -1 || targetRow > 3) return
            var best: KeyEntry? = null
            var bestDist = Float.MAX_VALUE
            val curCx = current.rect.centerX()
            for (i in entries.indices) {
                val e = entries[i]
                if (e.row != targetRow) continue
                val d = abs(e.rect.centerX() - curCx)
                if (d < bestDist) {
                    bestDist = d
                    best = e
                }
            }
            if (best != null) dpadFocused = best
            return
        }

        val curRow = current.row
        val curCx = current.rect.centerX()
        var best: KeyEntry? = null
        var bestEdge = if (dx < 0) Float.MIN_VALUE else Float.MAX_VALUE
        for (i in entries.indices) {
            val e = entries[i]
            if (e.row != curRow || e === current) continue
            val cx = e.rect.centerX()
            if (dx < 0) {
                if (cx < curCx - 0.5f && cx > bestEdge) {
                    bestEdge = cx
                    best = e
                }
            } else {
                if (cx > curCx + 0.5f && cx < bestEdge) {
                    bestEdge = cx
                    best = e
                }
            }
        }
        if (best != null) dpadFocused = best
    }

    // ---------------------------------------------------------------------------------------------
    // Drawing
    // ---------------------------------------------------------------------------------------------

    private fun approach(current: Float, target: Float): Float {
        if (current == target) return current
        val next = current + (target - current) * 0.35f
        return if (abs(next - target) < 0.004f) target else next
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        var needsFrame = false
        for (i in entries.indices) {
            val e = entries[i]
            if (e.hoverAnim != e.hoverTarget) {
                e.hoverAnim = approach(e.hoverAnim, e.hoverTarget)
                needsFrame = true
            }
            if (e.pressAnim != e.pressTarget) {
                e.pressAnim = approach(e.pressAnim, e.pressTarget)
                needsFrame = true
            }
        }

        if (cardRect.width() <= 0f) {
            if (needsFrame) postInvalidateOnAnimation()
            return
        }

        // Soft ambient shadows.
        cardShadow?.let { plate ->
            canvas.drawBitmap(plate.bitmap, cardRect.left - plate.pad, cardRect.top - plate.pad, null)
        }
        if (sidePodsVisible) {
            sideShadow?.let { plate ->
                canvas.drawBitmap(plate.bitmap, leftPodRect.left - plate.pad, leftPodRect.top - plate.pad, null)
                canvas.drawBitmap(plate.bitmap, rightPodRect.left - plate.pad, rightPodRect.top - plate.pad, null)
            }
        }

        // Floating pods.
        drawFloatingCard(canvas, cardRect)
        if (sidePodsVisible) {
            drawFloatingCard(canvas, leftPodRect)
            drawFloatingCard(canvas, rightPodRect)
        }

        // Keys.
        for (i in entries.indices) {
            drawEntry(canvas, entries[i])
        }

        // Voice listening / status pill in the center suggestion zone.
        if (isVoiceStatusVisible()) {
            drawVoiceStatus(canvas)
        }

        // D-pad focus ring.
        if (dpadActive) {
            val focused = dpadFocused
            if (focused != null) {
                val radius = when {
                    focused.row < 0 -> dp(13f)
                    focused.spec.type == KeyType.ACTION -> dp(18f)
                    else -> dp(10f)
                }
                focusRect.set(focused.rect)
                focusRect.inset(dp(0.5f), dp(0.5f))
                focusPaint.color = KeyboardColors.ACCENT
                canvas.drawRoundRect(focusRect, radius, radius, focusPaint)
            }
        }

        // Sticky popup.
        if (popupKey != null) {
            popupShadow?.let { plate ->
                canvas.drawBitmap(plate.bitmap, popupRect.left - plate.pad, popupRect.top - plate.pad, null)
            }
            keyPaint.color = KeyboardColors.POPUP_FILL
            canvas.drawRoundRect(popupRect, dp(21f), dp(21f), keyPaint)
            popupBorderPaint.color = KeyboardColors.POPUP_BORDER
            canvas.drawRoundRect(popupRect, dp(21f), dp(21f), popupBorderPaint)
            for (i in popupItems.indices) {
                if (i >= popupItemRects.size) break
                val ir = popupItemRects[i]
                val hovered = i == popupHoverIndex
                if (hovered) {
                    keyPaint.color = KeyboardColors.POPUP_ITEM_HOVER
                    canvas.drawRoundRect(ir, dp(16f), dp(16f), keyPaint)
                }
                popupTextPaint.color = if (hovered) Color.WHITE else KeyboardColors.LABEL
                canvas.drawText(popupItems[i], ir.centerX(), ir.centerY() + popupBaselineOffset, popupTextPaint)
            }
        }

        if (needsFrame) postInvalidateOnAnimation()
    }

    private fun drawFloatingCard(canvas: Canvas, rect: RectF) {
        cardPaint.color = KeyboardColors.CARD
        canvas.drawRoundRect(rect, dp(22f), dp(22f), cardPaint)
        tmpRect.set(rect)
        tmpRect.inset(dp(0.5f), dp(0.5f))
        canvas.drawRoundRect(tmpRect, dp(22f), dp(22f), cardBorderPaint)
    }

    private fun drawEntry(canvas: Canvas, entry: KeyEntry) {
        val spec = entry.spec
        when (spec.type) {
            KeyType.LANG, KeyType.VOICE, KeyType.CHIP, KeyType.PASTE, KeyType.SUGGESTION,
            KeyType.CURSOR_LEFT, KeyType.CURSOR_RIGHT, KeyType.DOCK, KeyType.HIDE,
            -> drawStripKey(canvas, entry)

            else -> drawMainKey(canvas, entry)
        }
    }

    private fun drawVoiceStatus(canvas: Canvas) {
        val available = voiceZoneRight - voiceZoneLeft
        if (available <= 0f) return
        val text = voiceStatusText?.takeIf { it.isNotEmpty() }
            ?: if (alphaDe) "H\u00F6rt zu\u2026" else "Listening\u2026"
        val maxTextWidth = max(dp(24f), available - dp(28f))
        val displayed: CharSequence = if (voiceStatusPaint.measureText(text) > maxTextWidth) {
            TextUtils.ellipsize(text, voiceStatusPaint, maxTextWidth, TextUtils.TruncateAt.END)
        } else {
            text
        }
        val w = max(dp(96f), voiceStatusPaint.measureText(displayed.toString()) + dp(28f))
            .coerceAtMost(available)
        val left = voiceZoneLeft + (available - w) / 2f
        tmpRect.set(left, voicePillTop, left + w, voicePillBottom)
        keyPaint.color = KeyboardColors.SUGGESTION_PRIMARY_REST
        canvas.drawRoundRect(tmpRect, dp(13f), dp(13f), keyPaint)
        voiceStatusPaint.color = KeyboardColors.SUGGESTION_PRIMARY_TEXT
        canvas.drawText(
            displayed,
            0,
            displayed.length,
            tmpRect.centerX(),
            tmpRect.centerY() + voiceBaselineOffset,
            voiceStatusPaint,
        )
    }

    private fun drawStripKey(canvas: Canvas, entry: KeyEntry) {
        val spec = entry.spec
        val r = entry.rect
        val h = entry.hoverAnim
        val p = entry.pressAnim
        val radius = dp(13f)

        if (spec.type == KeyType.SUGGESTION) {
            val primary = spec.suggestionIndex == 0
            val rest = if (primary) KeyboardColors.SUGGESTION_PRIMARY_REST else KeyboardColors.SUGGESTION_REST
            val hover = if (primary) KeyboardColors.SUGGESTION_PRIMARY_HOVER else KeyboardColors.SUGGESTION_HOVER
            val pressed = if (primary) KeyboardColors.SUGGESTION_PRIMARY_PRESSED else KeyboardColors.SUGGESTION_PRESSED
            keyPaint.color = blendColor(blendColor(rest, hover, h), pressed, p)
            canvas.drawRoundRect(r, radius, radius, keyPaint)
            suggestionPaint.color = if (primary) KeyboardColors.SUGGESTION_PRIMARY_TEXT else KeyboardColors.SUGGESTION_TEXT
            canvas.drawText(spec.label, r.centerX(), r.centerY() + suggestionBaselineOffset, suggestionPaint)
            return
        }

        val rest: Int
        val hover: Int
        val pressed: Int
        if (spec.type == KeyType.VOICE && voiceListening) {
            rest = KeyboardColors.ACTION_BG
            hover = blendColor(KeyboardColors.ACTION_BG, Color.WHITE, 0.08f)
            pressed = blendColor(KeyboardColors.ACTION_BG, Color.BLACK, 0.12f)
        } else if (spec.type == KeyType.PASTE) {
            rest = KeyboardColors.PASTE_FILL
            hover = KeyboardColors.PASTE_HOVER
            pressed = KeyboardColors.PASTE_PRESSED
        } else {
            rest = KeyboardColors.MOD_REST
            hover = KeyboardColors.MOD_HOVER
            pressed = KeyboardColors.MOD_PRESSED
        }
        keyPaint.color = blendColor(blendColor(rest, hover, h), pressed, p)
        canvas.drawRoundRect(r, radius, radius, keyPaint)

        when (spec.type) {
            KeyType.LANG -> {
                canvas.drawText(spec.label, r.centerX(), r.centerY() + smallBaselineOffset, langPaint)
            }

            KeyType.CHIP -> {
                canvas.drawText(spec.label, r.centerX(), r.centerY() + smallBaselineOffset, chipPaint)
            }

            KeyType.PASTE -> {
                iconRenderer.draw(canvas, KeyIcon.PASTE, r.left + dp(13f), r.centerY(), dp(13f), KeyboardColors.ACCENT)
                canvas.drawText(spec.label, r.centerX() + dp(7f), r.centerY() + smallBaselineOffset, pasteTextPaint)
            }

            KeyType.VOICE -> {
                val iconColor = if (voiceListening) KeyboardColors.ACTION_FG else KeyboardColors.STRIP_ICON
                iconRenderer.draw(canvas, KeyIcon.MIC, r.centerX(), r.centerY(), dp(15f), iconColor)
            }

            else -> {
                val iconColor = if (spec.type == KeyType.DOCK) KeyboardColors.LABEL else KeyboardColors.STRIP_ICON
                iconRenderer.draw(canvas, spec.icon, r.centerX(), r.centerY(), dp(15f), iconColor)
            }
        }
    }

    private fun drawMainKey(canvas: Canvas, entry: KeyEntry) {
        val spec = entry.spec
        val r = entry.rect
        val h = entry.hoverAnim
        val p = entry.pressAnim

        when (spec.type) {
            KeyType.CHAR -> {
                val radius = dp(10f)
                val insetX = p * r.width() * 0.025f
                val insetY = p * r.height() * 0.025f
                tmpRect.set(r.left + insetX, r.top + insetY, r.right - insetX, r.bottom - insetY)
                keyPaint.color = blendColor(
                    blendColor(KeyboardColors.KEY_REST, KeyboardColors.KEY_HOVER, h),
                    KeyboardColors.KEY_PRESSED,
                    p,
                )
                canvas.drawRoundRect(tmpRect, radius, radius, keyPaint)
                if (h > 0.01f) {
                    keyRimPaint.color = scaleAlpha(KeyboardColors.KEY_HOVER_RIM, h)
                    canvas.drawRoundRect(tmpRect, radius, radius, keyRimPaint)
                }
                if (spec.label.length > 1) {
                    sideLabelPaint.color = KeyboardColors.LABEL
                    canvas.drawText(spec.label, r.centerX(), r.centerY() + sideBaselineOffset, sideLabelPaint)
                } else {
                    labelPaint.color = KeyboardColors.LABEL
                    canvas.drawText(spec.label, r.centerX(), r.centerY() + labelBaselineOffset, labelPaint)
                }
                val sub = spec.subHint
                if (sub != null) {
                    canvas.drawText(sub, r.right - dp(6f), r.top + subHintBaselineFromTop, subHintPaint)
                }
            }

            KeyType.SPACE -> {
                val radius = dp(10f)
                if (cursorScrubMode) {
                    keyPaint.color = KeyboardColors.SUGGESTION_PRIMARY_REST
                    canvas.drawRoundRect(r, radius, radius, keyPaint)
                    keyRimPaint.color = KeyboardColors.KEY_HOVER_RIM
                    canvas.drawRoundRect(r, radius, radius, keyRimPaint)
                    spaceLabelPaint.color = KeyboardColors.SUGGESTION_PRIMARY_TEXT
                    canvas.drawText(
                        "\u25C0   Cursor   \u25B6",
                        r.centerX(),
                        r.centerY() + spaceBaselineOffset,
                        spaceLabelPaint,
                    )
                } else {
                    keyPaint.color = blendColor(
                        blendColor(KeyboardColors.KEY_REST, KeyboardColors.KEY_HOVER, h),
                        KeyboardColors.KEY_PRESSED,
                        p,
                    )
                    canvas.drawRoundRect(r, radius, radius, keyPaint)
                    if (h > 0.01f) {
                        keyRimPaint.color = scaleAlpha(KeyboardColors.KEY_HOVER_RIM, h)
                        canvas.drawRoundRect(r, radius, radius, keyRimPaint)
                    }
                    spaceLabelPaint.color = KeyboardColors.SPACE_LABEL
                    val localeLabel = if (alphaDe) "Deutsch" else "English"
                    canvas.drawText(localeLabel, r.centerX(), r.centerY() + spaceBaselineOffset, spaceLabelPaint)
                }
            }

            KeyType.ACTION -> {
                val radius = dp(18f)
                keyPaint.color = blendColor(
                    blendColor(KeyboardColors.ACCENT, KeyboardColors.ACCENT_HOVER, h),
                    KeyboardColors.ACCENT_PRESSED,
                    p,
                )
                canvas.drawRoundRect(r, radius, radius, keyPaint)
                iconRenderer.draw(canvas, spec.icon, r.centerX(), r.centerY(), dp(22f), KeyboardColors.ACCENT_ON)
            }

            KeyType.SHIFT -> {
                val radius = dp(10f)
                val rest: Int
                val hover: Int
                val pressed: Int
                val iconColor: Int
                val icon: KeyIcon
                when (shiftState) {
                    ShiftState.ONCE -> {
                        rest = KeyboardColors.SHIFT_ONCE_FILL
                        hover = blendColor(KeyboardColors.SHIFT_ONCE_FILL, Color.WHITE, 0.08f)
                        pressed = blendColor(KeyboardColors.SHIFT_ONCE_FILL, Color.BLACK, 0.12f)
                        iconColor = KeyboardColors.SHIFT_ONCE_ICON
                        icon = KeyIcon.SHIFT_ON
                    }

                    ShiftState.CAPS_LOCK -> {
                        rest = KeyboardColors.ACCENT
                        hover = KeyboardColors.ACCENT_HOVER
                        pressed = KeyboardColors.ACCENT_PRESSED
                        iconColor = KeyboardColors.ACCENT_ON
                        icon = KeyIcon.CAPS_LOCK
                    }

                    ShiftState.OFF -> {
                        rest = KeyboardColors.MOD_REST
                        hover = KeyboardColors.MOD_HOVER
                        pressed = KeyboardColors.MOD_PRESSED
                        iconColor = KeyboardColors.LABEL
                        icon = KeyIcon.SHIFT_OFF
                    }
                }
                keyPaint.color = blendColor(blendColor(rest, hover, h), pressed, p)
                canvas.drawRoundRect(r, radius, radius, keyPaint)
                iconRenderer.draw(canvas, icon, r.centerX(), r.centerY(), dp(20f), iconColor)
            }

            KeyType.BACKSPACE -> {
                drawModifierKey(canvas, r, h, p)
                iconRenderer.draw(canvas, KeyIcon.BACKSPACE, r.centerX(), r.centerY(), dp(21f), KeyboardColors.LABEL)
            }

            KeyType.SYMBOLS, KeyType.SYMBOLS_2, KeyType.ABC -> {
                drawModifierKey(canvas, r, h, p)
                funcLabelPaint.color = KeyboardColors.LABEL
                canvas.drawText(spec.label, r.centerX(), r.centerY() + funcBaselineOffset, funcLabelPaint)
            }

            else -> Unit
        }
    }

    private fun drawModifierKey(canvas: Canvas, r: RectF, h: Float, p: Float) {
        val radius = dp(10f)
        keyPaint.color = blendColor(
            blendColor(KeyboardColors.MOD_REST, KeyboardColors.MOD_HOVER, h),
            KeyboardColors.MOD_PRESSED,
            p,
        )
        canvas.drawRoundRect(r, radius, radius, keyPaint)
    }

    private companion object {
        const val LONG_PRESS_MS = 300L
        const val REPEAT_DELAY_MS = 380L
        const val BACKSPACE_FAST_PERIOD_MS = 95L
        const val BACKSPACE_MEDIUM_PERIOD_MS = 65L
        const val BACKSPACE_WORD_PERIOD_MS = 135L
        const val CURSOR_REPEAT_PERIOD_MS = 85L
        const val DOUBLE_TAP_MS = 400L
        const val SIDE_PODS_MIN_WIDTH_DP = 760f
    }
}
