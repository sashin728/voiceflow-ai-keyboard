package com.voiceflow.keyboard.ime

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import android.widget.PopupWindow
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.voiceflow.keyboard.R
import com.voiceflow.keyboard.data.db.RecordingEntity
import com.voiceflow.keyboard.data.db.VoiceFlowDatabase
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
import com.voiceflow.keyboard.util.FormatUtils
import com.voiceflow.keyboard.util.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class VoiceFlowImeService : InputMethodService() {

    private lateinit var prefs: AppPreferences
    private lateinit var coordinator: TranscriptionCoordinator
    private val dao by lazy { VoiceFlowDatabase.getInstance(this).recordingDao() }
    private val keyboardState = KeyboardStateController()

    private var uiScope: CoroutineScope? = null
    private var observationJob: Job? = null

    private var rootView: View? = null
    private var containerVoice: View? = null
    private var containerTyping: View? = null
    private var qwertyRowsContainer: LinearLayout? = null
    private var tvTypingModePill: TextView? = null

    private var modeChipContainer: LinearLayout? = null
    private var panelVoice: View? = null
    private var panelMore: View? = null
    private var moreToneContainer: LinearLayout? = null
    private var moreLanguagesContainer: LinearLayout? = null
    private var tvAutoDetectBadge: TextView? = null
    private var btnWhisperBoost: View? = null
    private var ivWhisperIcon: ImageView? = null
    private var tvWhisperLabel: TextView? = null
    private var btnLeftKeyboard: View? = null
    private var tvTimer: TextView? = null
    private var tvStatus: TextView? = null
    private var btnMic: ImageButton? = null
    private var micHalo: View? = null
    private var micProgress: ProgressBar? = null
    private var btnCancel: View? = null
    private var btnRetryLast: ImageButton? = null

    private var keyPreviewPopup: PopupWindow? = null
    private var keyPreviewText: TextView? = null

    private var isMorePanelOpen = false
    private var latestRetryable: RecordingEntity? = null

    private val repeatHandler = Handler(Looper.getMainLooper())
    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            performBackspace()
            repeatHandler.postDelayed(this, BACKSPACE_REPEAT_MS)
        }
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

        containerVoice = root.findViewById(R.id.container_voice)
        containerTyping = root.findViewById(R.id.container_typing)
        qwertyRowsContainer = root.findViewById(R.id.qwerty_rows_container)
        tvTypingModePill = root.findViewById(R.id.tv_typing_mode_pill)

        modeChipContainer = root.findViewById(R.id.mode_chip_container)
        panelVoice = root.findViewById(R.id.panel_voice)
        panelMore = root.findViewById(R.id.panel_more)
        moreToneContainer = root.findViewById(R.id.more_tone_container)
        moreLanguagesContainer = root.findViewById(R.id.more_languages_container)
        tvAutoDetectBadge = root.findViewById(R.id.tv_auto_detect_badge)
        btnWhisperBoost = root.findViewById(R.id.btn_whisper_boost)
        ivWhisperIcon = root.findViewById(R.id.iv_whisper_icon)
        tvWhisperLabel = root.findViewById(R.id.tv_whisper_label)
        btnLeftKeyboard = root.findViewById(R.id.btn_left_keyboard)
        tvTimer = root.findViewById(R.id.tv_timer)
        tvStatus = root.findViewById(R.id.tv_status)
        btnMic = root.findViewById(R.id.btn_mic)
        micHalo = root.findViewById(R.id.mic_halo)
        micProgress = root.findViewById(R.id.mic_progress)
        btnCancel = root.findViewById(R.id.btn_cancel)
        btnRetryLast = root.findViewById(R.id.btn_retry_last)

        initKeyPreviewPopup()

        // Left-side keyboard icon switches directly to built-in QWERTY keyboard.
        btnLeftKeyboard?.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            switchKeyboardMode(KeyboardMode.TYPING)
        }
        root.findViewById<View>(R.id.btn_to_voice).setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            switchKeyboardMode(KeyboardMode.VOICE)
        }
        tvTypingModePill?.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            switchKeyboardMode(KeyboardMode.VOICE)
        }
        root.findViewById<View>(R.id.btn_typing_history).setOnClickListener {
            openCompanionTab(MainActivity.TAB_HISTORY)
        }
        root.findViewById<View>(R.id.btn_typing_switch_ime).setOnClickListener {
            showImePicker()
        }

        tvAutoDetectBadge?.setOnClickListener { toggleMorePanel(true) }
        btnWhisperBoost?.setOnClickListener { handleWhisperBoostToggle(it) }
        root.findViewById<View>(R.id.btn_more_done).setOnClickListener { toggleMorePanel(false) }
        root.findViewById<View>(R.id.btn_more_custom).setOnClickListener { openCustomLanguageSheet() }

        btnMic?.setOnClickListener { handleMicTap() }
        btnCancel?.setOnClickListener { VoiceRecordingService.cancel(this) }
        tvStatus?.setOnClickListener { handleStatusTap() }

        root.findViewById<View>(R.id.btn_switch_keyboard).setOnClickListener {
            showImePicker()
        }
        root.findViewById<View>(R.id.btn_history).setOnClickListener {
            openCompanionTab(MainActivity.TAB_HISTORY)
        }
        btnRetryLast?.setOnClickListener {
            retryLatestFailedOrPending()
        }

        root.findViewById<View>(R.id.btn_space).setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            commitVerbatimText(" ")
        }
        attachBackspaceTouchListener(root.findViewById(R.id.btn_backspace))
        root.findViewById<View>(R.id.btn_enter).setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            performEnterAction()
        }

        applyStartupKeyboardMode()
        renderModeChips()
        renderMorePanelContent()
        renderWhisperBoostPill()
        renderVoiceState(VoiceFlowController.uiState.value)
        renderTypingKeyboard()
        applyKeyboardModeVisibility()

        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        VoiceFlowController.registerImeCommitter(imeCommitter)
        prefs.refreshSnapshot()
        if (!restarting) {
            applyStartupKeyboardMode()
        }
        toggleMorePanel(false)
        applyKeyboardModeVisibility()
        renderTypingKeyboard()
        startObservers()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        dismissKeyPreview()
        VoiceFlowController.unregisterImeCommitter(imeCommitter)
        repeatHandler.removeCallbacks(backspaceRepeatRunnable)
        stopObservers()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        dismissKeyPreview()
        keyPreviewPopup = null
        keyPreviewText = null
        VoiceFlowController.unregisterImeCommitter(imeCommitter)
        repeatHandler.removeCallbacks(backspaceRepeatRunnable)
        stopObservers()
        super.onDestroy()
    }

    private fun applyStartupKeyboardMode() {
        keyboardState.resetToDefaultVoice()
        if (prefs.getDefaultKeyboardView() == KeyboardMode.TYPING) {
            keyboardState.switchToTyping()
        }
    }

    private fun switchKeyboardMode(target: KeyboardMode) {
        dismissKeyPreview()
        repeatHandler.removeCallbacks(backspaceRepeatRunnable)
        if (target == KeyboardMode.TYPING) {
            keyboardState.switchToTyping()
            renderTypingKeyboard()
        } else {
            keyboardState.switchToVoice()
        }
        applyKeyboardModeVisibility()
    }

    private fun applyKeyboardModeVisibility() {
        val isTyping = keyboardState.mode == KeyboardMode.TYPING
        containerVoice?.visibility = if (isTyping) View.GONE else View.VISIBLE
        containerTyping?.visibility = if (isTyping) View.VISIBLE else View.GONE
        renderTypingModePill()
    }

    private fun renderTypingModePill() {
        val lang = prefs.getActiveLanguage()
        tvTypingModePill?.text = "$lang  •  No Auto-Correct"
    }

    // ==================== QWERTY TYPING KEYBOARD (STRICT NO AUTO-CORRECT) ====================

    private fun commitVerbatimText(text: String) {
        currentInputConnection?.commitText(text, 1)
    }

    private fun initKeyPreviewPopup() {
        val bubble = TextView(this).apply {
            setBackgroundResource(R.drawable.bg_key_preview)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minWidth = dp(46)
            minHeight = dp(52)
            setPadding(dp(8), dp(4), dp(8), dp(6))
            elevation = dp(8).toFloat()
        }
        keyPreviewText = bubble
        keyPreviewPopup = PopupWindow(bubble, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            isTouchable = false
            isFocusable = false
            isClippingEnabled = false
            setBackgroundDrawable(null)
        }
    }

    private fun showKeyPreview(anchor: View, label: String) {
        val popup = keyPreviewPopup ?: return
        val preview = keyPreviewText ?: return
        val parent = rootView ?: return
        if (!anchor.isAttachedToWindow || label.length > 2) return

        preview.text = label
        preview.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val loc = IntArray(2)
        anchor.getLocationInWindow(loc)
        val popupWidth = maxOf(preview.measuredWidth, dp(46))
        val popupHeight = maxOf(preview.measuredHeight, dp(52))
        val x = loc[0] + (anchor.width - popupWidth) / 2
        val y = loc[1] - popupHeight - dp(8)

        try {
            if (popup.isShowing) {
                popup.update(x, y, popupWidth, popupHeight)
            } else {
                popup.width = popupWidth
                popup.height = popupHeight
                popup.showAtLocation(parent, Gravity.NO_GRAVITY, x, y)
            }
        } catch (_: Exception) {
        }
    }

    private fun dismissKeyPreview() {
        try {
            if (keyPreviewPopup?.isShowing == true) {
                keyPreviewPopup?.dismiss()
            }
        } catch (_: Exception) {
        }
    }

    private fun renderTypingKeyboard() {
        val container = qwertyRowsContainer ?: return
        container.removeAllViews()
        renderTypingModePill()

        when (keyboardState.keyPage) {
            KeyPage.LETTERS -> {
                container.addView(buildCharRow(KeyboardStateController.NUMBER_ROW, heightDp = 38, textSizeSp = 15f, horizontalInsetDp = 0))
                container.addView(buildCharRow(KeyboardStateController.LETTER_ROW_1, heightDp = 45, textSizeSp = 19f, horizontalInsetDp = 0))
                container.addView(buildCharRow(KeyboardStateController.LETTER_ROW_2, heightDp = 45, textSizeSp = 19f, horizontalInsetDp = 16))
                container.addView(buildRowWithModifiers(KeyboardStateController.LETTER_ROW_3, isLettersPage = true))
                container.addView(buildBottomTypingRow(leftLabel = "?123", commaKey = ",", periodKey = "."))
            }
            KeyPage.SYMBOLS_1 -> {
                container.addView(buildCharRow(KeyboardStateController.SYM1_ROW_1, heightDp = 38, textSizeSp = 15f, horizontalInsetDp = 0))
                container.addView(buildCharRow(KeyboardStateController.SYM1_ROW_2, heightDp = 45, textSizeSp = 17f, horizontalInsetDp = 0))
                container.addView(buildRowWithModifiers(KeyboardStateController.SYM1_ROW_3, isLettersPage = false))
                container.addView(buildBottomTypingRow(leftLabel = "ABC", commaKey = ",", periodKey = "."))
            }
            KeyPage.SYMBOLS_2 -> {
                container.addView(buildCharRow(KeyboardStateController.SYM2_ROW_1, heightDp = 38, textSizeSp = 16f, horizontalInsetDp = 0))
                container.addView(buildCharRow(KeyboardStateController.SYM2_ROW_2, heightDp = 45, textSizeSp = 17f, horizontalInsetDp = 0))
                container.addView(buildRowWithModifiers(KeyboardStateController.SYM2_ROW_3, isLettersPage = false))
                container.addView(buildBottomTypingRow(leftLabel = "ABC", commaKey = "<", periodKey = ">"))
            }
        }
    }

    private fun buildCharRow(
        keys: List<String>,
        heightDp: Int,
        textSizeSp: Float,
        horizontalInsetDp: Int
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(horizontalInsetDp), 0, dp(horizontalInsetDp), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(heightDp)
            ).apply {
                bottomMargin = dp(5)
            }
        }
        keys.forEach { rawKey ->
            row.addView(createCharKeyView(rawKey, textSizeSp, weight = 1f))
        }
        return row
    }

    private fun buildRowWithModifiers(keys: List<String>, isLettersPage: Boolean): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(45)
            ).apply {
                bottomMargin = dp(5)
            }
        }

        val leftModifier: View = if (isLettersPage) {
            ImageButton(this).apply {
                val shiftState = keyboardState.shiftState
                setBackgroundResource(
                    when (shiftState) {
                        ShiftState.CAPS_LOCK -> R.drawable.bg_qwerty_key_caps_lock
                        ShiftState.SHIFT_ONCE -> R.drawable.bg_qwerty_key_shift_active
                        ShiftState.LOWERCASE -> R.drawable.bg_qwerty_key_special
                    }
                )
                setImageResource(
                    when (shiftState) {
                        ShiftState.CAPS_LOCK -> R.drawable.ic_kb_capslock
                        ShiftState.SHIFT_ONCE -> R.drawable.ic_kb_shift_filled
                        ShiftState.LOWERCASE -> R.drawable.ic_kb_shift
                    }
                )
                contentDescription = "Shift"
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(dp(10), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.45f).apply {
                    marginStart = dp(2)
                    marginEnd = dp(3)
                }
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    keyboardState.onShiftTap(SystemClock.uptimeMillis())
                    renderTypingKeyboard()
                }
            }
        } else {
            TextView(this).apply {
                text = if (keyboardState.keyPage == KeyPage.SYMBOLS_1) "=\\<" else "?123"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.vf_text_primary))
                setBackgroundResource(R.drawable.bg_qwerty_key_special)
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.45f).apply {
                    marginStart = dp(2)
                    marginEnd = dp(3)
                }
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    keyboardState.onShiftTap(SystemClock.uptimeMillis())
                    renderTypingKeyboard()
                }
            }
        }
        row.addView(leftModifier)

        keys.forEach { rawKey ->
            val sizeSp = if (isLettersPage) 19f else 18f
            row.addView(createCharKeyView(rawKey, sizeSp, weight = 1f))
        }

        val backspaceBtn = ImageButton(this).apply {
            setBackgroundResource(R.drawable.bg_qwerty_key_special)
            setImageResource(R.drawable.ic_kb_backspace)
            contentDescription = "Backspace"
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.45f).apply {
                marginStart = dp(3)
                marginEnd = dp(2)
            }
        }
        attachBackspaceTouchListener(backspaceBtn)
        row.addView(backspaceBtn)

        return row
    }

    private fun buildBottomTypingRow(
        leftLabel: String,
        commaKey: String,
        periodKey: String
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(46)
            )
        }

        val pageToggle = TextView(this).apply {
            text = leftLabel
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.vf_text_primary))
            setBackgroundResource(R.drawable.bg_qwerty_key_special)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.45f).apply {
                marginStart = dp(2)
                marginEnd = dp(2)
            }
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                if (keyboardState.keyPage == KeyPage.LETTERS) {
                    keyboardState.setPage(KeyPage.SYMBOLS_1)
                } else {
                    keyboardState.setPage(KeyPage.LETTERS)
                }
                renderTypingKeyboard()
            }
        }
        row.addView(pageToggle)

        row.addView(createCharKeyView(commaKey, 18f, weight = 0.95f))

        val spaceBar = TextView(this).apply {
            text = getString(R.string.kb_space)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.vf_text_secondary))
            setBackgroundResource(R.drawable.bg_qwerty_key)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 4.3f).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
            }
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                commitVerbatimText(" ")
            }
        }
        row.addView(spaceBar)

        row.addView(createCharKeyView(periodKey, 18f, weight = 0.95f))

        val enterBtn = ImageButton(this).apply {
            setBackgroundResource(R.drawable.bg_key_enter)
            setImageResource(resolveEnterActionIcon())
            contentDescription = "Enter"
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(11), dp(11), dp(11), dp(11))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.45f).apply {
                marginStart = dp(2)
                marginEnd = dp(2)
            }
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                performEnterAction()
            }
        }
        row.addView(enterBtn)

        return row
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createCharKeyView(rawKey: String, textSizeSp: Float, weight: Float): TextView {
        val displayLabel = keyboardState.displayLabelForKey(rawKey)
        return TextView(this).apply {
            text = displayLabel
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
            setTextColor(ContextCompat.getColor(context, R.color.vf_text_primary))
            setBackgroundResource(R.drawable.bg_qwerty_key)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = false
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight).apply {
                marginStart = dp(2)
                marginEnd = dp(2)
            }
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        view.isPressed = true
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        showKeyPreview(view, keyboardState.displayLabelForKey(rawKey))
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        dismissKeyPreview()
                        view.isPressed = false
                        val prevShift = keyboardState.shiftState
                        val literal = keyboardState.resolveAndConsumeKeyText(rawKey)
                        commitVerbatimText(literal)
                        if (prevShift != keyboardState.shiftState) {
                            renderTypingKeyboard()
                        }
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        dismissKeyPreview()
                        view.isPressed = false
                        true
                    }
                    else -> false
                }
            }
        }
    }

    private fun resolveEnterActionIcon(): Int {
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
    private fun attachBackspaceTouchListener(view: View) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    performBackspace()
                    repeatHandler.removeCallbacks(backspaceRepeatRunnable)
                    repeatHandler.postDelayed(backspaceRepeatRunnable, BACKSPACE_INITIAL_DELAY_MS)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    repeatHandler.removeCallbacks(backspaceRepeatRunnable)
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
        tvWhisperLabel?.text = if (enabled) "Whisper ON" else "Whisper Boost"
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
                    renderAutoDetectBadge()
                    renderWhisperBoostPill()
                    renderTypingModePill()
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
                VoiceRecordingService.start(
                    context = this,
                    language = prefs.getActiveLanguage(),
                    tone = prefs.getActiveTone(),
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
            tvStatus?.text = "No failed recording to retry"
            tvStatus?.setTextColor(ContextCompat.getColor(this, R.color.vf_text_secondary))
        }
    }

    private fun renderVoiceState(state: VoiceUiState) {
        renderAutoDetectBadge()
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
                    else -> getString(R.string.kb_status_ready)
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
                    tvStatus?.text = "${getString(R.string.kb_status_recording)}  Tap stop when done"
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
                tvStatus?.text = "${getString(R.string.kb_status_converting)} (${state.targetLanguage})"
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

    private fun renderAutoDetectBadge() {
        val lang = prefs.getActiveLanguage()
        val tone = prefs.getActiveTone()
        tvAutoDetectBadge?.text = "Auto-Detect • $lang • $tone"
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
        val container = modeChipContainer ?: return
        container.removeAllViews()

        val activeLang = prefs.getActiveLanguage()
        val moreIsSelected = !OutputModes.isPrimaryChip(activeLang)

        OutputModes.PRIMARY_CHIPS.forEach { option ->
            val selected = option.id.equals(activeLang, ignoreCase = true)
            val chip = createChipView(option.chipLabel, selected) {
                prefs.setActiveLanguage(option.id)
                toggleMorePanel(false)
            }
            container.addView(chip)
        }

        val moreLabel = if (moreIsSelected) {
            "🌐 ${OutputModes.displayChipLabel(activeLang)}"
        } else {
            "🌐 ${getString(R.string.kb_more)}"
        }
        val moreChip = createChipView(moreLabel, moreIsSelected) {
            toggleMorePanel(!isMorePanelOpen)
        }
        container.addView(moreChip)
    }

    private fun renderMorePanelContent() {
        val toneRow = moreToneContainer ?: return
        val langList = moreLanguagesContainer ?: return
        toneRow.removeAllViews()
        langList.removeAllViews()

        val activeTone = prefs.getActiveTone()
        OutputTone.entries.forEach { tone ->
            val selected = tone.key.equals(activeTone, ignoreCase = true)
            val chip = createCompactPill(tone.label, selected) {
                prefs.setActiveTone(tone.key)
            }
            toneRow.addView(chip)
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
                    prefs.setActiveLanguage(lang)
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
            renderMorePanelContent()
        }
    }

    private fun createChipView(text: String, selected: Boolean, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(
                if (selected) Color.WHITE else ContextCompat.getColor(context, R.color.vf_text_primary)
            )
            setBackgroundResource(if (selected) R.drawable.bg_chip_selected else R.drawable.bg_chip_unselected)
            setPadding(dp(14), dp(7), dp(14), dp(7))
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(34)
            ).apply {
                marginEnd = dp(6)
            }
            setOnClickListener { onClick() }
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
        private const val BACKSPACE_REPEAT_MS = 55L
    }
}
