package dev.lunar.keyboard

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import java.util.Locale

class LunarImeService : InputMethodService(), LunarKeyboardView.Listener {

    private lateinit var prefs: SharedPreferences
    private lateinit var suggester: WordSuggester
    private var keyboardView: LunarKeyboardView? = null
    private var currentEditorInfo: EditorInfo? = null
    private var clipboardListenerRegistered = false
    private var alphaDe = true
    private var suggestionsEnabled = false
    private var autoSpaceAfterSuggestion = false
    private var expectedSuggestionCursor = -1
    private var preDeleteCursor = -1
    private var suggestionCommitTime = 0L
    private var voiceAvailable = false
    private var voiceListening = false
    private var recognizer: SpeechRecognizer? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var voiceStatusClearRunnable: Runnable? = null

    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
        keyboardView?.updatePasteText(readPasteText())
    }

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val defaultDe = Locale.getDefault().language == "de"
        alphaDe = prefs.getBoolean(KEY_ALPHA_DE, defaultDe)
        suggester = WordSuggester(this)
        suggester.onLoaded = { refreshSuggestions() }
    }

    override fun onDestroy() {
        cancelVoiceSession(clearStatus = false)
        recognizer?.destroy()
        recognizer = null
        suggester.close()
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        val view = LunarKeyboardView(this)
        view.listener = this
        keyboardView = view
        val dockTop = prefs.getBoolean(KEY_DOCK_TOP, false)
        view.initState(alphaDe = alphaDe, dockTop = dockTop)
        voiceAvailable = isSpeechRecognitionAvailable()
        view.setVoiceState(voiceAvailable, false, null)
        styleWindow()
        return view
    }

    override fun onStartInput(info: EditorInfo, restarting: Boolean) {
        super.onStartInput(info, restarting)
        currentEditorInfo = info
        resetSuggestionFlags()
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        cancelVoiceSession(clearStatus = false)
        currentEditorInfo = info
        suggestionsEnabled = computeSuggestionsEnabled(info)
        resetSuggestionFlags()
        voiceAvailable = isSpeechRecognitionAvailable()
        styleWindow()

        val view = keyboardView
        if (view != null) {
            val kind = classifyField(info)
            val icon = iconForAction(info)
            val autoCaps = shouldAutoCapsFor(info)
            val paste = readPasteText()
            view.startInput(kind, icon, autoCaps, paste)
            view.setVoiceState(voiceAvailable, false, null)
            applyDockGravity()
        }
        refreshSuggestions()
        registerClipboardListener()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        keyboardView?.cancelInteractions()
        cancelVoiceSession(clearStatus = true)
        resetSuggestionFlags()
        if (finishingInput) {
            suggestionsEnabled = false
            currentEditorInfo = null
        }
        super.onFinishInputView(finishingInput)
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(
            oldSelStart,
            oldSelEnd,
            newSelStart,
            newSelEnd,
            candidatesStart,
            candidatesEnd,
        )
        if (autoSpaceAfterSuggestion) {
            val now = SystemClock.uptimeMillis()
            val collapsed = newSelStart == newSelEnd
            val recentCommit = now - suggestionCommitTime < 200L
            val matchesExpected = collapsed && (
                (expectedSuggestionCursor >= 0 && newSelStart == expectedSuggestionCursor) ||
                    (preDeleteCursor >= 0 && newSelStart == preDeleteCursor)
                )
            if (!collapsed || (!recentCommit && !matchesExpected)) {
                autoSpaceAfterSuggestion = false
                expectedSuggestionCursor = -1
                preDeleteCursor = -1
            }
        }
        refreshSuggestions()
    }

    override fun onWindowShown() {
        super.onWindowShown()
        styleWindow()
        registerClipboardListener()
    }

    override fun onWindowHidden() {
        unregisterClipboardListener()
        super.onWindowHidden()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onEvaluateInputViewShown(): Boolean = true

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val view = keyboardView ?: return
        if (view.cardRect.width() <= 0f) return
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        view.applyTouchableRegion(outInsets.touchableRegion)
        val inputViewHeight = if (view.height > 0) view.height else view.measuredHeight
        if (view.dockTop) {
            outInsets.contentTopInsets = inputViewHeight
            outInsets.visibleTopInsets = inputViewHeight
        } else {
            val top = view.cardRect.top.toInt()
            outInsets.contentTopInsets = top
            outInsets.visibleTopInsets = top
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val view = keyboardView
        if (view != null && isInputViewShown) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
                -> if (view.handleDpadKey(keyCode)) return true

                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    val repeat = event?.repeatCount ?: 0
                    if (repeat > 0) return true
                    if (view.handleDpadKey(keyCode)) return true
                }

                KeyEvent.KEYCODE_BACK -> {
                    if (voiceListening) {
                        stopVoiceListening()
                        return true
                    }
                    if (view.closePopupIfOpen()) return true
                    requestHideSelf(0)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (isInputViewShown) {
            when (keyCode) {
                KeyEvent.KEYCODE_BACK,
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                -> return true
            }
        }
        return super.onKeyUp(keyCode, event)
    }

    // ---------------------------------------------------------------------------------------------
    // LunarKeyboardView.Listener
    // ---------------------------------------------------------------------------------------------

    override fun onCommitText(text: CharSequence) {
        dismissVoiceOnInput()
        val ic = currentInputConnection ?: return
        val value = text.toString()
        if (autoSpaceAfterSuggestion) {
            if (value.length == 1 && value[0] in SUGGESTION_PUNCTUATION) {
                try {
                    ic.deleteSurroundingText(1, 0)
                } catch (_: Throwable) {
                    // Ignore; still commit the punctuation.
                }
            }
            autoSpaceAfterSuggestion = false
            expectedSuggestionCursor = -1
            preDeleteCursor = -1
        }
        if (value == " " && suggestionsEnabled) {
            learnWordBeforeCursor(ic)
        }
        ic.commitText(text, 1)
        refreshSuggestions()
    }

    override fun onSuggestionSelected(item: SuggestionItem) {
        dismissVoiceOnInput()
        val ic = currentInputConnection ?: return
        if (!suggestionsEnabled) {
            keyboardView?.updateSuggestions(emptyList())
            return
        }
        val suggestion = item.text
        val replaceLength = item.replaceLength.coerceAtLeast(0)
        val oldCursor = cursorPosition(ic)
        if (replaceLength > 0) {
            try {
                ic.deleteSurroundingText(replaceLength, 0)
            } catch (_: Throwable) {
                // Continue committing the suggestion.
            }
        }
        ic.commitText(suggestion + " ", 1)
        autoSpaceAfterSuggestion = true
        suggestionCommitTime = SystemClock.uptimeMillis()
        if (oldCursor >= 0 && replaceLength <= oldCursor) {
            preDeleteCursor = oldCursor - replaceLength
            expectedSuggestionCursor = oldCursor - replaceLength + suggestion.length + 1
        } else {
            preDeleteCursor = -1
            expectedSuggestionCursor = -1
        }
        suggester.learnWord(suggestion)
        keyboardView?.updateSuggestions(emptyList())
        keyboardView?.onReturnCommitted()
        refreshSuggestions()
    }

    override fun onBackspace() {
        dismissVoiceOnInput()
        autoSpaceAfterSuggestion = false
        expectedSuggestionCursor = -1
        preDeleteCursor = -1
        val ic = currentInputConnection ?: return
        val selected = try {
            ic.getSelectedText(0)
        } catch (_: Throwable) {
            null
        }
        if (!selected.isNullOrEmpty()) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        } else {
            val handled = try {
                ic.deleteSurroundingTextInCodePoints(1, 0)
            } catch (_: Throwable) {
                false
            }
            if (!handled) {
                ic.deleteSurroundingText(1, 0)
            }
        }
        refreshSuggestions()
    }

    override fun onBackspaceWord() {
        dismissVoiceOnInput()
        autoSpaceAfterSuggestion = false
        expectedSuggestionCursor = -1
        preDeleteCursor = -1
        val ic = currentInputConnection ?: return
        val selected = try {
            ic.getSelectedText(0)
        } catch (_: Throwable) {
            null
        }
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
            refreshSuggestions()
            return
        }
        val before = readTextBefore(ic, 64)
        var i = before.length
        while (i > 0 && before[i - 1].isWhitespace()) i--
        if (i > 0) {
            if (isWordDeletionChar(before[i - 1])) {
                while (i > 0 && isWordDeletionChar(before[i - 1])) i--
            } else {
                i--
            }
        }
        val deleteCount = before.length - i
        if (deleteCount > 0) {
            try {
                ic.deleteSurroundingText(deleteCount, 0)
            } catch (_: Throwable) {
                // Ignore deletion failures on picky editors.
            }
        }
        refreshSuggestions()
    }

    private fun isWordDeletionChar(ch: Char): Boolean {
        return ch.isLetterOrDigit() || ch == '\'' || ch == '\u2019'
    }

    override fun onCursorMove(direction: Int) {
        dismissVoiceOnInput()
        autoSpaceAfterSuggestion = false
        expectedSuggestionCursor = -1
        preDeleteCursor = -1
        val ic = currentInputConnection ?: return
        val step = if (direction < 0) -1 else 1
        // Guard strictly at text boundaries so Android TV never moves focus out of the EditText
        // onto a neighboring widget (e.g. voice search mic) and dismisses the keyboard.
        val adjacent = try {
            if (step < 0) ic.getTextBeforeCursor(1, 0) else ic.getTextAfterCursor(1, 0)
        } catch (_: Throwable) {
            null
        }
        if (adjacent.isNullOrEmpty()) return

        val extracted = try {
            ic.getExtractedText(ExtractedTextRequest(), 0)
        } catch (_: Throwable) {
            null
        }
        if (extracted != null && extracted.selectionEnd >= 0) {
            val base = if (step < 0) extracted.selectionStart else extracted.selectionEnd
            val target = (base + step).coerceIn(0, extracted.text?.length ?: base)
            if (target != base || extracted.selectionStart != extracted.selectionEnd) {
                try {
                    ic.setSelection(target, target)
                    refreshSuggestions()
                    return
                } catch (_: Throwable) {
                    // Fall through to guarded DPAD event below.
                }
            } else {
                return
            }
        }

        val keyCode = if (step < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        sendDownUpKeyEvents(keyCode)
        refreshSuggestions()
    }

    override fun onEditorAction() {
        dismissVoiceOnInput()
        val info = currentEditorInfo
        val ic = currentInputConnection ?: return
        if (suggestionsEnabled) {
            learnWordBeforeCursor(ic)
        }
        autoSpaceAfterSuggestion = false
        expectedSuggestionCursor = -1
        preDeleteCursor = -1
        val action = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val noEnterAction = info != null && (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        val performAction = !noEnterAction && (
            action == EditorInfo.IME_ACTION_SEARCH ||
                action == EditorInfo.IME_ACTION_GO ||
                action == EditorInfo.IME_ACTION_SEND ||
                action == EditorInfo.IME_ACTION_NEXT ||
                action == EditorInfo.IME_ACTION_DONE
            )
        if (performAction) {
            ic.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            keyboardView?.onReturnCommitted()
        }
        refreshSuggestions()
    }

    override fun onHideKeyboard() {
        requestHideSelf(0)
    }

    override fun onLanguageChanged(alphaDe: Boolean) {
        dismissVoiceOnInput()
        this.alphaDe = alphaDe
        prefs.edit().putBoolean(KEY_ALPHA_DE, alphaDe).apply()
        refreshSuggestions()
    }

    override fun onDockChanged(dockTop: Boolean) {
        prefs.edit().putBoolean(KEY_DOCK_TOP, dockTop).apply()
        applyDockGravity()
        keyboardView?.requestLayout()
    }

    override fun shouldAutoCaps(): Boolean {
        val info = currentEditorInfo ?: return false
        return shouldAutoCapsFor(info)
    }

    override fun onVoiceToggle() {
        if (voiceListening) {
            stopVoiceListening()
            return
        }
        if (!voiceAvailable) {
            voiceAvailable = isSpeechRecognitionAvailable()
            keyboardView?.setVoiceState(voiceAvailable, false, null)
            if (!voiceAvailable) return
        }
        startVoiceListening()
    }

    // ---------------------------------------------------------------------------------------------
    // Voice input
    // ---------------------------------------------------------------------------------------------

    private fun isSpeechRecognitionAvailable(): Boolean {
        return try {
            SpeechRecognizer.isRecognitionAvailable(this)
        } catch (_: Throwable) {
            false
        }
    }

    private fun hasRecordAudioPermission(): Boolean =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun listeningLabel(): String =
        if (alphaDe) "H\u00F6rt zu\u2026" else "Listening\u2026"

    private fun didntCatchLabel(): String =
        if (alphaDe) "Nichts erkannt" else "Didn't catch that"

    private fun micPermissionLabel(): String =
        if (alphaDe) "Mikrofon in Einstellungen erlauben" else "Allow mic in Settings"

    private fun unavailableLabel(): String =
        if (alphaDe) "Spracheingabe nicht verf\u00FCgbar" else "Voice input unavailable"

    private fun cancelVoiceStatusClear() {
        voiceStatusClearRunnable?.let { mainHandler.removeCallbacks(it) }
        voiceStatusClearRunnable = null
    }

    private fun cancelVoiceCapture() {
        if (!voiceListening) return
        voiceListening = false
        try {
            recognizer?.cancel()
        } catch (_: Throwable) {
            // Ignore recognizer cancellation failures.
        }
    }

    private fun stopVoiceListening() {
        cancelVoiceStatusClear()
        cancelVoiceCapture()
        keyboardView?.setVoiceState(voiceAvailable, false, null)
    }

    private fun cancelVoiceSession(clearStatus: Boolean) {
        cancelVoiceStatusClear()
        cancelVoiceCapture()
        if (clearStatus) {
            keyboardView?.setVoiceState(voiceAvailable, false, null)
        }
    }

    private fun dismissVoiceOnInput() {
        if (!voiceListening && voiceStatusClearRunnable == null) return
        cancelVoiceStatusClear()
        cancelVoiceCapture()
        keyboardView?.setVoiceState(voiceAvailable, false, null)
    }

    private fun showVoiceStatusBriefly(text: String, durationMs: Long) {
        cancelVoiceStatusClear()
        keyboardView?.setVoiceState(voiceAvailable, false, text)
        val runnable = Runnable {
            voiceStatusClearRunnable = null
            keyboardView?.setVoiceState(voiceAvailable, false, null)
        }
        voiceStatusClearRunnable = runnable
        mainHandler.postDelayed(runnable, durationMs)
    }

    private fun startVoiceListening() {
        if (!hasRecordAudioPermission()) {
            showVoiceStatusBriefly(micPermissionLabel(), 2000L)
            return
        }
        cancelVoiceStatusClear()
        val rec = recognizer ?: try {
            SpeechRecognizer.createSpeechRecognizer(this).also {
                it.setRecognitionListener(voiceRecognitionListener)
                recognizer = it
            }
        } catch (_: Throwable) {
            null
        }
        if (rec == null) {
            showVoiceStatusBriefly(unavailableLabel(), 2000L)
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (alphaDe) "de-DE" else "en-US")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }
        voiceListening = true
        keyboardView?.setVoiceState(voiceAvailable, true, listeningLabel())
        try {
            rec.startListening(intent)
        } catch (_: Throwable) {
            voiceListening = false
            showVoiceStatusBriefly(unavailableLabel(), 2000L)
        }
    }

    private fun firstRecognitionResult(results: Bundle?): String? {
        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        return list?.firstOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun commitVoiceResult(result: String) {
        val ic = currentInputConnection ?: return
        autoSpaceAfterSuggestion = false
        expectedSuggestionCursor = -1
        preDeleteCursor = -1
        val before = readTextBefore(ic, 1)
        val prefix = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
        ic.commitText(prefix + result, 1)
        if (suggestionsEnabled) {
            for (word in result.split(' ', '\n', '\t', '\r')) {
                if (word.isNotBlank()) suggester.learnWord(word)
            }
        }
        refreshSuggestions()
    }

    private val voiceRecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (!voiceListening) return
            keyboardView?.setVoiceState(voiceAvailable, true, listeningLabel())
        }

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) = Unit

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() = Unit

        override fun onPartialResults(partialResults: Bundle?) {
            if (!voiceListening) return
            val partial = firstRecognitionResult(partialResults) ?: return
            keyboardView?.setVoiceState(voiceAvailable, true, partial)
        }

        override fun onResults(results: Bundle?) {
            if (!voiceListening) return
            val text = firstRecognitionResult(results)
            voiceListening = false
            cancelVoiceStatusClear()
            if (text == null) {
                showVoiceStatusBriefly(didntCatchLabel(), 1600L)
                return
            }
            keyboardView?.setVoiceState(voiceAvailable, false, null)
            commitVoiceResult(text)
        }

        override fun onError(error: Int) {
            if (!voiceListening) return
            voiceListening = false
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    showVoiceStatusBriefly(didntCatchLabel(), 1600L)
                }

                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    showVoiceStatusBriefly(micPermissionLabel(), 2000L)
                }

                else -> {
                    cancelVoiceStatusClear()
                    keyboardView?.setVoiceState(voiceAvailable, false, null)
                }
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private fun styleWindow() {
        val w = window?.window ?: return
        w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        w.setDimAmount(0f)
        applyDockGravity()
    }

    private fun applyDockGravity() {
        val w = window?.window ?: return
        val dockTop = keyboardView?.dockTop ?: prefs.getBoolean(KEY_DOCK_TOP, false)
        w.setGravity(if (dockTop) Gravity.TOP else Gravity.BOTTOM)
    }

    private fun classifyField(info: EditorInfo): FieldKind {
        val type = info.inputType
        val cls = type and InputType.TYPE_MASK_CLASS
        val variation = type and InputType.TYPE_MASK_VARIATION
        if (cls == InputType.TYPE_CLASS_NUMBER) {
            return if (variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) FieldKind.PASSWORD else FieldKind.NUMBER
        }
        if (cls == InputType.TYPE_CLASS_PHONE) return FieldKind.PHONE
        if (cls == InputType.TYPE_CLASS_TEXT) {
            return when (variation) {
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                -> FieldKind.EMAIL

                InputType.TYPE_TEXT_VARIATION_URI -> FieldKind.URI
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                -> FieldKind.PASSWORD

                else -> FieldKind.TEXT
            }
        }
        return FieldKind.TEXT
    }

    private fun iconForAction(info: EditorInfo): KeyIcon {
        val noEnterAction = (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (noEnterAction) return KeyIcon.RETURN
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> KeyIcon.SEARCH
            EditorInfo.IME_ACTION_GO -> KeyIcon.GO
            EditorInfo.IME_ACTION_SEND -> KeyIcon.SEND
            EditorInfo.IME_ACTION_NEXT -> KeyIcon.NEXT
            EditorInfo.IME_ACTION_DONE -> KeyIcon.DONE
            else -> KeyIcon.RETURN
        }
    }

    private fun shouldAutoCapsFor(info: EditorInfo): Boolean {
        val kind = classifyField(info)
        if (kind == FieldKind.PASSWORD ||
            kind == FieldKind.URI ||
            kind == FieldKind.EMAIL ||
            kind == FieldKind.NUMBER ||
            kind == FieldKind.PHONE
        ) {
            return false
        }
        val ic = currentInputConnection ?: return false
        val caps = try {
            ic.getCursorCapsMode(info.inputType)
        } catch (_: Throwable) {
            0
        }
        return caps != 0
    }

    private fun computeSuggestionsEnabled(info: EditorInfo): Boolean {
        if (classifyField(info) != FieldKind.TEXT) return false
        if ((info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0) return false
        return true
    }

    private fun resetSuggestionFlags() {
        autoSpaceAfterSuggestion = false
        expectedSuggestionCursor = -1
        preDeleteCursor = -1
    }

    private fun refreshSuggestions() {
        val view = keyboardView ?: return
        if (!suggestionsEnabled) {
            view.updateSuggestions(emptyList())
            return
        }
        val ic = currentInputConnection
        if (ic == null) {
            view.updateSuggestions(emptyList())
            return
        }
        val after = try {
            ic.getTextAfterCursor(1, 0)?.toString()
        } catch (_: Throwable) {
            null
        }
        if (!after.isNullOrEmpty() && (after[0].isLetterOrDigit() || after[0] == '\'' || after[0] == '\u2019')) {
            view.updateSuggestions(emptyList())
            return
        }
        val before = readTextBefore(ic, 64)
        val locale = if (alphaDe) KeyboardLayoutLocale.DE else KeyboardLayoutLocale.EN
        view.updateSuggestions(suggester.suggest(before, locale, 4))
    }

    private fun readTextBefore(ic: InputConnection, maxChars: Int): String {
        return try {
            ic.getTextBeforeCursor(maxChars, 0)?.toString() ?: ""
        } catch (_: Throwable) {
            ""
        }
    }

    private fun trailingWord(text: String): String {
        var start = text.length
        while (start > 0) {
            val c = text[start - 1]
            if (c.isLetter() || c == '\'' || c == '\u2019') {
                start--
            } else {
                break
            }
        }
        return text.substring(start)
    }

    private fun learnWordBeforeCursor(ic: InputConnection) {
        if (!suggestionsEnabled) return
        val word = trailingWord(readTextBefore(ic, 32))
        if (word.isNotEmpty()) {
            suggester.learnWord(word)
        }
    }

    private fun cursorPosition(ic: InputConnection): Int {
        return try {
            val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
            if (extracted != null && extracted.selectionStart == extracted.selectionEnd) {
                extracted.selectionStart
            } else {
                -1
            }
        } catch (_: Throwable) {
            -1
        }
    }

    private fun readPasteText(): String? {
        return try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
            val clip = cm.primaryClip ?: return null
            if (clip.itemCount <= 0) return null
            val item = clip.getItemAt(0)
            val raw = item.text?.toString() ?: item.coerceToText(this)?.toString() ?: return null
            if (raw.contains('\n') || raw.contains('\r')) return null
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.length > 60) return null
            trimmed
        } catch (_: Throwable) {
            null
        }
    }

    private fun registerClipboardListener() {
        if (clipboardListenerRegistered) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        try {
            cm.addPrimaryClipChangedListener(clipboardListener)
            clipboardListenerRegistered = true
        } catch (_: Throwable) {
            // Ignore: clipboard listener is a convenience enhancement.
        }
    }

    private fun unregisterClipboardListener() {
        if (!clipboardListenerRegistered) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        try {
            cm.removePrimaryClipChangedListener(clipboardListener)
        } catch (_: Throwable) {
            // Ignore.
        }
        clipboardListenerRegistered = false
    }

    private companion object {
        const val PREFS_NAME = "lunar_keyboard_prefs"
        const val KEY_ALPHA_DE = "alpha_de"
        const val KEY_DOCK_TOP = "dock_top"
        const val SUGGESTION_PUNCTUATION = ".,!?:;"
    }
}
