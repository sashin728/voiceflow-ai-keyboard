package com.voiceflow.keyboard.translator

import android.annotation.SuppressLint
import android.app.Service
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.voiceflow.keyboard.R
import com.voiceflow.keyboard.data.gemini.GeminiApiClient
import com.voiceflow.keyboard.data.prefs.AppPreferences
import com.voiceflow.keyboard.util.ClipboardHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Draggable dark-navy/cyan Floating Translate Bubble snapped to the screen edge over any app.
 * Tapping reads the latest visible text via ScreenTranslateAccessibilityService (or Clipboard
 * fallback if Accessibility isn't enabled), translates it with Gemini API using hard script lock,
 * and shows a floating dark overlay card with quick language switch chips, Copy, and Close.
 */
class FloatingTranslateBubbleService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val geminiClient = GeminiApiClient()
    private val prefs by lazy { AppPreferences.getInstance(this) }
    private val windowManager by lazy { getSystemService(Context.WINDOW_SERVICE) as WindowManager }

    private var bubbleView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var dismissView: View? = null
    private var dismissParams: WindowManager.LayoutParams? = null
    private var overlayCardView: View? = null
    private var translateJob: Job? = null

    private var lastCapturedSourceText: String = ""
    private var lastTranslatedText: String = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_HIDE) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!Settings.canDrawOverlays(this)) {
            prefs.setScreenTranslateBubbleEnabled(false)
            stopSelf()
            return START_NOT_STICKY
        }
        if (bubbleView == null) {
            attachBubble()
        }
        return START_STICKY
    }

    private fun overlayType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachBubble() {
        val dm = resources.displayMetrics
        val sizePx = dp(52)

        val container = FrameLayout(this).apply {
            setBackgroundResource(R.drawable.bg_translate_bubble)
            elevation = dp(10).toFloat()
            val icon = ImageView(context).apply {
                setImageResource(R.drawable.ic_kb_globe)
                setColorFilter(Color.parseColor("#38BDF8"))
                val pad = dp(13)
                setPadding(pad, pad, pad, pad)
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            addView(icon)
        }

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dm.widthPixels - sizePx - dp(10)
            y = (dm.heightPixels * 0.42f).toInt()
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var isDragging = false
        val slopPx = dp(10)

        container.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (!isDragging && (abs(dx) > slopPx || abs(dy) > slopPx)) {
                        isDragging = true
                        showDismissTarget()
                    }
                    if (isDragging) {
                        params.x = (initialX + dx).coerceIn(0, dm.widthPixels - sizePx)
                        params.y = (initialY + dy).coerceIn(dp(24), dm.heightPixels - sizePx - dp(24))
                        try {
                            windowManager.updateViewLayout(view, params)
                        } catch (_: Exception) {
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isDragging) {
                        val droppedOnDismiss = isOverDismissZone(params.x + sizePx / 2, params.y + sizePx / 2)
                        hideDismissTarget()
                        if (droppedOnDismiss) {
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            prefs.setScreenTranslateBubbleEnabled(false)
                            stopSelf()
                            return@setOnTouchListener true
                        }
                        // Snap cleanly to nearest horizontal screen edge.
                        val centerX = params.x + sizePx / 2
                        params.x = if (centerX < dm.widthPixels / 2) {
                            dp(8)
                        } else {
                            dm.widthPixels - sizePx - dp(8)
                        }
                        try {
                            windowManager.updateViewLayout(view, params)
                        } catch (_: Exception) {
                        }
                    } else {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        onBubbleTapped()
                    }
                    true
                }
                else -> false
            }
        }

        bubbleView = container
        bubbleParams = params
        try {
            windowManager.addView(container, params)
        } catch (_: Exception) {
            stopSelf()
        }
    }

    private fun showDismissTarget() {
        if (dismissView != null) return
        val sizePx = dp(60)
        val dm = resources.displayMetrics
        val target = FrameLayout(this).apply {
            setBackgroundResource(R.drawable.bg_dismiss_target)
            elevation = dp(8).toFloat()
            val closeText = TextView(context).apply {
                text = "✕"
                textSize = 22f
                setTextColor(Color.parseColor("#FECACA"))
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            addView(closeText)
        }
        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(42)
        }
        dismissView = target
        dismissParams = params
        try {
            windowManager.addView(target, params)
        } catch (_: Exception) {
        }
    }

    private fun hideDismissTarget() {
        dismissView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        dismissView = null
        dismissParams = null
    }

    private fun isOverDismissZone(centerX: Int, centerY: Int): Boolean {
        val dm = resources.displayMetrics
        val zoneX = dm.widthPixels / 2
        val zoneY = dm.heightPixels - dp(72)
        val dx = centerX - zoneX
        val dy = centerY - zoneY
        val hitRadius = dp(68)
        return (dx * dx + dy * dy) <= hitRadius * hitRadius
    }

    private fun onBubbleTapped() {
        val screenText = ScreenTranslateAccessibilityService.captureVisibleScreenText()
        val fallbackClip = if (screenText.isNullOrBlank()) {
            try {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
            } catch (_: Exception) {
                null
            }
        } else null

        val source = screenText?.takeIf { it.isNotBlank() } ?: fallbackClip?.takeIf { it.isNotBlank() }
        if (source.isNullOrBlank()) {
            val hint = if (!ScreenTranslateAccessibilityService.isConnected()) {
                "Enable VaaniFlow Accessibility in Settings to read messages on screen (or copy text first)."
            } else {
                "No readable message text found on this screen."
            }
            showOverlayCard(
                activeLang = prefs.getReadingLanguage(),
                statusText = hint,
                isError = true
            )
            return
        }

        lastCapturedSourceText = source
        translateIntoLanguage(source, prefs.getReadingLanguage())
    }

    private fun translateIntoLanguage(sourceText: String, targetLanguage: String) {
        prefs.setReadingLanguage(targetLanguage)
        showOverlayCard(activeLang = targetLanguage, statusText = "Translating into $targetLanguage…")

        translateJob?.cancel()
        translateJob = scope.launch {
            val apiKey = prefs.getApiKey()
            if (apiKey.isBlank()) {
                showOverlayCard(
                    activeLang = targetLanguage,
                    statusText = "Add your Gemini API key in VaaniFlow Settings first.",
                    isError = true
                )
                return@launch
            }
            try {
                val translated = withContext(Dispatchers.IO) {
                    geminiClient.translateText(
                        apiKey = apiKey,
                        model = prefs.getSelectedModel(),
                        sourceText = sourceText,
                        targetLanguage = targetLanguage
                    )
                }
                lastTranslatedText = translated
                showOverlayCard(activeLang = targetLanguage, statusText = translated.ifBlank { "(Empty translation)" })
            } catch (e: Exception) {
                showOverlayCard(
                    activeLang = targetLanguage,
                    statusText = e.message ?: "Translation failed — check internet.",
                    isError = true
                )
            }
        }
    }

    private fun showOverlayCard(activeLang: String, statusText: String, isError: Boolean = false) {
        hideOverlayCard()
        val dm = resources.displayMetrics
        val cardWidth = (dm.widthPixels * 0.92f).toInt()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_overlay_card)
            elevation = dp(14).toFloat()
            val p = dp(14)
            setPadding(p, p, p, p)
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            TextView(this).apply {
                text = "VaaniFlow Translate"
                setTextColor(Color.parseColor("#38BDF8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        header.addView(
            TextView(this).apply {
                text = "✕"
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(10), dp(2), dp(6), dp(2))
                setOnClickListener { hideOverlayCard() }
            }
        )
        card.addView(header)

        // Quick Language Switch Chips
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
                bottomMargin = dp(10)
            }
        }
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val quickLangs = buildList {
            add("Hindi")
            add("Hinglish")
            add("Marathi")
            add("English")
            if (none { it.equals(activeLang, true) }) add(activeLang)
        }
        quickLangs.forEach { lang ->
            val selected = lang.equals(activeLang, ignoreCase = true)
            val chip = TextView(this).apply {
                text = lang
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (selected) Color.WHITE else Color.parseColor("#CBD5E1"))
                setBackgroundResource(if (selected) R.drawable.bg_chip_selected else R.drawable.bg_chip_unselected)
                setPadding(dp(12), dp(5), dp(12), dp(5))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
                setOnClickListener {
                    if (lastCapturedSourceText.isNotBlank()) {
                        translateIntoLanguage(lastCapturedSourceText, lang)
                    } else {
                        prefs.setReadingLanguage(lang)
                        onBubbleTapped()
                    }
                }
            }
            chipRow.addView(chip)
        }
        chipScroll.addView(chipRow)
        card.addView(chipScroll)

        // Translated text scroll area
        val textScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        val bodyText = TextView(this).apply {
            text = statusText
            setTextColor(if (isError) Color.parseColor("#FDE68A") else Color.parseColor("#F1F5F9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            setLineSpacing(dp(3).toFloat(), 1f)
            setTextIsSelectable(false)
            maxLines = 12
        }
        textScroll.addView(bodyText)
        card.addView(textScroll)

        // Footer actions: Copy | Close
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val copyBtn = TextView(this).apply {
            text = "Copy"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setBackgroundResource(R.drawable.bg_chip_selected)
            setPadding(dp(16), dp(7), dp(16), dp(7))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) }
            setOnClickListener {
                val toCopy = lastTranslatedText.ifBlank { statusText }
                if (!isError && toCopy.isNotBlank()) {
                    ClipboardHelper.copyText(this@FloatingTranslateBubbleService, toCopy, "VaaniFlow Translation")
                    text = "Copied!"
                }
            }
        }
        val closeBtn = TextView(this).apply {
            text = "Close"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#CBD5E1"))
            setBackgroundResource(R.drawable.bg_chip_unselected)
            setPadding(dp(16), dp(7), dp(16), dp(7))
            setOnClickListener { hideOverlayCard() }
        }
        footer.addView(copyBtn)
        footer.addView(closeBtn)
        card.addView(footer)

        val params = WindowManager.LayoutParams(
            cardWidth,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
            y = dp(96)
        }

        overlayCardView = card
        try {
            windowManager.addView(card, params)
        } catch (_: Exception) {
        }
    }

    private fun hideOverlayCard() {
        overlayCardView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        overlayCardView = null
    }

    override fun onDestroy() {
        translateJob?.cancel()
        hideOverlayCard()
        hideDismissTarget()
        bubbleView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        bubbleView = null
        scope.cancel()
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()

    companion object {
        const val ACTION_SHOW = "com.vaaniflow.app.action.SHOW_BUBBLE"
        const val ACTION_HIDE = "com.vaaniflow.app.action.HIDE_BUBBLE"

        fun show(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, FloatingTranslateBubbleService::class.java).apply {
                action = ACTION_SHOW
            }
            context.startService(intent)
        }

        fun hide(context: Context) {
            context.stopService(Intent(context, FloatingTranslateBubbleService::class.java))
        }
    }
}
