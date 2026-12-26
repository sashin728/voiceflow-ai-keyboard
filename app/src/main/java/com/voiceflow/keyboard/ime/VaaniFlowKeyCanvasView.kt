package com.voiceflow.keyboard.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.PopupWindow
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.voiceflow.keyboard.R

enum class KeyAction {
    CHAR,
    SHIFT,
    BACKSPACE,
    SPACE,
    ENTER,
    TO_LETTERS,
    TO_SYMBOLS_1,
    TO_SYMBOLS_2,
    TO_NUMPAD
}

data class KeySpec(
    val id: String,
    val label: String,
    val action: KeyAction,
    val weight: Float = 1f,
    val cornerHint: String? = null,
    val isSpecial: Boolean = false,
    val isAccent: Boolean = false,
    val isLargeDigit: Boolean = false,
    val drawRect: RectF = RectF(),
    val hitRect: RectF = RectF()
)

interface VaaniFlowKeyListener {
    fun onCommitChar(rawKey: String, fromLongPress: Boolean)
    fun onSpace()
    fun onEnter()
    fun onBackspace()
    fun onShiftTap()
    fun onSwitchPage(page: KeyPage)
}

/**
 * Hardware-accelerated Gboard-grade keyboard surface rendering 4-row QWERTY (with corner digit hints
 * & 350ms long-press digits), Symbols (?123 / =\<), and the 5x4 Big Calculator Numpad.
 * Uses MultiTouchKeyTracker so rapid two-thumb overlap typing never drops a keystroke and eliminates
 * dead gaps between keys via full-bleed nearest-key hit rects.
 */
class VaaniFlowKeyCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var listener: VaaniFlowKeyListener? = null

    private var currentPage: KeyPage = KeyPage.LETTERS
    private var shiftState: ShiftState = ShiftState.LOWERCASE
    private var enterIconRes: Int = R.drawable.ic_kb_enter
    private var spaceLabel: String = "VaaniFlow"

    private val keys = mutableListOf<KeySpec>()
    private val tracker = MultiTouchKeyTracker<KeySpec>()
    private var highlightedKey: KeySpec? = null

    private val handler = Handler(Looper.getMainLooper())
    private val pendingLongPresses = HashMap<Int, Runnable>()
    private var backspacePointerId: Int? = null
    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            if (backspacePointerId != null) {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                listener?.onBackspace()
                handler.postDelayed(this, BACKSPACE_REPEAT_MS)
            }
        }
    }

    private var previewPopup: PopupWindow? = null
    private var previewTextView: TextView? = null

    private val keyFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.parseColor("#F1F5F9")
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        color = Color.parseColor("#7E90AC")
        textSize = sp(9.5f)
        typeface = Typeface.DEFAULT_BOLD
    }

    private val colorKeyNormal = Color.parseColor("#1E293B")
    private val colorKeyPressed = Color.parseColor("#334155")
    private val colorKeySpecial = Color.parseColor("#273449")
    private val colorKeySpecialPressed = Color.parseColor("#3B4D6B")
    private val colorKeyShiftActive = Color.parseColor("#253459")
    private val colorKeyCapsLock = Color.parseColor("#6C7CFF")
    private val colorKeyEnter = Color.parseColor("#6C7CFF")
    private val colorKeyEnterPressed = Color.parseColor("#5464E8")
    private val colorBorderNormal = Color.parseColor("#2C394F")
    private val colorBorderPressed = Color.parseColor("#475569")
    private val colorBorderCyan = Color.parseColor("#38BDF8")
    private val colorBorderCaps = Color.parseColor("#A5B4FC")
    private val colorTextPrimary = Color.parseColor("#F1F5F9")
    private val colorTextMuted = Color.parseColor("#94A3B8")

    init {
        isClickable = true
        isFocusable = false
        initPreviewPopup()
    }

    fun updateState(
        page: KeyPage,
        shift: ShiftState,
        enterIconResId: Int,
        spaceText: String = "VaaniFlow"
    ) {
        val pageChanged = currentPage != page
        currentPage = page
        shiftState = shift
        enterIconRes = enterIconResId
        spaceLabel = spaceText
        if (pageChanged) {
            cancelAllPointers()
        }
        rebuildKeys(width, height)
        invalidate()
    }

    fun releasePopups() {
        cancelAllPointers()
        dismissPreview()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = MeasureSpec.getSize(widthMeasureSpec)
        val rowHeightDp = if (currentPage == KeyPage.NUMPAD) NUMPAD_ROW_HEIGHT_DP else QWERTY_ROW_HEIGHT_DP
        val totalHeightDp = (rowHeightDp * 4) + (ROW_GAP_DP * 3) + TOP_PAD_DP + BOTTOM_PAD_DP
        val desiredHeight = dp(totalHeightDp.toFloat()).toInt()
        setMeasuredDimension(desiredWidth, resolveSize(desiredHeight, heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildKeys(w, h)
    }

    private fun rebuildKeys(viewWidth: Int, viewHeight: Int) {
        keys.clear()
        if (viewWidth <= 0 || viewHeight <= 0) return

        val rows: List<RowDef> = when (currentPage) {
            KeyPage.LETTERS -> buildQwertyRows()
            KeyPage.SYMBOLS_1 -> buildSymbols1Rows()
            KeyPage.SYMBOLS_2 -> buildSymbols2Rows()
            KeyPage.NUMPAD -> buildNumpadRows()
        }

        val topPad = dp(TOP_PAD_DP.toFloat())
        val bottomPad = dp(BOTTOM_PAD_DP.toFloat())
        val rowGap = dp(ROW_GAP_DP.toFloat())
        val colGap = dp(KEY_GAP_X_DP.toFloat())
        val outerX = dp(OUTER_X_DP.toFloat())

        val usableHeight = (viewHeight - topPad - bottomPad - rowGap * (rows.size - 1)).coerceAtLeast(1f)
        val rowHeight = usableHeight / rows.size

        rows.forEachIndexed { rowIdx, rowDef ->
            val drawTop = topPad + rowIdx * (rowHeight + rowGap)
            val drawBottom = drawTop + rowHeight
            // Expand vertical hitboxes seamlessly to meet adjacent rows with zero dead space.
            val hitTop = if (rowIdx == 0) 0f else drawTop - rowGap / 2f
            val hitBottom = if (rowIdx == rows.size - 1) viewHeight.toFloat() else drawBottom + rowGap / 2f

            val inset = dp(rowDef.sideInsetDp)
            val rowLeft = outerX + inset
            val rowRight = viewWidth - outerX - inset
            val totalWeight = rowDef.specs.sumOf { it.weight.toDouble() }.toFloat()
            val availableWidth = (rowRight - rowLeft).coerceAtLeast(1f)

            var cursorX = rowLeft
            rowDef.specs.forEachIndexed { colIdx, rawSpec ->
                val slotWidth = availableWidth * (rawSpec.weight / totalWeight)
                val drawLeft = cursorX + colGap / 2f
                val drawRight = cursorX + slotWidth - colGap / 2f

                // Outer keys absorb side margins into hitRect so edge thumb taps never miss!
                val hitLeft = if (colIdx == 0) 0f else cursorX
                val hitRight = if (colIdx == rowDef.specs.lastIndex) viewWidth.toFloat() else cursorX + slotWidth

                keys.add(
                    rawSpec.copy(
                        drawRect = RectF(drawLeft, drawTop, drawRight, drawBottom),
                        hitRect = RectF(hitLeft, hitTop, hitRight, hitBottom)
                    )
                )
                cursorX += slotWidth
            }
        }
    }

    private data class RowDef(val sideInsetDp: Float, val specs: List<KeySpec>)

    private fun buildQwertyRows(): List<RowDef> {
        val row1 = KeyboardStateController.LETTER_ROW_1.map { ch ->
            val label = if (shiftState != ShiftState.LOWERCASE) ch.uppercase() else ch
            KeySpec(
                id = "L_$ch",
                label = label,
                action = KeyAction.CHAR,
                weight = 1f,
                cornerHint = KeyboardStateController.TOP_ROW_DIGIT_HINTS[ch]
            )
        }
        val row2 = KeyboardStateController.LETTER_ROW_2.map { ch ->
            val label = if (shiftState != ShiftState.LOWERCASE) ch.uppercase() else ch
            KeySpec(id = "L_$ch", label = label, action = KeyAction.CHAR, weight = 1f)
        }
        val row3 = buildList {
            add(KeySpec("SHIFT", "", KeyAction.SHIFT, weight = 1.48f, isSpecial = true))
            KeyboardStateController.LETTER_ROW_3.forEach { ch ->
                val label = if (shiftState != ShiftState.LOWERCASE) ch.uppercase() else ch
                add(KeySpec(id = "L_$ch", label = label, action = KeyAction.CHAR, weight = 1f))
            }
            add(KeySpec("DEL", "", KeyAction.BACKSPACE, weight = 1.48f, isSpecial = true))
        }
        val row4 = listOf(
            KeySpec("SYM1", "?123", KeyAction.TO_SYMBOLS_1, weight = 1.45f, isSpecial = true),
            KeySpec("COMMA", ",", KeyAction.CHAR, weight = 0.95f),
            KeySpec("SPACE", spaceLabel, KeyAction.SPACE, weight = 4.4f),
            KeySpec("DOT", ".", KeyAction.CHAR, weight = 0.95f),
            KeySpec("ENTER", "", KeyAction.ENTER, weight = 1.45f, isAccent = true)
        )
        return listOf(
            RowDef(0f, row1),
            RowDef(17f, row2), // Centered Gboard-style row 2 indent (with edge-to-edge hitRects)
            RowDef(0f, row3),
            RowDef(0f, row4)
        )
    }

    private fun buildSymbols1Rows(): List<RowDef> {
        val row1 = KeyboardStateController.SYM1_ROW_1.map {
            KeySpec("S1_$it", it, KeyAction.CHAR, weight = 1f)
        }
        val row2 = KeyboardStateController.SYM1_ROW_2.map {
            KeySpec("S1_$it", it, KeyAction.CHAR, weight = 1f)
        }
        val row3 = buildList {
            add(KeySpec("SYM2", "=\\<", KeyAction.TO_SYMBOLS_2, weight = 1.48f, isSpecial = true))
            KeyboardStateController.SYM1_ROW_3.forEach {
                add(KeySpec("S1_$it", it, KeyAction.CHAR, weight = 1f))
            }
            add(KeySpec("DEL", "", KeyAction.BACKSPACE, weight = 1.48f, isSpecial = true))
        }
        val row4 = listOf(
            KeySpec("ABC", "ABC", KeyAction.TO_LETTERS, weight = 1.35f, isSpecial = true),
            KeySpec("NUMPAD", "1234", KeyAction.TO_NUMPAD, weight = 1.15f, isSpecial = true),
            KeySpec("COMMA", ",", KeyAction.CHAR, weight = 0.85f),
            KeySpec("SPACE", spaceLabel, KeyAction.SPACE, weight = 3.25f),
            KeySpec("DOT", ".", KeyAction.CHAR, weight = 0.85f),
            KeySpec("ENTER", "", KeyAction.ENTER, weight = 1.35f, isAccent = true)
        )
        return listOf(RowDef(0f, row1), RowDef(0f, row2), RowDef(0f, row3), RowDef(0f, row4))
    }

    private fun buildSymbols2Rows(): List<RowDef> {
        val row1 = KeyboardStateController.SYM2_ROW_1.map {
            KeySpec("S2_$it", it, KeyAction.CHAR, weight = 1f)
        }
        val row2 = KeyboardStateController.SYM2_ROW_2.map {
            KeySpec("S2_$it", it, KeyAction.CHAR, weight = 1f)
        }
        val row3 = buildList {
            add(KeySpec("SYM1_BACK", "?123", KeyAction.TO_SYMBOLS_1, weight = 1.48f, isSpecial = true))
            KeyboardStateController.SYM2_ROW_3.forEach {
                add(KeySpec("S2_$it", it, KeyAction.CHAR, weight = 1f))
            }
            add(KeySpec("DEL", "", KeyAction.BACKSPACE, weight = 1.48f, isSpecial = true))
        }
        val row4 = listOf(
            KeySpec("ABC", "ABC", KeyAction.TO_LETTERS, weight = 1.35f, isSpecial = true),
            KeySpec("NUMPAD", "1234", KeyAction.TO_NUMPAD, weight = 1.15f, isSpecial = true),
            KeySpec("LT", "<", KeyAction.CHAR, weight = 0.85f),
            KeySpec("SPACE", spaceLabel, KeyAction.SPACE, weight = 3.25f),
            KeySpec("GT", ">", KeyAction.CHAR, weight = 0.85f),
            KeySpec("ENTER", "", KeyAction.ENTER, weight = 1.35f, isAccent = true)
        )
        return listOf(RowDef(0f, row1), RowDef(0f, row2), RowDef(0f, row3), RowDef(0f, row4))
    }

    private fun buildNumpadRows(): List<RowDef> {
        // Spacious 5x4 Calculator Numpad: (+ - * /) left | big (1-9, 0) center | (% _ Del Enter) right
        return listOf(
            RowDef(
                0f,
                listOf(
                    KeySpec("OP_PLUS", "+", KeyAction.CHAR, weight = 0.95f, isSpecial = true),
                    KeySpec("N_1", "1", KeyAction.CHAR, weight = 1.35f, isLargeDigit = true),
                    KeySpec("N_2", "2", KeyAction.CHAR, weight = 1.35f, isLargeDigit = true),
                    KeySpec("N_3", "3", KeyAction.CHAR, weight = 1.35f, isLargeDigit = true),
                    KeySpec("OP_PCT", "%", KeyAction.CHAR, weight = 0.95f, isSpecial = true)
                )
            ),
            RowDef(
                0f,
                listOf(
                    KeySpec("OP_MINUS", "-", KeyAction.CHAR, weight = 0.95f, isSpecial = true),
                    KeySpec("N_4", "4", KeyAction.CHAR, weight = 1.35f, isLargeDigit = true),
                    KeySpec("N_5", "5", KeyAction.CHAR, weight = 1.35f, isLargeDigit = true),
                    KeySpec("N_6", "6", KeyAction.CHAR, weight = 1.35f, isLargeDigit = true),
                    KeySpec("OP_UNDER", "_", KeyAction.CHAR, weight = 0.95f, isSpecial = true)
                )
            ),
            RowDef(
                0f,
                listOf(
                    KeySpec("OP_MUL", "*", KeyAction.CHAR, weight = 0.95f, isSpecial = true),
                    KeySpec("N_7", "7", KeyAction.CHAR, weight = 1.35f, isLargeDigit = true),
                    KeySpec("N_8", "8", KeyAction.CHAR, weight = 1.35f, isLargeDigit = true),
                    KeySpec("N_9", "9", KeyAction.CHAR, weight = 1.35f, isLargeDigit = true),
                    KeySpec("DEL", "", KeyAction.BACKSPACE, weight = 0.95f, isSpecial = true)
                )
            ),
            RowDef(
                0f,
                listOf(
                    KeySpec("OP_DIV", "/", KeyAction.CHAR, weight = 0.95f, isSpecial = true),
                    KeySpec("ABC", "ABC", KeyAction.TO_LETTERS, weight = 1.35f, isSpecial = true),
                    KeySpec("N_0", "0", KeyAction.CHAR, weight = 1.35f, isLargeDigit = true),
                    KeySpec("SYM1", "!?#", KeyAction.TO_SYMBOLS_1, weight = 1.35f, isSpecial = true),
                    KeySpec("ENTER", "", KeyAction.ENTER, weight = 0.95f, isAccent = true)
                )
            )
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val radius = dp(if (currentPage == KeyPage.NUMPAD) 11f else 8.5f)

        for (spec in keys) {
            val isPressed = highlightedKey?.id == spec.id
            val rect = spec.drawRect

            keyFillPaint.color = when {
                spec.action == KeyAction.SHIFT && shiftState == ShiftState.CAPS_LOCK -> colorKeyCapsLock
                spec.action == KeyAction.SHIFT && shiftState == ShiftState.SHIFT_ONCE -> colorKeyShiftActive
                spec.isAccent -> if (isPressed) colorKeyEnterPressed else colorKeyEnter
                spec.isSpecial -> if (isPressed) colorKeySpecialPressed else colorKeySpecial
                else -> if (isPressed) colorKeyPressed else colorKeyNormal
            }
            canvas.drawRoundRect(rect, radius, radius, keyFillPaint)

            keyStrokePaint.color = when {
                spec.action == KeyAction.SHIFT && shiftState == ShiftState.CAPS_LOCK -> colorBorderCaps
                spec.action == KeyAction.SHIFT && shiftState == ShiftState.SHIFT_ONCE -> colorBorderCyan
                spec.isAccent -> Color.TRANSPARENT
                isPressed -> colorBorderPressed
                else -> colorBorderNormal
            }
            if (keyStrokePaint.color != Color.TRANSPARENT) {
                canvas.drawRoundRect(rect, radius, radius, keyStrokePaint)
            }

            when (spec.action) {
                KeyAction.SHIFT -> {
                    val iconRes = when (shiftState) {
                        ShiftState.CAPS_LOCK -> R.drawable.ic_kb_capslock
                        ShiftState.SHIFT_ONCE -> R.drawable.ic_kb_shift_filled
                        ShiftState.LOWERCASE -> R.drawable.ic_kb_shift
                    }
                    drawCenteredIcon(canvas, iconRes, rect, dp(21f).toInt())
                }
                KeyAction.BACKSPACE -> {
                    drawCenteredIcon(canvas, R.drawable.ic_kb_backspace, rect, dp(21f).toInt())
                }
                KeyAction.ENTER -> {
                    drawCenteredIcon(canvas, enterIconRes, rect, dp(22f).toInt())
                }
                else -> {
                    labelPaint.color = when {
                        spec.action == KeyAction.SPACE -> colorTextMuted
                        else -> colorTextPrimary
                    }
                    labelPaint.textSize = when {
                        spec.isLargeDigit -> sp(24f)
                        spec.action == KeyAction.SPACE -> sp(12.5f)
                        spec.action in listOf(
                            KeyAction.TO_LETTERS,
                            KeyAction.TO_SYMBOLS_1,
                            KeyAction.TO_SYMBOLS_2,
                            KeyAction.TO_NUMPAD
                        ) -> sp(13.5f)
                        spec.id.startsWith("OP_") -> sp(20f)
                        else -> sp(21f)
                    }
                    labelPaint.typeface = when {
                        spec.isLargeDigit || spec.action == KeyAction.SPACE || spec.isSpecial ->
                            Typeface.DEFAULT_BOLD
                        else -> Typeface.DEFAULT
                    }

                    val textY = rect.centerY() - (labelPaint.descent() + labelPaint.ascent()) / 2f
                    canvas.drawText(spec.label, rect.centerX(), textY, labelPaint)

                    // Top-right corner digit hints (1-0) on Row 1 QWERTY
                    spec.cornerHint?.let { hint ->
                        canvas.drawText(
                            hint,
                            rect.right - dp(5f),
                            rect.top + dp(11.5f),
                            hintPaint
                        )
                    }
                }
            }
        }
    }

    private fun drawCenteredIcon(canvas: Canvas, resId: Int, rect: RectF, sizePx: Int) {
        val drawable: Drawable = ContextCompat.getDrawable(context, resId) ?: return
        val half = sizePx / 2
        val cx = rect.centerX().toInt()
        val cy = rect.centerY().toInt()
        drawable.setBounds(cx - half, cy - half, cx + half, cy + half)
        drawable.draw(canvas)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                val pointerId = event.getPointerId(idx)
                val key = findKeyAt(event.getX(idx), event.getY(idx)) ?: return true

                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)

                val events = tracker.onPointerDown(pointerId, key) { prevKey ->
                    // Flush character & space keys immediately on rapid two-thumb overlap;
                    // never overlap-auto-commit destructive Backspace.
                    prevKey.action == KeyAction.CHAR || prevKey.action == KeyAction.SPACE
                }
                dispatchTrackerEvents(events)

                if (key.action == KeyAction.BACKSPACE) {
                    backspacePointerId = pointerId
                    listener?.onBackspace()
                    handler.removeCallbacks(backspaceRepeatRunnable)
                    handler.postDelayed(backspaceRepeatRunnable, BACKSPACE_INITIAL_DELAY_MS)
                } else if (key.action == KeyAction.CHAR && key.cornerHint != null) {
                    scheduleDigitLongPress(pointerId, key)
                }

                if (key.action == KeyAction.CHAR && key.label.length <= 2) {
                    showPreview(key, key.label)
                } else {
                    dismissPreview()
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pointerId = event.getPointerId(i)
                    if (!tracker.hasPointer(pointerId)) continue
                    val target = findKeyAt(event.getX(i), event.getY(i))
                    if (target != null && target != highlightedKey && pointerId != backspacePointerId) {
                        cancelLongPress(pointerId)
                        val events = tracker.onPointerMove(pointerId, target)
                        dispatchTrackerEvents(events)
                        if (target.action == KeyAction.CHAR && target.label.length <= 2) {
                            showPreview(target, target.label)
                        } else {
                            dismissPreview()
                        }
                        if (target.action == KeyAction.CHAR && target.cornerHint != null) {
                            scheduleDigitLongPress(pointerId, target)
                        }
                    }
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                val idx = event.actionIndex
                val pointerId = event.getPointerId(idx)
                cancelLongPress(pointerId)
                if (backspacePointerId == pointerId) {
                    backspacePointerId = null
                    handler.removeCallbacks(backspaceRepeatRunnable)
                }
                val events = tracker.onPointerUp(pointerId)
                dispatchTrackerEvents(events)
                if (tracker.activeKey()?.action != KeyAction.CHAR) {
                    dismissPreview()
                } else {
                    tracker.activeKey()?.let { showPreview(it, it.label) }
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                cancelAllPointers()
                dismissPreview()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun scheduleDigitLongPress(pointerId: Int, key: KeySpec) {
        cancelLongPress(pointerId)
        val digit = key.cornerHint ?: return
        val runnable = Runnable {
            val events = tracker.onLongPress(pointerId)
            if (events.any { it is MultiTouchEvent.LongPress }) {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                showPreview(key, digit)
                listener?.onCommitChar(digit, fromLongPress = true)
            }
            pendingLongPresses.remove(pointerId)
        }
        pendingLongPresses[pointerId] = runnable
        handler.postDelayed(runnable, DIGIT_LONG_PRESS_MS)
    }

    private fun cancelLongPress(pointerId: Int) {
        pendingLongPresses.remove(pointerId)?.let { handler.removeCallbacks(it) }
    }

    private fun cancelAllPointers() {
        pendingLongPresses.values.forEach { handler.removeCallbacks(it) }
        pendingLongPresses.clear()
        backspacePointerId = null
        handler.removeCallbacks(backspaceRepeatRunnable)
        val events = tracker.clear()
        dispatchTrackerEvents(events)
    }

    private fun dispatchTrackerEvents(events: List<MultiTouchEvent<KeySpec>>) {
        var needsRedraw = false
        for (event in events) {
            when (event) {
                is MultiTouchEvent.Highlight -> {
                    if (highlightedKey?.id != event.key?.id) {
                        highlightedKey = event.key
                        needsRedraw = true
                    }
                }
                is MultiTouchEvent.Commit -> {
                    handleCommittedKey(event.key)
                }
                is MultiTouchEvent.LongPress -> {
                    // Handled directly inside scheduleDigitLongPress with digit hint.
                }
            }
        }
        if (needsRedraw) invalidate()
    }

    private fun handleCommittedKey(spec: KeySpec) {
        when (spec.action) {
            KeyAction.CHAR -> listener?.onCommitChar(spec.label, fromLongPress = false)
            KeyAction.SPACE -> listener?.onSpace()
            KeyAction.ENTER -> listener?.onEnter()
            KeyAction.BACKSPACE -> {
                // Already handled immediately on pointer down + repeat runnable.
            }
            KeyAction.SHIFT -> listener?.onShiftTap()
            KeyAction.TO_LETTERS -> listener?.onSwitchPage(KeyPage.LETTERS)
            KeyAction.TO_SYMBOLS_1 -> listener?.onSwitchPage(KeyPage.SYMBOLS_1)
            KeyAction.TO_SYMBOLS_2 -> listener?.onSwitchPage(KeyPage.SYMBOLS_2)
            KeyAction.TO_NUMPAD -> listener?.onSwitchPage(KeyPage.NUMPAD)
        }
    }

    private fun findKeyAt(x: Float, y: Float): KeySpec? {
        // Exact packed hitRect lookup guarantees zero dead gaps between keys.
        return keys.firstOrNull { it.hitRect.contains(x, y) }
    }

    private fun initPreviewPopup() {
        val bubble = TextView(context).apply {
            setBackgroundResource(R.drawable.bg_key_preview)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minWidth = dp(48f).toInt()
            minHeight = dp(56f).toInt()
            setPadding(dp(8f).toInt(), dp(4f).toInt(), dp(8f).toInt(), dp(8f).toInt())
            elevation = dp(8f)
        }
        previewTextView = bubble
        previewPopup = PopupWindow(
            bubble,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            isTouchable = false
            isFocusable = false
            isClippingEnabled = false
            setBackgroundDrawable(null)
        }
    }

    private fun showPreview(spec: KeySpec, text: String) {
        val popup = previewPopup ?: return
        val tv = previewTextView ?: return
        if (!isAttachedToWindow || currentPage == KeyPage.NUMPAD) return

        tv.text = text
        tv.measure(
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        )
        val loc = IntArray(2)
        getLocationInWindow(loc)
        val popupW = maxOf(tv.measuredWidth, dp(48f).toInt())
        val popupH = maxOf(tv.measuredHeight, dp(56f).toInt())
        val x = (loc[0] + spec.drawRect.centerX() - popupW / 2f).toInt()
        val y = (loc[1] + spec.drawRect.top - popupH - dp(8f)).toInt()

        try {
            if (popup.isShowing) {
                popup.update(x, y, popupW, popupH)
            } else {
                popup.width = popupW
                popup.height = popupH
                popup.showAtLocation(this, Gravity.NO_GRAVITY, x, y)
            }
        } catch (_: Exception) {
        }
    }

    private fun dismissPreview() {
        try {
            if (previewPopup?.isShowing == true) {
                previewPopup?.dismiss()
            }
        } catch (_: Exception) {
        }
    }

    private fun dp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    companion object {
        private const val QWERTY_ROW_HEIGHT_DP = 50
        private const val NUMPAD_ROW_HEIGHT_DP = 54
        private const val ROW_GAP_DP = 6
        private const val KEY_GAP_X_DP = 4
        private const val OUTER_X_DP = 3
        private const val TOP_PAD_DP = 2
        private const val BOTTOM_PAD_DP = 4
        private const val DIGIT_LONG_PRESS_MS = 350L
        private const val BACKSPACE_INITIAL_DELAY_MS = 380L
        private const val BACKSPACE_REPEAT_MS = 52L
    }
}
