package com.voiceflow.keyboard.ime

import android.annotation.SuppressLint
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.voiceflow.keyboard.BuildConfig
import com.voiceflow.keyboard.R
import com.voiceflow.keyboard.data.db.RecordingEntity
import com.voiceflow.keyboard.data.db.VoiceFlowDatabase
import com.voiceflow.keyboard.data.gemini.GeminiApiClient
import com.voiceflow.keyboard.data.model.OutputModes
import com.voiceflow.keyboard.data.model.OutputTone
import com.voiceflow.keyboard.data.model.RecordingType
import com.voiceflow.keyboard.data.prefs.AppPreferences
import com.voiceflow.keyboard.service.TranscriptionCoordinator
import com.voiceflow.keyboard.service.VoiceFlowController
import com.voiceflow.keyboard.service.VoiceRecordingService
import com.voiceflow.keyboard.service.VoiceUiState
import com.voiceflow.keyboard.ui.CustomLanguageActivity
import com.voiceflow.keyboard.ui.MainActivity
import com.voiceflow.keyboard.updater.UpdatePolicy
import com.voiceflow.keyboard.util.ClipboardHelper
import com.voiceflow.keyboard.util.FormatUtils
import com.voiceflow.keyboard.util.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class VoiceFlowImeService : InputMethodService(), VaaniFlowKeyListener {

    private lateinit var prefs: AppPreferences
    private lateinit var coordinator: TranscriptionCoordinator
    private val geminiClient = GeminiApiClient()
    private val dao by lazy { VoiceFlowDatabase.getInstance(this).recordingDao() }
    private val keyboardState = KeyboardStateController()
    private val typeTranslate = TypeTranslateController()
    private val clipboardManager by lazy {
        getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    }

    private var uiScope: CoroutineScope? = null
    private var observationJob: Job? = null
    private val translateScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var typeTranslateJob: Job? = null
    private var clipTranslateJob: Job? = null

    private var rootView: View? = null
    private var updatePill: View? = null
    private var tvUpdatePillLabel: TextView? = null
    private var btnUpdatePillDismiss: View? = null
    private var containerVoice: View? = null
    private var containerTyping: View? = null
    private var keyCanvasView: VaaniFlowKeyCanvasView? = null

    private var modeChipContainer: LinearLayout? = null
    private var typingLangChipContainer: LinearLayout? = null
    private var panelVoice: View? = null
    private var panelMore: View? = null
    private var moreToneContainer: LinearLayout? = null
    private var moreLanguagesContainer: LinearLayout? = null

    private var voiceFontBar: View? = null
    private var voiceFontContainer: LinearLayout? = null
    private var typingFontBar: View? = null
    private var typingFontContainer: LinearLayout? = null
    private var btnVoiceFontToggle: TextView? = null
    private var btnTypingFontToggle: TextView? = null

    private var btnWhisperBoost: View? = null
    private var ivWhisperIcon: ImageView? = null
    private var tvWhisperLabel: TextView? = null
    private var btnVoiceAutoToggle: TextView? = null
    private var btnTypingAutoToggle: TextView? = null
    private var btnVoicePaste: View? = null
    private var ivVoicePaste: ImageView? = null
    private var tvVoicePaste: TextView? = null
    private var btnTypingPaste: View? = null
    private var ivTypingPaste: ImageView? = null
    private var tvTypingPaste: TextView? = null
    private var btnTypingUndo: TextView? = null

    private var btnTypeTranslateToggle: TextView? = null
    private var typeTranslateBar: View? = null
    private var tvTypeTranslateBuffer: TextView? = null
    private var pbTypeTranslate: ProgressBar? = null
    private var btnTypeTranslateSend: View? = null

    private var clipTranslateCard: View? = null
    private var tvClipTrTitle: TextView? = null
    private var tvClipTrBody: TextView? = null
    private var btnClipTrCopy: TextView? = null
    private var lastClipTranslation: String = ""

    private var btnLeftKeyboard: View? = null
    private var tvTimer: TextView? = null
    private var tvStatus: TextView? = null
    private var btnMic: ImageButton? = null
    private var micHalo: View? = null
    private var micProgress: ProgressBar? = null
    private var btnCancel: View? = null
    private var btnRetryLast: ImageButton? = null

    private var isMorePanelOpen = false
    private var isFontBarOpen = false
    private var latestRetryable: RecordingEntity? = null
    private var pendingUndo: AutoCorrectionResult? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val clearUndoRunnable = Runnable { clearUndoChip() }
    private val restoreVoiceStatusRunnable = Runnable {
        renderVoiceState(VoiceFlowController.uiState.value)
    }
    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            performBackspace()
            mainHandler.postDelayed(this, BACKSPACE_REPEAT_MS)
        }
    }

    private val clipChangedListener = ClipboardManager.OnPrimaryClipChangedListener {
        renderPasteButtons()
    }

    private val imeCommitter: (String) -> Boolean = { text ->
        val ic = currentInputConnection
        if (ic != null) {
            ic.commitText(text, 1)
        } else {
            false
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = AppPreferences.getInstance(this)
        coordinator = TranscriptionCoordinator.getInstance(this)
    }

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    override fun onCreateInputView(): View {
        val root = layoutInflater.inflate(R.layout.keyboard_voiceflow, null)
        rootView = root

        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val navBars = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            view.setPadding(0, 0, 0, navBars.bottom)
            insets
        }

        updatePill = root.findViewById(R.id.update_pill)
        tvUpdatePillLabel = root.findViewById(R.id.tv_update_pill_label)
        btnUpdatePillDismiss = root.findViewById(R.id.btn_update_pill_dismiss)
        tvUpdatePillLabel?.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            openUpdateDialog()
        }
        btnUpdatePillDismiss?.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            prefs.getAvailableUpdate()?.let { info ->
                prefs.setDismissedUpdateVersionCode(info.versionCode)
            }
            renderUpdatePill()
        }

        containerVoice = root.findViewById(R.id.container_voice)
        containerTyping = root.findViewById(R.id.container_typing)
        keyCanvasView = root.findViewById<VaaniFlowKeyCanvasView>(R.id.key_canvas_view).apply {
            listener = this@VoiceFlowImeService
        }

        modeChipContainer = root.findViewById(R.id.mode_chip_container)
        typingLangChipContainer = root.findViewById(R.id.typing_lang_chip_container)
        panelVoice = root.findViewById(R.id.panel_voice)
        panelMore = root.findViewById(R.id.panel_more)
        moreToneContainer = root.findViewById(R.id.more_tone_container)
        moreLanguagesContainer = root.findViewById(R.id.more_languages_container)

        voiceFontBar = root.findViewById(R.id.voice_font_bar)
        voiceFontContainer = root.findViewById(R.id.voice_font_container)
        typingFontBar = root.findViewById(R.id.typing_font_bar)
        typingFontContainer = root.findViewById(R.id.typing_font_container)
        btnVoiceFontToggle = root.findViewById(R.id.btn_voice_font_toggle)
        btnTypingFontToggle = root.findViewById(R.id.btn_typing_font_toggle)

        btnWhisperBoost = root.findViewById(R.id.btn_whisper_boost)
        ivWhisperIcon = root.findViewById(R.id.iv_whisper_icon)
        tvWhisperLabel = root.findViewById(R.id.tv_whisper_label)
        btnVoiceAutoToggle = root.findViewById(R.id.btn_voice_auto_toggle)
        btnTypingAutoToggle = root.findViewById(R.id.btn_typing_auto_toggle)
        btnVoicePaste = root.findViewById(R.id.btn_voice_paste)
        ivVoicePaste = root.findViewById(R.id.iv_voice_paste)
        tvVoicePaste = root.findViewById(R.id.tv_voice_paste)
        btnTypingPaste = root.findViewById(R.id.btn_typing_paste)
        ivTypingPaste = root.findViewById(R.id.iv_typing_paste)
        tvTypingPaste = root.findViewById(R.id.tv_typing_paste)
        btnTypingUndo = root.findViewById(R.id.btn_typing_undo)

        btnTypeTranslateToggle = root.findViewById(R.id.btn_type_translate_toggle)
        typeTranslateBar = root.findViewById(R.id.type_translate_bar)
        tvTypeTranslateBuffer = root.findViewById(R.id.tv_type_translate_buffer)
        pbTypeTranslate = root.findViewById(R.id.pb_type_translate)
        btnTypeTranslateSend = root.findViewById(R.id.btn_type_translate_send)

        clipTranslateCard = root.findViewById(R.id.clip_translate_card)
        tvClipTrTitle = root.findViewById(R.id.tv_clip_tr_title)
        tvClipTrBody = root.findViewById(R.id.tv_clip_tr_body)
        btnClipTrCopy = root.findViewById(R.id.btn_clip_tr_copy)

        btnLeftKeyboard = root.findViewById(R.id.btn_left_keyboard)
        tvTimer = root.findViewById(R.id.tv_timer)
        tvStatus = root.findViewById(R.id.tv_status)
        btnMic = root.findViewById(R.id.btn_mic)
        micHalo = root.findViewById(R.id.mic_halo)
        micProgress = root.findViewById(R.id.mic_progress)
        btnCancel = root.findViewById(R.id.btn_cancel)
        btnRetryLast = root.findViewById(R.id.btn_retry_last)

        btnLeftKeyboard?.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            switchKeyboardMode(KeyboardMode.TYPING, KeyPage.LETTERS)
        }
        root.findViewById<View>(R.id.btn_to_voice).setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            switchKeyboardMode(KeyboardMode.VOICE)
        }
        root.findViewById<View>(R.id.btn_typing_history).setOnClickListener {
            openCompanionTab(MainActivity.TAB_HISTORY)
        }
        root.findViewById<View>(R.id.btn_typing_switch_ime).setOnClickListener {
            showImePicker()
        }

        btnWhisperBoost?.setOnClickListener { handleWhisperBoostToggle(it) }
        btnVoiceAutoToggle?.setOnClickListener { handleAutoCorrectToggle(it) }
        btnTypingAutoToggle?.setOnClickListener { handleAutoCorrectToggle(it) }
        btnVoicePaste?.setOnClickListener { handlePasteTap(it) }
        btnTypingPaste?.setOnClickListener { handlePasteTap(it) }
        btnTypingUndo?.setOnClickListener { handleUndoAutoCorrection(it) }

        btnVoiceFontToggle?.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            toggleFontBar()
        }
        btnTypingFontToggle?.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            toggleFontBar()
        }

        btnTypeTranslateToggle?.setOnClickListener { handleTypeTranslateToggle(it) }
        root.findViewById<View>(R.id.btn_type_translate_clear).setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            typeTranslate.clear()
            renderTypeTranslateBar()
        }
        btnTypeTranslateSend?.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            submitTypeTranslate()
        }

        root.findViewById<View>(R.id.btn_voice_translate_clip).setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            switchKeyboardMode(KeyboardMode.TYPING)
            translateClipboardInline()
        }
        root.findViewById<View>(R.id.btn_typing_translate_clip).setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            translateClipboardInline()
        }
        btnClipTrCopy?.setOnClickListener {
            if (lastClipTranslation.isNotBlank()) {
                ClipboardHelper.copyText(this, lastClipTranslation, "VaaniFlow Translation")
                btnClipTrCopy?.text = "Copied!"
            }
        }
        root.findViewById<View>(R.id.btn_clip_tr_insert).setOnClickListener {
            if (lastClipTranslation.isNotBlank()) {
                val styled = UnicodeFontTransformer.transform(lastClipTranslation, prefs.getActiveFontStyle())
                currentInputConnection?.commitText(styled, 1)
                hideClipTranslateCard()
            }
        }
        root.findViewById<View>(R.id.btn_clip_tr_close).setOnClickListener {
            hideClipTranslateCard()
        }

        root.findViewById<View>(R.id.btn_more_done).setOnClickListener { toggleMorePanel(false) }
        root.findViewById<View>(R.id.btn_more_custom).setOnClickListener { openCustomLanguageSheet() }

        btnMic?.setOnClickListener { handleMicTap() }
        btnCancel?.setOnClickListener { VoiceRecordingService.cancel(this) }
        tvStatus?.setOnClickListener { handleStatusTap() }

        root.findViewById<View>(R.id.btn_switch_keyboard).setOnClickListener { showImePicker() }
        root.findViewById<View>(R.id.btn_history).setOnClickListener {
            openCompanionTab(MainActivity.TAB_HISTORY)
        }
        btnRetryLast?.setOnClickListener { retryLatestFailedOrPending() }

        root.findViewById<View>(R.id.btn_space).setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            currentInputConnection?.commitText(" ", 1)
        }
        attachVoiceBackspaceTouchListener(root.findViewById(R.id.btn_backspace))
        root.findViewById<View>(R.id.btn_enter).setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            performEnterAction()
        }

        applyStartupModeForEditor(currentInputEditorInfo)
        renderModeChips()
        renderMorePanelContent()
        renderFontBars()
        renderWhisperBoostPill()
        renderAutoCorrectPills()
        renderTypeTranslateBar()
        renderPasteButtons()
        renderUpdatePill()
        renderVoiceState(VoiceFlowController.uiState.value)
        syncKeyCanvas()
        applyKeyboardModeVisibility()

        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        VoiceFlowController.registerImeCommitter(imeCommitter)
        prefs.refreshSnapshot()
        try {
            clipboardManager?.addPrimaryClipChangedListener(clipChangedListener)
        } catch (_: Exception) {
        }
        clearUndoChip()
        hideClipTranslateCard()
        if (!restarting) {
            typeTranslate.setEnabled(false)
            typeTranslate.clear()
            applyStartupModeForEditor(info)
        } else if (isNumericEditor(info)) {
            keyboardState.switchToTyping()
            keyboardState.setPage(KeyPage.NUMPAD)
        }
        toggleMorePanel(false)
        renderModeChips()
        renderFontBars()
        renderAutoCorrectPills()
        renderTypeTranslateBar()
        renderPasteButtons()
        renderUpdatePill()
        applyKeyboardModeVisibility()
        syncKeyCanvas()
        rootView?.let { ViewCompat.requestApplyInsets(it) }
        startObservers()
    }

    override fun onWindowShown() {
        super.onWindowShown()
        rootView?.let { ViewCompat.requestApplyInsets(it) }
        renderPasteButtons()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        keyCanvasView?.releasePopups()
        mainHandler.removeCallbacks(backspaceRepeatRunnable)
        mainHandler.removeCallbacks(clearUndoRunnable)
        mainHandler.removeCallbacks(restoreVoiceStatusRunnable)
        try {
            clipboardManager?.removePrimaryClipChangedListener(clipChangedListener)
        } catch (_: Exception) {
        }
        VoiceFlowController.unregisterImeCommitter(imeCommitter)
        stopObservers()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        keyCanvasView?.releasePopups()
        typeTranslateJob?.cancel()
        clipTranslateJob?.cancel()
        translateScope.cancel()
        mainHandler.removeCallbacks(backspaceRepeatRunnable)
        mainHandler.removeCallbacks(clearUndoRunnable)
        mainHandler.removeCallbacks(restoreVoiceStatusRunnable)
        try {
            clipboardManager?.removePrimaryClipChangedListener(clipChangedListener)
        } catch (_: Exception) {
        }
        VoiceFlowController.unregisterImeCommitter(imeCommitter)
        stopObservers()
        super.onDestroy()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    private fun isNumericEditor(info: EditorInfo?): Boolean {
        if (info == null) return false
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        return cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE
    }

    private fun applyStartupModeForEditor(info: EditorInfo?) {
        keyboardState.resetToDefaultVoice()
        if (isNumericEditor(info)) {
            keyboardState.switchToTyping()
            keyboardState.setPage(KeyPage.NUMPAD)
            return
        }
        if (prefs.getDefaultKeyboardView() == KeyboardMode.TYPING) {
            keyboardState.switchToTyping()
            keyboardState.setPage(KeyPage.LETTERS)
            if (prefs.isAutoCorrectEnabled()) {
                val before = currentInputConnection?.getTextBeforeCursor(16, 0)
                if (AutoCorrectEngine.shouldAutoCapitalize(before)) {
                    keyboardState.applyAutoCapIfLowercase()
                }
            }
        }
    }

    private fun switchKeyboardMode(target: KeyboardMode, page: KeyPage? = null) {
        keyCanvasView?.releasePopups()
        mainHandler.removeCallbacks(backspaceRepeatRunnable)
        clearUndoChip()
        if (target == KeyboardMode.TYPING) {
            keyboardState.switchToTyping()
            if (page != null) {
                keyboardState.setPage(page)
            } else if (isNumericEditor(currentInputEditorInfo)) {
                keyboardState.setPage(KeyPage.NUMPAD)
            }
            if (keyboardState.keyPage == KeyPage.LETTERS && prefs.isAutoCorrectEnabled() && !typeTranslate.isEnabled) {
                val before = currentInputConnection?.getTextBeforeCursor(16, 0)
                if (AutoCorrectEngine.shouldAutoCapitalize(before)) {
                    keyboardState.applyAutoCapIfLowercase()
                }
            }
            syncKeyCanvas()
        } else {
            keyboardState.switchToVoice()
        }
        renderFontBars()
        applyKeyboardModeVisibility()
    }

    private fun applyKeyboardModeVisibility() {
        val isTyping = keyboardState.mode == KeyboardMode.TYPING
        containerVoice?.visibility = if (isTyping) View.GONE else View.VISIBLE
        containerTyping?.visibility = if (isTyping) View.VISIBLE else View.GONE
        rootView?.setBackgroundColor(
            ContextCompat.getColor(
                this,
                if (isTyping) R.color.vf_qwerty_bg else R.color.vf_bg_obsidian
            )
        )
    }

    private fun syncKeyCanvas() {
        keyCanvasView?.updateState(
            page = keyboardState.keyPage,
            shift = keyboardState.shiftState,
            enterIconResId = resolveEnterActionIcon(),
            spaceText = getString(R.string.kb_space)
        )
    }

    // ==================== Language Lock (Shared Across Voice & QWERTY) ====================

    private fun lockActiveLanguage(language: String) {
        prefs.setActiveLanguage(language)
        renderModeChips()
        renderTypeTranslateBar()
        renderVoiceState(VoiceFlowController.uiState.value)
    }

    // ==================== Aa Stylish Unicode Fonts ====================

    private fun toggleFontBar() {
        isFontBarOpen = !isFontBarOpen
        renderFontBars()
    }

    private fun renderFontBars() {
        val activeFont = prefs.getActiveFontStyle()
        val isStyled = activeFont != UnicodeFontStyle.NORMAL

        val toggleBg = if (isStyled || isFontBarOpen) R.drawable.bg_paste_ready else R.drawable.bg_whisper_off
        val toggleColor = ContextCompat.getColor(
            this,
            if (isStyled) R.color.vf_accent_cyan else R.color.vf_text_primary
        )
        btnVoiceFontToggle?.apply {
            text = if (isStyled) "Aa •" else "Aa"
            setBackgroundResource(toggleBg)
            setTextColor(toggleColor)
        }
        btnTypingFontToggle?.apply {
            text = if (isStyled) "Aa •" else "Aa"
            setBackgroundResource(toggleBg)
            setTextColor(toggleColor)
        }

        val showVoiceFonts = isFontBarOpen && keyboardState.mode == KeyboardMode.VOICE
        val showTypingFonts = isFontBarOpen && keyboardState.mode == KeyboardMode.TYPING
        voiceFontBar?.visibility = if (showVoiceFonts) View.VISIBLE else View.GONE
        typingFontBar?.visibility = if (showTypingFonts) View.VISIBLE else View.GONE

        populateFontContainer(voiceFontContainer, activeFont)
        populateFontContainer(typingFontContainer, activeFont)
    }

    private fun populateFontContainer(container: LinearLayout?, activeFont: UnicodeFontStyle) {
        if (container == null) return
        container.removeAllViews()
        UnicodeFontStyle.entries.forEach { style ->
            val selected = style == activeFont
            val chip = TextView(this).apply {
                text = style.previewLabel
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (selected) Color.WHITE else ContextCompat.getColor(context, R.color.vf_text_primary))
                setBackgroundResource(if (selected) R.drawable.bg_chip_selected else R.drawable.bg_chip_unselected)
                setPadding(dp(11), dp(4), dp(11), dp(4))
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    dp(26)
                ).apply { marginEnd = dp(5) }
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    prefs.setActiveFontStyle(style)
                    renderFontBars()
                }
            }
            container.addView(chip)
        }
    }

    // ==================== Type→Lang Mode (QWERTY) ====================

    private fun handleTypeTranslateToggle(anchor: View) {
        anchor.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        val enabled = typeTranslate.toggle()
        clearUndoChip()
        if (!enabled) {
            typeTranslate.clear()
        }
        renderTypeTranslateBar()
    }

    private fun renderTypeTranslateBar() {
        val enabled = typeTranslate.isEnabled
        val targetLang = prefs.getActiveLanguage()
        btnTypeTranslateToggle?.apply {
            text = if (enabled) "Type→$targetLang" else "Type→Lang"
            setBackgroundResource(if (enabled) R.drawable.bg_paste_ready else R.drawable.bg_whisper_off)
            setTextColor(
                ContextCompat.getColor(
                    context,
                    if (enabled) R.color.vf_accent_cyan else R.color.vf_text_secondary
                )
            )
        }

        typeTranslateBar?.visibility = if (enabled) View.VISIBLE else View.GONE
        tvTypeTranslateBuffer?.hint = "Type here → $targetLang"
        tvTypeTranslateBuffer?.text = typeTranslate.bufferText

        val busy = typeTranslate.isTranslating
        pbTypeTranslate?.visibility = if (busy) View.VISIBLE else View.GONE
        btnTypeTranslateSend?.visibility = if (busy) View.GONE else View.VISIBLE
    }

    private fun submitTypeTranslate() {
        val textToTranslate = typeTranslate.beginTranslation() ?: return
        val apiKey = prefs.getApiKey()
        if (apiKey.isBlank()) {
            typeTranslate.completeTranslationFailure()
            renderTypeTranslateBar()
            showEphemeralFeedback("Add Gemini API key in Settings")
            return
        }

        val targetLang = prefs.getActiveLanguage()
        val tone = prefs.getActiveTone()
        val model = prefs.getSelectedModel()
        val fontStyle = prefs.getActiveFontStyle()
        renderTypeTranslateBar()

        typeTranslateJob?.cancel()
        typeTranslateJob = translateScope.launch {
            try {
                val translated = withContext(Dispatchers.IO) {
                    geminiClient.translateText(
                        apiKey = apiKey,
                        model = model,
                        sourceText = textToTranslate,
                        targetLanguage = targetLang,
                        tone = tone
                    )
                }
                val finalOutput = UnicodeFontTransformer.transform(translated.trim(), fontStyle)
                if (finalOutput.isNotBlank()) {
                    currentInputConnection?.commitText(finalOutput, 1)
                }
                typeTranslate.completeTranslationSuccess()
                renderTypeTranslateBar()
            } catch (e: Exception) {
                typeTranslate.completeTranslationFailure()
                renderTypeTranslateBar()
                showEphemeralFeedback((e.message ?: "Translate failed").take(38))
            }
        }
    }

    // ==================== 1-Tap Clipboard Translate (🌐 Tr) ====================

    private fun translateClipboardInline() {
        val clipText = readClipboardText()
        if (clipText.isNullOrBlank()) {
            showEphemeralFeedback("Clipboard empty")
            return
        }
        val apiKey = prefs.getApiKey()
        if (apiKey.isBlank()) {
            showEphemeralFeedback("Add Gemini API key in Settings")
            return
        }

        val targetLang = prefs.getReadingLanguage()
        clipTranslateCard?.visibility = View.VISIBLE
        tvClipTrTitle?.text = "Clipboard → $targetLang"
        tvClipTrBody?.text = "Translating…"
        btnClipTrCopy?.text = "Copy"
        lastClipTranslation = ""

        clipTranslateJob?.cancel()
        clipTranslateJob = translateScope.launch {
            try {
                val translated = withContext(Dispatchers.IO) {
                    geminiClient.translateText(
                        apiKey = apiKey,
                        model = prefs.getSelectedModel(),
                        sourceText = clipText,
                        targetLanguage = targetLang
                    )
                }
                lastClipTranslation = translated.trim()
                tvClipTrBody?.text = lastClipTranslation.ifBlank { "(Empty translation)" }
            } catch (e: Exception) {
                tvClipTrBody?.text = e.message ?: "Translation failed."
            }
        }
    }

    private fun hideClipTranslateCard() {
        clipTranslateJob?.cancel()
        clipTranslateCard?.visibility = View.GONE
    }

    // ==================== VaaniFlowKeyListener (Multi-Touch Canvas) ====================

    override fun onCommitChar(rawKey: String, fromLongPress: Boolean) {
        clearUndoChip()
        val literal = if (fromLongPress) rawKey else keyboardState.resolveAndConsumeKeyText(rawKey)
        if (typeTranslate.isEnabled) {
            // Buffer raw text so Gemini receives clean plain input before applying Unicode fonts on commit.
            typeTranslate.append(literal)
            renderTypeTranslateBar()
        } else {
            val styled = UnicodeFontTransformer.transform(literal, prefs.getActiveFontStyle())
            currentInputConnection?.commitText(styled, 1)
        }
        syncKeyCanvas()
    }

    override fun onSpace() {
        if (typeTranslate.isEnabled) {
            if (prefs.isAutoCorrectEnabled()) {
                val correction = AutoCorrectEngine.findCorrection(typeTranslate.bufferText, " ")
                if (correction != null) {
                    typeTranslate.replaceTrailingWord(correction.originalWord.length, "${correction.correctedWord} ")
                    renderTypeTranslateBar()
                    return
                }
            }
            typeTranslate.append(" ")
            renderTypeTranslateBar()
            return
        }

        val ic = currentInputConnection ?: return
        if (!prefs.isAutoCorrectEnabled()) {
            ic.commitText(" ", 1)
            return
        }

        val before = ic.getTextBeforeCursor(40, 0)
        val correction = AutoCorrectEngine.findCorrection(before, " ")
        if (correction != null) {
            val fontStyle = prefs.getActiveFontStyle()
            val styledCorrected = UnicodeFontTransformer.transform(correction.correctedWord, fontStyle)
            ic.deleteSurroundingText(
                UnicodeFontTransformer.transform(correction.originalWord, fontStyle).length,
                0
            )
            ic.commitText("$styledCorrected ", 1)
            showUndoChip(correction)
        } else {
            clearUndoChip()
            ic.commitText(" ", 1)
        }

        val updatedBefore = ic.getTextBeforeCursor(16, 0)
        if (AutoCorrectEngine.shouldAutoCapitalize(updatedBefore)) {
            keyboardState.applyAutoCapIfLowercase()
            syncKeyCanvas()
        }
    }

    override fun onEnter() {
        clearUndoChip()
        if (typeTranslate.isEnabled) {
            submitTypeTranslate()
            return
        }
        performEnterAction()
        if (prefs.isAutoCorrectEnabled() && keyboardState.keyPage == KeyPage.LETTERS) {
            keyboardState.applyAutoCapIfLowercase()
            syncKeyCanvas()
        }
    }

    override fun onBackspace() {
        clearUndoChip()
        if (typeTranslate.isEnabled) {
            typeTranslate.backspace()
            renderTypeTranslateBar()
            return
        }
        performBackspace()
    }

    override fun onShiftTap() {
        clearUndoChip()
        keyboardState.onShiftTap(SystemClock.uptimeMillis())
        syncKeyCanvas()
    }

    override fun onSwitchPage(page: KeyPage) {
        clearUndoChip()
        keyboardState.setPage(page)
        syncKeyCanvas()
    }

    // ==================== 1-Tap Paste & Auto-Correct Toggle ====================

    private fun hasClipboardPlainText(): Boolean {
        val cm = clipboardManager ?: return false
        if (!cm.hasPrimaryClip()) return false
        val desc = cm.primaryClipDescription ?: return false
        return desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
            desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
    }

    private fun readClipboardText(): String? {
        return try {
            val clip = clipboardManager?.primaryClip
            if (clip != null && clip.itemCount > 0) {
                clip.getItemAt(0).coerceToText(this)?.toString()
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun renderPasteButtons() {
        val hasText = hasClipboardPlainText()
        val bgRes = if (hasText) R.drawable.bg_paste_ready else R.drawable.bg_whisper_off
        val tintColor = ContextCompat.getColor(
            this,
            if (hasText) R.color.vf_accent_cyan else R.color.vf_text_secondary
        )

        btnVoicePaste?.setBackgroundResource(bgRes)
        ivVoicePaste?.setColorFilter(tintColor)
        tvVoicePaste?.setTextColor(tintColor)

        btnTypingPaste?.setBackgroundResource(bgRes)
        ivTypingPaste?.setColorFilter(tintColor)
        tvTypingPaste?.setTextColor(tintColor)
    }

    private fun handlePasteTap(anchor: View) {
        anchor.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        val clipText = readClipboardText()
        if (clipText.isNullOrEmpty()) {
            showEphemeralFeedback("Clipboard empty")
            return
        }
        clearUndoChip()
        if (typeTranslate.isEnabled) {
            typeTranslate.append(clipText)
            renderTypeTranslateBar()
        } else {
            currentInputConnection?.commitText(clipText, 1)
        }
    }

    private fun showEphemeralFeedback(message: String) {
        if (keyboardState.mode == KeyboardMode.TYPING) {
            btnTypingUndo?.apply {
                text = message
                isClickable = false
                visibility = View.VISIBLE
            }
            mainHandler.removeCallbacks(clearUndoRunnable)
            mainHandler.postDelayed(clearUndoRunnable, 2200L)
        } else {
            tvStatus?.text = message
            tvStatus?.setTextColor(ContextCompat.getColor(this, R.color.vf_warning))
            mainHandler.removeCallbacks(restoreVoiceStatusRunnable)
            mainHandler.postDelayed(restoreVoiceStatusRunnable, 2200L)
        }
    }

    private fun handleAutoCorrectToggle(anchor: View) {
        anchor.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        val next = !prefs.isAutoCorrectEnabled()
        prefs.setAutoCorrectEnabled(next)
        clearUndoChip()
        if (next && keyboardState.mode == KeyboardMode.TYPING && keyboardState.keyPage == KeyPage.LETTERS && !typeTranslate.isEnabled) {
            val before = currentInputConnection?.getTextBeforeCursor(16, 0)
            if (AutoCorrectEngine.shouldAutoCapitalize(before)) {
                keyboardState.applyAutoCapIfLowercase()
                syncKeyCanvas()
            }
        }
        renderAutoCorrectPills()
    }

    private fun renderAutoCorrectPills() {
        val enabled = prefs.isAutoCorrectEnabled()
        val label = if (enabled) "Auto: ON" else "Auto: OFF"
        val bgRes = if (enabled) R.drawable.bg_auto_on else R.drawable.bg_whisper_off
        val textColor = ContextCompat.getColor(
            this,
            if (enabled) R.color.vf_success else R.color.vf_text_secondary
        )

        btnVoiceAutoToggle?.apply {
            text = label
            setBackgroundResource(bgRes)
            setTextColor(textColor)
        }
        btnTypingAutoToggle?.apply {
            text = label
            setBackgroundResource(bgRes)
            setTextColor(textColor)
        }
    }

    private fun showUndoChip(correction: AutoCorrectionResult) {
        pendingUndo = correction
        btnTypingUndo?.apply {
            text = "Undo \"${correction.originalWord}\""
            isClickable = true
            visibility = View.VISIBLE
        }
        mainHandler.removeCallbacks(clearUndoRunnable)
        mainHandler.postDelayed(clearUndoRunnable, UNDO_VISIBLE_MS)
    }

    private fun clearUndoChip() {
        pendingUndo = null
        mainHandler.removeCallbacks(clearUndoRunnable)
        btnTypingUndo?.visibility = View.GONE
    }

    private fun handleUndoAutoCorrection(anchor: View) {
        val undo = pendingUndo ?: return
        anchor.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        val ic = currentInputConnection
        if (ic != null) {
            val fontStyle = prefs.getActiveFontStyle()
            val styledCorrected = UnicodeFontTransformer.transform(undo.correctedWord, fontStyle)
            val styledOriginal = UnicodeFontTransformer.transform(undo.originalWord, fontStyle)
            ic.deleteSurroundingText(styledCorrected.length + undo.trailingDelimiter.length, 0)
            ic.commitText("$styledOriginal${undo.trailingDelimiter}", 1)
        }
        clearUndoChip()
    }

    private fun resolveEnterActionIcon(): Int {
        if (typeTranslate.isEnabled) return R.drawable.ic_kb_send
        val info = currentInputEditorInfo ?: return R.drawable.ic_kb_enter
        val noEnterAction = (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (noEnterAction) return R.drawable.ic_kb_enter
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> R.drawable.ic_kb_search
            EditorInfo.IME_ACTION_SEND -> R.drawable.ic_kb_send
            EditorInfo.IME_ACTION_DONE -> R.drawable.ic_kb_done
            else -> R.drawable.ic_kb_enter
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachVoiceBackspaceTouchListener(view: View) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    performBackspace()
                    mainHandler.removeCallbacks(backspaceRepeatRunnable)
                    mainHandler.postDelayed(backspaceRepeatRunnable, BACKSPACE_INITIAL_DELAY_MS)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    mainHandler.removeCallbacks(backspaceRepeatRunnable)
                    true
                }
                else -> false
            }
        }
    }

    // ==================== VOICE MODE & WHISPER BOOST ====================

    private fun handleWhisperBoostToggle(anchor: View) {
        if (VoiceFlowController.uiState.value is VoiceUiState.Recording) {
            return
        }
        anchor.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        val next = !prefs.isActiveWhisperBoostEnabled()
        prefs.setActiveWhisperBoostEnabled(next)
        renderWhisperBoostPill()
    }

    private fun renderWhisperBoostPill() {
        val enabled = prefs.isActiveWhisperBoostEnabled()
        btnWhisperBoost?.setBackgroundResource(
            if (enabled) R.drawable.bg_whisper_on else R.drawable.bg_whisper_off
        )
        ivWhisperIcon?.setColorFilter(
            ContextCompat.getColor(
                this,
                if (enabled) R.color.vf_accent_cyan else R.color.vf_text_secondary
            )
        )
        tvWhisperLabel?.text = if (enabled) "Whisper ON" else "Whisper"
        tvWhisperLabel?.setTextColor(
            ContextCompat.getColor(
                this,
                if (enabled) R.color.vf_accent_cyan else R.color.vf_text_secondary
            )
        )
    }

    private fun startObservers() {
        stopObservers()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        uiScope = scope
        observationJob = scope.launch {
            launch {
                VoiceFlowController.uiState.collectLatest { state ->
                    renderVoiceState(state)
                }
            }
            launch {
                prefs.settingsFlow.collectLatest {
                    renderModeChips()
                    renderMorePanelContent()
                    renderFontBars()
                    renderWhisperBoostPill()
                    renderAutoCorrectPills()
                    renderTypeTranslateBar()
                    renderUpdatePill()
                }
            }
            launch {
                dao.observeLatestRetryable().collectLatest { retryable ->
                    latestRetryable = retryable
                    updateRetryButtonHighlight(retryable != null)
                }
            }
        }
    }

    private fun stopObservers() {
        observationJob?.cancel()
        observationJob = null
        uiScope?.cancel()
        uiScope = null
    }

    private fun handleMicTap() {
        btnMic?.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        when (val state = VoiceFlowController.uiState.value) {
            is VoiceUiState.Recording -> {
                if (state.entryType == RecordingType.MEETING) {
                    openCompanionTab(MainActivity.TAB_MEETING)
                } else {
                    VoiceRecordingService.stop(this)
                }
            }
            is VoiceUiState.Converting -> {
                // Prevent overlapping double-stops while Gemini processes.
            }
            else -> {
                if (!PermissionHelper.hasRecordAudioPermission(this)) {
                    tvStatus?.text = getString(R.string.kb_status_no_mic)
                    tvStatus?.setTextColor(ContextCompat.getColor(this, R.color.vf_warning))
                    openCompanionTab(MainActivity.TAB_SETUP)
                    return
                }
                if (prefs.getApiKey().isBlank()) {
                    tvStatus?.text = getString(R.string.kb_status_no_key)
                    tvStatus?.setTextColor(ContextCompat.getColor(this, R.color.vf_warning))
                    openCompanionTab(MainActivity.TAB_SETTINGS)
                    return
                }
                toggleMorePanel(false)
                val lockedLanguage = prefs.getActiveLanguage()
                val lockedTone = prefs.getActiveTone()
                VoiceRecordingService.start(
                    context = this,
                    language = lockedLanguage,
                    tone = lockedTone,
                    whisperBoost = prefs.isActiveWhisperBoostEnabled(),
                    entryType = RecordingType.DICTATION
                )
            }
        }
    }

    private fun handleStatusTap() {
        val state = VoiceFlowController.uiState.value
        if (state is VoiceUiState.Recording && state.entryType == RecordingType.MEETING) {
            openCompanionTab(MainActivity.TAB_MEETING)
            return
        }
        if (state is VoiceUiState.Failed) {
            if (!PermissionHelper.hasRecordAudioPermission(this)) {
                openCompanionTab(MainActivity.TAB_SETUP)
            } else if (prefs.getApiKey().isBlank()) {
                openCompanionTab(MainActivity.TAB_SETTINGS)
            } else {
                val idToRetry = state.recordingId ?: latestRetryable?.id
                if (idToRetry != null) {
                    coordinator.startTranscriptionAsync(
                        recordingId = idToRetry,
                        deliverToIme = true,
                        updateKeyboardUi = true,
                        notifyWhenCopiedOutsideIme = true
                    )
                }
            }
        } else {
            toggleMorePanel(true)
        }
    }

    private fun retryLatestFailedOrPending() {
        val currentState = VoiceFlowController.uiState.value
        if (currentState is VoiceUiState.Recording || currentState is VoiceUiState.Converting) {
            return
        }
        val targetId = (currentState as? VoiceUiState.Failed)?.recordingId ?: latestRetryable?.id
        if (targetId != null) {
            coordinator.startTranscriptionAsync(
                recordingId = targetId,
                deliverToIme = true,
                updateKeyboardUi = true,
                notifyWhenCopiedOutsideIme = true
            )
        } else {
            showEphemeralFeedback("No failed recording to retry")
        }
    }

    private fun renderVoiceState(state: VoiceUiState) {
        val lang = prefs.getActiveLanguage()
        val tone = prefs.getActiveTone()
        when (state) {
            is VoiceUiState.Idle -> {
                btnMic?.setBackgroundResource(R.drawable.bg_mic_idle)
                btnMic?.setImageResource(R.drawable.ic_kb_mic)
                btnMic?.isEnabled = true
                btnWhisperBoost?.isEnabled = true
                btnWhisperBoost?.alpha = 1f
                micHalo?.setBackgroundResource(R.drawable.bg_mic_halo_idle)
                micHalo?.animate()?.scaleX(1f)?.scaleY(1f)?.alpha(1f)?.setDuration(180)?.start()
                micProgress?.visibility = View.GONE
                btnCancel?.visibility = View.GONE
                btnLeftKeyboard?.visibility = View.VISIBLE
                tvTimer?.text = "00:00"
                tvTimer?.setTextColor(ContextCompat.getColor(this, R.color.vf_text_secondary))
                tvStatus?.text = when {
                    !PermissionHelper.hasRecordAudioPermission(this) -> getString(R.string.kb_status_no_mic)
                    prefs.getApiKey().isBlank() -> getString(R.string.kb_status_no_key)
                    else -> "Locked: $lang • $tone • Auto-Detect"
                }
                tvStatus?.setTextColor(
                    ContextCompat.getColor(
                        this,
                        if (!PermissionHelper.hasRecordAudioPermission(this) || prefs.getApiKey().isBlank()) {
                            R.color.vf_warning
                        } else {
                            R.color.vf_text_secondary
                        }
                    )
                )
            }

            is VoiceUiState.Recording -> {
                val isMeeting = state.entryType == RecordingType.MEETING
                btnMic?.setBackgroundResource(R.drawable.bg_mic_recording)
                btnMic?.setImageResource(if (isMeeting) R.drawable.ic_kb_history else R.drawable.ic_kb_stop)
                btnMic?.isEnabled = true
                btnWhisperBoost?.isEnabled = false
                btnWhisperBoost?.alpha = 0.75f
                micHalo?.setBackgroundResource(R.drawable.bg_mic_halo_recording)
                val pulseScale = if (state.isPaused) 1.0f else 1.04f + (state.amplitude * 0.34f)
                micHalo?.animate()?.scaleX(pulseScale)?.scaleY(pulseScale)?.alpha(1f)?.setDuration(140)?.start()
                micProgress?.visibility = View.GONE
                if (isMeeting) {
                    btnCancel?.visibility = View.GONE
                    btnLeftKeyboard?.visibility = View.VISIBLE
                    tvStatus?.text = if (state.isPaused) {
                        "Meeting paused — tap to open"
                    } else {
                        "Meeting recording — tap to open"
                    }
                } else {
                    btnLeftKeyboard?.visibility = View.GONE
                    btnCancel?.visibility = View.VISIBLE
                    tvStatus?.text = "Recording → ${state.targetLanguage} (${state.tone})"
                }
                tvTimer?.text = FormatUtils.formatDuration(state.elapsedMs)
                tvTimer?.setTextColor(ContextCompat.getColor(this, R.color.vf_recording_red))
                tvStatus?.setTextColor(Color.parseColor("#FDA4AF"))
            }

            is VoiceUiState.Converting -> {
                btnMic?.setBackgroundResource(R.drawable.bg_mic_idle)
                btnMic?.setImageResource(R.drawable.ic_kb_mic)
                btnMic?.isEnabled = false
                btnWhisperBoost?.isEnabled = true
                btnWhisperBoost?.alpha = 1f
                micHalo?.setBackgroundResource(R.drawable.bg_mic_halo_idle)
                micHalo?.animate()?.scaleX(1f)?.scaleY(1f)?.alpha(0.5f)?.setDuration(180)?.start()
                micProgress?.visibility = View.VISIBLE
                btnCancel?.visibility = View.GONE
                btnLeftKeyboard?.visibility = View.VISIBLE
                tvTimer?.setTextColor(ContextCompat.getColor(this, R.color.vf_accent_cyan))
                tvStatus?.text = "${getString(R.string.kb_status_converting)} → ${state.targetLanguage}"
                tvStatus?.setTextColor(ContextCompat.getColor(this, R.color.vf_accent_cyan))
            }

            is VoiceUiState.Success -> {
                btnMic?.setBackgroundResource(R.drawable.bg_mic_idle)
                btnMic?.setImageResource(R.drawable.ic_kb_mic)
                btnMic?.isEnabled = true
                btnWhisperBoost?.isEnabled = true
                btnWhisperBoost?.alpha = 1f
                micHalo?.setBackgroundResource(R.drawable.bg_mic_halo_idle)
                micHalo?.animate()?.scaleX(1f)?.scaleY(1f)?.alpha(1f)?.setDuration(180)?.start()
                micProgress?.visibility = View.GONE
                btnCancel?.visibility = View.GONE
                btnLeftKeyboard?.visibility = View.VISIBLE
                tvTimer?.text = "00:00"
                tvTimer?.setTextColor(ContextCompat.getColor(this, R.color.vf_success))
                tvStatus?.text = "✓ ${state.message}"
                tvStatus?.setTextColor(ContextCompat.getColor(this, R.color.vf_success))
            }

            is VoiceUiState.Failed -> {
                btnMic?.setBackgroundResource(R.drawable.bg_mic_idle)
                btnMic?.setImageResource(R.drawable.ic_kb_mic)
                btnMic?.isEnabled = true
                btnWhisperBoost?.isEnabled = true
                btnWhisperBoost?.alpha = 1f
                micHalo?.setBackgroundResource(R.drawable.bg_mic_halo_idle)
                micHalo?.animate()?.scaleX(1f)?.scaleY(1f)?.alpha(1f)?.setDuration(180)?.start()
                micProgress?.visibility = View.GONE
                btnCancel?.visibility = View.GONE
                btnLeftKeyboard?.visibility = View.VISIBLE
                tvTimer?.setTextColor(ContextCompat.getColor(this, R.color.vf_warning))
                tvStatus?.text = "${getString(R.string.kb_status_failed)} • ${state.message.take(42)}"
                tvStatus?.setTextColor(ContextCompat.getColor(this, R.color.vf_warning))
            }

            is VoiceUiState.Cancelled -> {
                btnMic?.setBackgroundResource(R.drawable.bg_mic_idle)
                btnMic?.setImageResource(R.drawable.ic_kb_mic)
                btnMic?.isEnabled = true
                btnWhisperBoost?.isEnabled = true
                btnWhisperBoost?.alpha = 1f
                micHalo?.animate()?.scaleX(1f)?.scaleY(1f)?.alpha(1f)?.setDuration(150)?.start()
                micProgress?.visibility = View.GONE
                btnCancel?.visibility = View.GONE
                btnLeftKeyboard?.visibility = View.VISIBLE
                tvTimer?.text = "00:00"
                tvStatus?.text = getString(R.string.kb_status_cancelled)
                tvStatus?.setTextColor(ContextCompat.getColor(this, R.color.vf_text_secondary))
            }
        }
    }

    private fun updateRetryButtonHighlight(hasRetryable: Boolean) {
        btnRetryLast?.setBackgroundResource(
            if (hasRetryable) R.drawable.bg_key_retry_alert else R.drawable.bg_key_utility
        )
        btnRetryLast?.setColorFilter(
            ContextCompat.getColor(
                this,
                if (hasRetryable) R.color.vf_warning else R.color.vf_text_primary
            )
        )
    }

    private fun renderModeChips() {
        val activeLang = prefs.getActiveLanguage()
        val moreIsSelected = !OutputModes.isPrimaryChip(activeLang)
        val moreLabel = if (moreIsSelected) {
            "🌐 ${OutputModes.displayChipLabel(activeLang)}"
        } else {
            "🌐 ${getString(R.string.kb_more)}"
        }

        // Voice Mode chips
        modeChipContainer?.let { container ->
            container.removeAllViews()
            OutputModes.PRIMARY_CHIPS.forEach { option ->
                val selected = option.id.equals(activeLang, ignoreCase = true)
                container.addView(
                    createChipView(option.chipLabel, selected, heightDp = 34, textSizeSp = 12.5f) {
                        lockActiveLanguage(option.id)
                        toggleMorePanel(false)
                    }
                )
            }
            container.addView(
                createChipView(moreLabel, moreIsSelected, heightDp = 34, textSizeSp = 12.5f) {
                    toggleMorePanel(!isMorePanelOpen)
                }
            )
        }

        // QWERTY Mode chips (compact 1-tap target language lock)
        typingLangChipContainer?.let { container ->
            container.removeAllViews()
            OutputModes.PRIMARY_CHIPS.forEach { option ->
                val selected = option.id.equals(activeLang, ignoreCase = true)
                container.addView(
                    createChipView(option.chipLabel, selected, heightDp = 24, textSizeSp = 10.5f) {
                        lockActiveLanguage(option.id)
                    }
                )
            }
            container.addView(
                createChipView(moreLabel, moreIsSelected, heightDp = 24, textSizeSp = 10.5f) {
                    switchKeyboardMode(KeyboardMode.VOICE)
                    toggleMorePanel(true)
                }
            )
        }
    }

    private fun renderMorePanelContent() {
        val toneRow = moreToneContainer ?: return
        val langList = moreLanguagesContainer ?: return
        toneRow.removeAllViews()
        langList.removeAllViews()

        val activeTone = prefs.getActiveTone()
        OutputTone.entries.forEach { tone ->
            val selected = tone.key.equals(activeTone, ignoreCase = true)
            toneRow.addView(
                createCompactPill(tone.label, selected) {
                    prefs.setActiveTone(tone.key)
                    renderVoiceState(VoiceFlowController.uiState.value)
                }
            )
        }

        val activeLang = prefs.getActiveLanguage()
        val customLangs = prefs.getRecentCustomLanguages()
        val allLanguages = buildList {
            customLangs.forEach { add(it) }
            OutputModes.MORE_LANGUAGES.forEach { add(it.id) }
        }.distinctBy { it.lowercase() }

        allLanguages.chunked(3).forEach { rowItems ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
            }

            rowItems.forEach { lang ->
                val selected = lang.equals(activeLang, ignoreCase = true)
                val pill = createCompactPill(lang, selected) {
                    lockActiveLanguage(lang)
                    toggleMorePanel(false)
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply {
                        marginEnd = dp(5)
                    }
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                row.addView(pill)
            }

            repeat(3 - rowItems.size) {
                row.addView(
                    View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply {
                            marginEnd = dp(5)
                        }
                    }
                )
            }

            langList.addView(row)
        }
    }

    private fun toggleMorePanel(show: Boolean) {
        isMorePanelOpen = show
        panelMore?.visibility = if (show) View.VISIBLE else View.GONE
        panelVoice?.visibility = if (show) View.INVISIBLE else View.VISIBLE
        if (show) {
            isFontBarOpen = false
            voiceFontBar?.visibility = View.GONE
            renderMorePanelContent()
        }
    }

    private fun createChipView(
        text: String,
        selected: Boolean,
        heightDp: Int,
        textSizeSp: Float,
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
            setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(
                if (selected) Color.WHITE else ContextCompat.getColor(context, R.color.vf_text_primary)
            )
            setBackgroundResource(if (selected) R.drawable.bg_chip_selected else R.drawable.bg_chip_unselected)
            val padX = if (heightDp >= 30) 14 else 10
            val padY = if (heightDp >= 30) 6 else 2
            setPadding(dp(padX), dp(padY), dp(padX), dp(padY))
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(heightDp)
            ).apply {
                marginEnd = dp(5)
            }
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
        }
    }

    private fun createCompactPill(text: String, selected: Boolean, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(
                if (selected) Color.WHITE else ContextCompat.getColor(context, R.color.vf_text_primary)
            )
            setBackgroundResource(if (selected) R.drawable.bg_chip_selected else R.drawable.bg_chip_unselected)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(30)
            ).apply {
                marginEnd = dp(5)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun performBackspace() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            val deleted = ic.deleteSurroundingText(1, 0)
            if (!deleted) {
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
            }
        }
    }

    private fun performEnterAction() {
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo
        if (info != null) {
            val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
            val noEnterAction = (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
            if (!noEnterAction && action in listOf(
                    EditorInfo.IME_ACTION_GO,
                    EditorInfo.IME_ACTION_SEARCH,
                    EditorInfo.IME_ACTION_SEND,
                    EditorInfo.IME_ACTION_NEXT,
                    EditorInfo.IME_ACTION_DONE
                )
            ) {
                ic.performEditorAction(action)
                return
            }
        }
        ic.commitText("\n", 1)
    }

    private fun showImePicker() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showInputMethodPicker()
    }

    private fun renderUpdatePill() {
        val info = prefs.getAvailableUpdate()
        val show = info != null && UpdatePolicy.shouldShowKeyboardPill(
            remoteVersionCode = info.versionCode,
            currentVersionCode = BuildConfig.VERSION_CODE,
            dismissedVersionCode = prefs.getDismissedUpdateVersionCode()
        )
        if (show && info != null) {
            tvUpdatePillLabel?.text = "⬆ Update v${info.versionName}"
            updatePill?.visibility = View.VISIBLE
        } else {
            updatePill?.visibility = View.GONE
        }
    }

    private fun openUpdateDialog() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_UPDATE_DIALOG, true)
        }
        startActivity(intent)
    }

    private fun openCompanionTab(tab: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_TAB, tab)
        }
        startActivity(intent)
    }

    private fun openCustomLanguageSheet() {
        val intent = Intent(this, CustomLanguageActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(intent)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()

    companion object {
        private const val BACKSPACE_INITIAL_DELAY_MS = 380L
        private const val BACKSPACE_REPEAT_MS = 52L
        private const val UNDO_VISIBLE_MS = 6_000L
    }
}
