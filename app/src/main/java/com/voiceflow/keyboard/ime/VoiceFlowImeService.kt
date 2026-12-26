package com.voiceflow.keyboard.ime

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.voiceflow.keyboard.R
import com.voiceflow.keyboard.data.db.RecordingEntity
import com.voiceflow.keyboard.data.db.VoiceFlowDatabase
import com.voiceflow.keyboard.data.model.OutputModes
import com.voiceflow.keyboard.data.model.OutputTone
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

    private var uiScope: CoroutineScope? = null
    private var observationJob: Job? = null

    private var modeChipContainer: LinearLayout? = null
    private var panelVoice: View? = null
    private var panelMore: View? = null
    private var moreToneContainer: LinearLayout? = null
    private var moreLanguagesContainer: LinearLayout? = null
    private var tvAutoDetectBadge: TextView? = null
    private var tvTimer: TextView? = null
    private var tvStatus: TextView? = null
    private var btnMic: ImageButton? = null
    private var micHalo: View? = null
    private var micProgress: ProgressBar? = null
    private var btnCancel: View? = null
    private var btnRetryLast: ImageButton? = null

    private var isMorePanelOpen = false
    private var latestRetryable: RecordingEntity? = null

    private val repeatHandler = Handler(Looper.getMainLooper())
    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            performBackspace()
            repeatHandler.postDelayed(this, 60L)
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

        modeChipContainer = root.findViewById(R.id.mode_chip_container)
        panelVoice = root.findViewById(R.id.panel_voice)
        panelMore = root.findViewById(R.id.panel_more)
        moreToneContainer = root.findViewById(R.id.more_tone_container)
        moreLanguagesContainer = root.findViewById(R.id.more_languages_container)
        tvAutoDetectBadge = root.findViewById(R.id.tv_auto_detect_badge)
        tvTimer = root.findViewById(R.id.tv_timer)
        tvStatus = root.findViewById(R.id.tv_status)
        btnMic = root.findViewById(R.id.btn_mic)
        micHalo = root.findViewById(R.id.mic_halo)
        micProgress = root.findViewById(R.id.mic_progress)
        btnCancel = root.findViewById(R.id.btn_cancel)
        btnRetryLast = root.findViewById(R.id.btn_retry_last)

        tvAutoDetectBadge?.setOnClickListener { toggleMorePanel(true) }
        root.findViewById<View>(R.id.btn_more_done).setOnClickListener { toggleMorePanel(false) }
        root.findViewById<View>(R.id.btn_more_custom).setOnClickListener { openCustomLanguageSheet() }

        btnMic?.setOnClickListener { handleMicTap() }
        btnCancel?.setOnClickListener { VoiceRecordingService.cancel(this) }
        tvStatus?.setOnClickListener { handleStatusTap() }

        root.findViewById<View>(R.id.btn_switch_keyboard).setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showInputMethodPicker()
        }

        root.findViewById<View>(R.id.btn_history).setOnClickListener {
            openCompanionTab(MainActivity.TAB_HISTORY)
        }

        btnRetryLast?.setOnClickListener {
            retryLatestFailedOrPending()
        }

        root.findViewById<View>(R.id.btn_space).setOnClickListener {
            currentInputConnection?.commitText(" ", 1)
        }

        root.findViewById<View>(R.id.btn_backspace).setOnTouchListener { view, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    view.isPressed = true
                    performBackspace()
                    repeatHandler.removeCallbacks(backspaceRepeatRunnable)
                    repeatHandler.postDelayed(backspaceRepeatRunnable, 380L)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.isPressed = false
                    repeatHandler.removeCallbacks(backspaceRepeatRunnable)
                    true
                }
                else -> false
            }
        }

        root.findViewById<View>(R.id.btn_enter).setOnClickListener {
            performEnterAction()
        }

        renderModeChips()
        renderMorePanelContent()
        renderVoiceState(VoiceFlowController.uiState.value)

        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        VoiceFlowController.registerImeCommitter(imeCommitter)
        prefs.refreshSnapshot()
        toggleMorePanel(false)
        startObservers()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        VoiceFlowController.unregisterImeCommitter(imeCommitter)
        repeatHandler.removeCallbacks(backspaceRepeatRunnable)
        stopObservers()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        VoiceFlowController.unregisterImeCommitter(imeCommitter)
        repeatHandler.removeCallbacks(backspaceRepeatRunnable)
        stopObservers()
        super.onDestroy()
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
        when (VoiceFlowController.uiState.value) {
            is VoiceUiState.Recording -> {
                VoiceRecordingService.stop(this)
            }
            is VoiceUiState.Converting -> {
                // Prevent overlapping double-stops while Gemini processes the previous clip.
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
                    tone = prefs.getActiveTone()
                )
            }
        }
    }

    private fun handleStatusTap() {
        val state = VoiceFlowController.uiState.value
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
                micHalo?.setBackgroundResource(R.drawable.bg_mic_halo_idle)
                micHalo?.animate()?.scaleX(1f)?.scaleY(1f)?.alpha(1f)?.setDuration(180)?.start()
                micProgress?.visibility = View.GONE
                btnCancel?.visibility = View.INVISIBLE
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
                btnMic?.setBackgroundResource(R.drawable.bg_mic_recording)
                btnMic?.setImageResource(R.drawable.ic_kb_stop)
                btnMic?.isEnabled = true
                micHalo?.setBackgroundResource(R.drawable.bg_mic_halo_recording)
                val pulseScale = 1.04f + (state.amplitude * 0.34f)
                micHalo?.animate()?.scaleX(pulseScale)?.scaleY(pulseScale)?.alpha(1f)?.setDuration(140)?.start()
                micProgress?.visibility = View.GONE
                btnCancel?.visibility = View.VISIBLE
                tvTimer?.text = FormatUtils.formatDuration(state.elapsedMs)
                tvTimer?.setTextColor(ContextCompat.getColor(this, R.color.vf_recording_red))
                tvStatus?.text = "${getString(R.string.kb_status_recording)}  Tap stop when done"
                tvStatus?.setTextColor(Color.parseColor("#FDA4AF"))
            }

            is VoiceUiState.Converting -> {
                btnMic?.setBackgroundResource(R.drawable.bg_mic_idle)
                btnMic?.setImageResource(R.drawable.ic_kb_mic)
                btnMic?.isEnabled = false
                micHalo?.setBackgroundResource(R.drawable.bg_mic_halo_idle)
                micHalo?.animate()?.scaleX(1f)?.scaleY(1f)?.alpha(0.5f)?.setDuration(180)?.start()
                micProgress?.visibility = View.VISIBLE
                btnCancel?.visibility = View.INVISIBLE
                tvTimer?.setTextColor(ContextCompat.getColor(this, R.color.vf_accent_cyan))
                tvStatus?.text = "${getString(R.string.kb_status_converting)} (${state.targetLanguage})"
                tvStatus?.setTextColor(ContextCompat.getColor(this, R.color.vf_accent_cyan))
            }

            is VoiceUiState.Success -> {
                btnMic?.setBackgroundResource(R.drawable.bg_mic_idle)
                btnMic?.setImageResource(R.drawable.ic_kb_mic)
                btnMic?.isEnabled = true
                micHalo?.setBackgroundResource(R.drawable.bg_mic_halo_idle)
                micHalo?.animate()?.scaleX(1f)?.scaleY(1f)?.alpha(1f)?.setDuration(180)?.start()
                micProgress?.visibility = View.GONE
                btnCancel?.visibility = View.INVISIBLE
                tvTimer?.text = "00:00"
                tvTimer?.setTextColor(ContextCompat.getColor(this, R.color.vf_success))
                tvStatus?.text = "✓ ${state.message}"
                tvStatus?.setTextColor(ContextCompat.getColor(this, R.color.vf_success))
            }

            is VoiceUiState.Failed -> {
                btnMic?.setBackgroundResource(R.drawable.bg_mic_idle)
                btnMic?.setImageResource(R.drawable.ic_kb_mic)
                btnMic?.isEnabled = true
                micHalo?.setBackgroundResource(R.drawable.bg_mic_halo_idle)
                micHalo?.animate()?.scaleX(1f)?.scaleY(1f)?.alpha(1f)?.setDuration(180)?.start()
                micProgress?.visibility = View.GONE
                btnCancel?.visibility = View.INVISIBLE
                tvTimer?.setTextColor(ContextCompat.getColor(this, R.color.vf_warning))
                tvStatus?.text = "${getString(R.string.kb_status_failed)} • ${state.message.take(42)}"
                tvStatus?.setTextColor(ContextCompat.getColor(this, R.color.vf_warning))
            }

            is VoiceUiState.Cancelled -> {
                btnMic?.setBackgroundResource(R.drawable.bg_mic_idle)
                btnMic?.setImageResource(R.drawable.ic_kb_mic)
                btnMic?.isEnabled = true
                micHalo?.animate()?.scaleX(1f)?.scaleY(1f)?.alpha(1f)?.setDuration(150)?.start()
                micProgress?.visibility = View.GONE
                btnCancel?.visibility = View.INVISIBLE
                tvTimer?.text = "00:00"
                tvStatus?.text = getString(R.string.kb_status_cancelled)
                tvStatus?.setTextColor(ContextCompat.getColor(this, R.color.vf_text_secondary))
            }
        }
    }

    private fun renderAutoDetectBadge() {
        val lang = prefs.getActiveLanguage()
        val tone = prefs.getActiveTone()
        tvAutoDetectBadge?.text = "Auto-Detect  •  $lang  •  $tone"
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

        // Render 3-column grid rows for compact, thumb-friendly selection.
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
}
