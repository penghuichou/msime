package io.github.penghuichou.msime.lite.ime

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import io.github.penghuichou.msime.lite.R
import io.github.penghuichou.msime.lite.engine.AssetExtractor
import io.github.penghuichou.msime.lite.engine.EngineCommands
import io.github.penghuichou.msime.lite.engine.EngineResponse
import io.github.penghuichou.msime.lite.engine.EngineState
import io.github.penghuichou.msime.lite.engine.NativeEngine
import io.github.penghuichou.msime.lite.feedback.FeedbackManager
import io.github.penghuichou.msime.lite.prefs.LitePrefs
import io.github.penghuichou.msime.lite.settings.SettingsActivity
import io.github.penghuichou.msime.lite.theme.MonetPalette
import io.github.penghuichou.msime.lite.ui.CandidateBarView
import io.github.penghuichou.msime.lite.ui.ClipboardPanelView
import io.github.penghuichou.msime.lite.ui.EmojiPanelView
import io.github.penghuichou.msime.lite.ui.ExpandedCandidatesPanelView
import io.github.penghuichou.msime.lite.ui.GboardKeyboardView
import io.github.penghuichou.msime.lite.ui.GlyphFilter
import io.github.penghuichou.msime.lite.ui.KeyActionType
import io.github.penghuichou.msime.lite.ui.KeySpec
import io.github.penghuichou.msime.lite.ui.KeyboardLayer
import io.github.penghuichou.msime.lite.ui.KeyboardModel
import io.github.penghuichou.msime.lite.ui.QuickMenuPanelView
import io.github.penghuichou.msime.lite.ui.ResizeOverlayView
import io.github.penghuichou.msime.lite.ui.SchemeSwitcherPanelView
import io.github.penghuichou.msime.lite.ui.ShiftState
import io.github.penghuichou.msime.lite.ui.TextEditingPanelView
import io.github.penghuichou.msime.lite.ui.ToolbarTool
import io.github.penghuichou.msime.lite.voice.VoiceInputLauncher
import java.util.concurrent.Executors

/**
 * MSIME Lite InputMethodService:
 * - Gboard-faithful customizable 5-slot top toolbar with in-window drag-and-drop editing
 * - Fixed-height body frame locking all overlay panels (Emoji, Clipboard, TextEdit, Feature Drawer,
 *   Spacebar Scheme/IME Switcher, 3-column Expanded Candidates) to exact keyboard height
 * - Pure-Rust msime-engine (Quanpin + Xiaohe/Ziranma Shuangpin + Helpcodes + Emoji + Mixed English)
 */
class MsimeLiteService : InputMethodService() {

    private enum class ActiveOverlay {
        NONE,
        EMOJI,
        CLIPBOARD,
        QUICK_MENU,
        QUICK_MENU_EDIT,
        TEXT_EDIT,
        SCHEME_SWITCHER,
        EXPANDED_CANDIDATES,
        RESIZE,
    }

    companion object {
        private const val DOUBLE_TAP_SHIFT_MS = 400L
    }

    private lateinit var prefs: LitePrefs
    private lateinit var feedback: FeedbackManager
    private lateinit var palette: MonetPalette
    private var clipboardManager: ClipboardManager? = null

    private var imeContainer: FrameLayout? = null
    private var rootLayout: LinearLayout? = null
    private var candidateBar: CandidateBarView? = null
    private var bodyFrame: FrameLayout? = null
    private var keyboardView: GboardKeyboardView? = null
    private var emojiPanel: EmojiPanelView? = null
    private var clipboardPanel: ClipboardPanelView? = null
    private var quickMenuPanel: QuickMenuPanelView? = null
    private var textEditingPanel: TextEditingPanelView? = null
    private var schemeSwitcherPanel: SchemeSwitcherPanelView? = null
    private var expandedCandidatesPanel: ExpandedCandidatesPanelView? = null
    private var resizeOverlay: ResizeOverlayView? = null

    // In-window drag-and-drop state for toolbar customization
    private var pinnedTools: MutableList<ToolbarTool> = ToolbarTool.DEFAULT_PINNED.toMutableList()
    private var dragGhostView: View? = null
    private var draggingTool: ToolbarTool? = null
    private var draggingFromSlot: Int = -1
    private var lastHighlightedDropSlot: Int = -1

    private val engineExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var engineReady = false
    private var appliedConfigVersion = -1L

    private var currentLayer = KeyboardLayer.ALPHA_ZH
    private var lastAlphaLayer = KeyboardLayer.ALPHA_ZH
    private var shiftState = ShiftState.OFF
    private var lastShiftTapTimeMs = 0L
    private var hadComposingInEditor = false
    private var activeOverlay = ActiveOverlay.NONE
    private var currentState = EngineState()
    private var currentImeAction = EditorInfo.IME_ACTION_NONE
    private var passwordField = false
    private var lastNavInsetBottom = 0
    private var lastNavInsetLeft = 0
    private var lastNavInsetRight = 0

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        captureCurrentClipboard()
    }

    override fun onCreate() {
        super.onCreate()
        prefs = LitePrefs(this)
        feedback = FeedbackManager(this, prefs)
        palette = MonetPalette.resolve(this)
        pinnedTools = ToolbarTool.sanitizePinned(prefs.toolbarToolIds).toMutableList()
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        runCatching { clipboardManager?.addPrimaryClipChangedListener(clipListener) }
        bootstrapEngineAsync()
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching { clipboardManager?.removePrimaryClipChangedListener(clipListener) }
        feedback.release()
        engineExecutor.execute {
            runCatching { NativeEngine.shutdown() }
        }
        engineExecutor.shutdown()
    }

    private fun captureCurrentClipboard() {
        runCatching {
            val clip = clipboardManager?.primaryClip ?: return
            if (clip.itemCount > 0) {
                val text = clip.getItemAt(0).coerceToText(this)?.toString().orEmpty()
                if (text.isNotBlank()) {
                    prefs.recordClipboardItem(text)
                }
            }
        }
    }

    override fun onCreateInputView(): View {
        palette = MonetPalette.resolve(this)
        pinnedTools = ToolbarTool.sanitizePinned(prefs.toolbarToolIds).toMutableList()

        configureEdgeToEdgeWindow()

        val outerContainer = FrameLayout(this).apply {
            setBackgroundColor(palette.keyboardBg)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.keyboardBg)
        }

        ViewCompat.setOnApplyWindowInsetsListener(outerContainer) { _, insets ->
            val nav = insets.getInsets(
                WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout()
            )
            lastNavInsetLeft = nav.left
            lastNavInsetRight = nav.right
            lastNavInsetBottom = nav.bottom
            applyRootBottomPadding()
            insets
        }

        val topBar = CandidateBarView(this).apply {
            applyPalette(palette)
            setCandidateFontSizeSp(prefs.candidateFontSizeSp)
            setPinnedTools(pinnedTools)
            if (!engineReady) {
                setStatusMessage("准备词库...")
            }
            listener = object : CandidateBarView.Listener {
                override fun onCandidateClick(index: Int) {
                    feedback.performFeedback(FeedbackManager.KeyZone.LETTER)
                    selectCandidate(index)
                }

                override fun onCandidateLongClick(index: Int) {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    selectCandidateFirstChar(index)
                }

                override fun onToggleExpandCandidates() {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    if (activeOverlay == ActiveOverlay.EXPANDED_CANDIDATES) {
                        setOverlay(ActiveOverlay.NONE)
                    } else {
                        setOverlay(ActiveOverlay.EXPANDED_CANDIDATES)
                    }
                }

                override fun onLeftActionClick() {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    when (activeOverlay) {
                        ActiveOverlay.QUICK_MENU_EDIT -> setOverlay(ActiveOverlay.QUICK_MENU)
                        ActiveOverlay.QUICK_MENU -> setOverlay(ActiveOverlay.NONE)
                        else -> setOverlay(ActiveOverlay.QUICK_MENU)
                    }
                }

                override fun onToolbarToolClick(tool: ToolbarTool) {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    executeToolbarTool(tool)
                }

                override fun onToolbarToolLongPress(tool: ToolbarTool) {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    setOverlay(ActiveOverlay.QUICK_MENU_EDIT)
                }

                override fun onStartDragFromToolbar(
                    slotIndex: Int,
                    tool: ToolbarTool,
                    startRawX: Float,
                    startRawY: Float,
                ) {
                    beginToolDrag(tool = tool, fromSlot = slotIndex, rawX = startRawX, rawY = startRawY)
                }

                override fun onDragMove(rawX: Float, rawY: Float) {
                    updateToolDrag(rawX, rawY)
                }

                override fun onDragEnd(rawX: Float, rawY: Float, cancelled: Boolean) {
                    endToolDrag(rawX, rawY, cancelled)
                }

                override fun onVoiceClick() {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    setOverlay(ActiveOverlay.NONE)
                    commitPendingBeforeAction()
                    VoiceInputLauncher.launch(this@MsimeLiteService)
                }
            }
        }

        val kb = GboardKeyboardView(this, prefs, feedback).apply {
            applyPalette(palette)
            listener = object : GboardKeyboardView.Listener {
                override fun onKeyTap(key: KeySpec) = handleKeyTap(key)
                override fun onKeyLongPress(key: KeySpec) = handleKeyLongPress(key)
                override fun onSpaceCursorMove(deltaSteps: Int) = handleSpaceCursorMove(deltaSteps)
                override fun onSpaceLongPress() {
                    commitPendingBeforeAction()
                    setOverlay(ActiveOverlay.SCHEME_SWITCHER)
                }
                override fun onBackspaceSwipeLeft() = handleBackspaceSwipeLeft()
            }
        }

        val emoji = EmojiPanelView(this, prefs, feedback).apply {
            visibility = View.GONE
            applyPalette(palette)
            listener = object : EmojiPanelView.Listener {
                override fun onEmojiSelected(emoji: String) {
                    commitPendingAndThen {
                        currentInputConnection?.commitText(emoji, 1)
                    }
                }

                override fun onEmojiBackspace() {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                }

                override fun onCloseEmojiPanel() {
                    setOverlay(ActiveOverlay.NONE)
                }
            }
        }

        val clipboard = ClipboardPanelView(this, prefs, feedback).apply {
            visibility = View.GONE
            applyPalette(palette)
            listener = object : ClipboardPanelView.Listener {
                override fun onPasteText(text: String) {
                    commitPendingAndThen {
                        currentInputConnection?.commitText(text, 1)
                    }
                    setOverlay(ActiveOverlay.NONE)
                }

                override fun onCloseClipboard() {
                    setOverlay(ActiveOverlay.NONE)
                }
            }
        }

        val quickMenu = QuickMenuPanelView(this, prefs, feedback).apply {
            visibility = View.GONE
            applyPalette(palette)
            listener = object : QuickMenuPanelView.Listener {
                override fun onDrawerToolClick(tool: ToolbarTool) {
                    executeToolbarTool(tool)
                }

                override fun onEnterEditMode() {
                    setOverlay(ActiveOverlay.QUICK_MENU_EDIT)
                }

                override fun onStartDragFromDrawer(tool: ToolbarTool, startRawX: Float, startRawY: Float) {
                    beginToolDrag(tool = tool, fromSlot = -1, rawX = startRawX, rawY = startRawY)
                }

                override fun onDragMove(rawX: Float, rawY: Float) {
                    updateToolDrag(rawX, rawY)
                }

                override fun onDragEnd(rawX: Float, rawY: Float, cancelled: Boolean) {
                    endToolDrag(rawX, rawY, cancelled)
                }
            }
        }

        val textEdit = TextEditingPanelView(this, feedback).apply {
            visibility = View.GONE
            applyPalette(palette)
            listener = object : TextEditingPanelView.Listener {
                override fun onMoveCursor(keyCode: Int, selecting: Boolean) {
                    sendCursorKey(keyCode, selecting)
                }

                override fun onSelectAll() {
                    currentInputConnection?.performContextMenuAction(android.R.id.selectAll)
                }

                override fun onCopy() {
                    currentInputConnection?.performContextMenuAction(android.R.id.copy)
                }

                override fun onPaste() {
                    currentInputConnection?.performContextMenuAction(android.R.id.paste)
                }

                override fun onBackspace() {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                }

                override fun onCloseTextEdit() {
                    setOverlay(ActiveOverlay.NONE)
                }
            }
        }

        val schemeSwitcher = SchemeSwitcherPanelView(this, prefs, feedback).apply {
            visibility = View.GONE
            applyPalette(palette)
            listener = object : SchemeSwitcherPanelView.Listener {
                override fun onSelectScheme(scheme: String, shuangpinProfile: String, englishMode: Boolean) {
                    applySchemeSelection(scheme, shuangpinProfile, englishMode)
                    setOverlay(ActiveOverlay.NONE)
                }

                override fun onOpenSystemImePicker() {
                    setOverlay(ActiveOverlay.NONE)
                    val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.showInputMethodPicker()
                }

                override fun onCloseSwitcher() {
                    setOverlay(ActiveOverlay.NONE)
                }
            }
        }

        val expandedCandidates = ExpandedCandidatesPanelView(this, prefs, feedback).apply {
            visibility = View.GONE
            applyPalette(palette)
            listener = object : ExpandedCandidatesPanelView.Listener {
                override fun onSelectCandidate(index: Int) {
                    selectCandidate(index)
                }

                override fun onSelectCandidateFirstChar(index: Int) {
                    selectCandidateFirstChar(index)
                }

                override fun onBackspace() {
                    handleBackspaceAction()
                }

                override fun onEnter() {
                    if (engineReady && currentState.composing) {
                        runEngine { NativeEngine.command(EngineCommands.COMMIT_RAW) }
                    } else {
                        setOverlay(ActiveOverlay.NONE)
                        performEnterAction()
                    }
                }
            }
        }

        val resize = ResizeOverlayView(this, prefs, feedback).apply {
            visibility = View.GONE
            applyPalette(palette)
            listener = object : ResizeOverlayView.Listener {
                override fun onHeightPercentChanged(percent: Int) {
                    syncFixedBodyHeight()
                    keyboardView?.requestLayout()
                }

                override fun onBottomPaddingChanged(extraDp: Int) {
                    applyRootBottomPadding()
                }

                override fun onResetResize() {
                    prefs.keyboardHeightPercent = 100
                    prefs.bottomPaddingExtraDp = 32
                    syncFixedBodyHeight()
                    applyRootBottomPadding()
                    keyboardView?.requestLayout()
                }

                override fun onFinishResize() {
                    setOverlay(ActiveOverlay.NONE)
                }
            }
        }

        val fixedBodyHeight = kb.computeKeyboardHeightPx()
        val matchAll = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        val frame = FrameLayout(this).apply {
            addView(kb, FrameLayout.LayoutParams(matchAll))
            addView(emoji, FrameLayout.LayoutParams(matchAll))
            addView(clipboard, FrameLayout.LayoutParams(matchAll))
            addView(quickMenu, FrameLayout.LayoutParams(matchAll))
            addView(textEdit, FrameLayout.LayoutParams(matchAll))
            addView(schemeSwitcher, FrameLayout.LayoutParams(matchAll))
            addView(expandedCandidates, FrameLayout.LayoutParams(matchAll))
        }

        root.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, fixedBodyHeight))

        outerContainer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        outerContainer.addView(resize, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        imeContainer = outerContainer
        rootLayout = root
        candidateBar = topBar
        bodyFrame = frame
        keyboardView = kb
        emojiPanel = emoji
        clipboardPanel = clipboard
        quickMenuPanel = quickMenu
        textEditingPanel = textEdit
        schemeSwitcherPanel = schemeSwitcher
        expandedCandidatesPanel = expandedCandidates
        resizeOverlay = resize

        applyRootBottomPadding()
        refreshKeyboardRows()
        ViewCompat.requestApplyInsets(outerContainer)
        return outerContainer
    }

    private fun executeToolbarTool(tool: ToolbarTool) {
        when (tool) {
            ToolbarTool.SETTINGS -> {
                setOverlay(ActiveOverlay.NONE)
                val intent = Intent(this, SettingsActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(intent)
            }

            ToolbarTool.CLIPBOARD -> {
                if (activeOverlay == ActiveOverlay.CLIPBOARD) {
                    setOverlay(ActiveOverlay.NONE)
                } else {
                    captureCurrentClipboard()
                    setOverlay(ActiveOverlay.CLIPBOARD)
                }
            }

            ToolbarTool.TEXT_EDIT -> {
                if (activeOverlay == ActiveOverlay.TEXT_EDIT) {
                    setOverlay(ActiveOverlay.NONE)
                } else {
                    commitPendingBeforeAction()
                    setOverlay(ActiveOverlay.TEXT_EDIT)
                }
            }

            ToolbarTool.UNDO -> performUndo()
            ToolbarTool.REDO -> performRedo()

            ToolbarTool.EMOJI -> {
                if (activeOverlay == ActiveOverlay.EMOJI) {
                    setOverlay(ActiveOverlay.NONE)
                } else {
                    commitPendingBeforeAction()
                    setOverlay(ActiveOverlay.EMOJI)
                }
            }

            ToolbarTool.RESIZE -> {
                setOverlay(ActiveOverlay.RESIZE)
            }

            ToolbarTool.LANG_TOGGLE -> {
                toggleEnglishMode()
            }

            ToolbarTool.DIRECT_HELPCODE -> {
                if (!prefs.helpcodeEnabled) {
                    prefs.helpcodeEnabled = true
                    prefs.directHelpcode = true
                } else {
                    prefs.directHelpcode = !prefs.directHelpcode
                }
                syncConfigIfChanged()
                refreshKeyboardRows()
                quickMenuPanel?.refresh(pinnedTools, activeOverlay == ActiveOverlay.QUICK_MENU_EDIT, currentLayer == KeyboardLayer.ALPHA_EN)
                val msg = if (prefs.helpcodeEnabled && prefs.directHelpcode) "直接辅助已开启" else "直接辅助已关闭"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }

            ToolbarTool.COMMA_NARROW -> {
                if (!prefs.helpcodeEnabled || !prefs.directHelpcode) {
                    prefs.helpcodeEnabled = true
                    prefs.directHelpcode = true
                    prefs.commaNarrowing = true
                } else {
                    prefs.commaNarrowing = !prefs.commaNarrowing
                }
                syncConfigIfChanged()
                refreshKeyboardRows()
                quickMenuPanel?.refresh(pinnedTools, activeOverlay == ActiveOverlay.QUICK_MENU_EDIT, currentLayer == KeyboardLayer.ALPHA_EN)
                val msg = if (prefs.helpcodeEnabled && prefs.directHelpcode && prefs.commaNarrowing) "逗号四码收缩已开启" else "逗号四码收缩已关闭"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun performUndo() {
        if (engineReady && currentState.composing) {
            runEngine { NativeEngine.command(EngineCommands.CANCEL) }
            return
        }
        val ic = currentInputConnection ?: return
        val handled = runCatching { ic.performContextMenuAction(android.R.id.undo) }.getOrDefault(false)
        if (!handled) {
            sendMetaKey(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON)
        }
    }

    private fun performRedo() {
        val ic = currentInputConnection ?: return
        val handled = runCatching { ic.performContextMenuAction(android.R.id.redo) }.getOrDefault(false)
        if (!handled) {
            sendMetaKey(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON)
        }
    }

    private fun sendMetaKey(keyCode: Int, metaState: Int) {
        val ic = currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, metaState))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, metaState))
    }

    private fun sendCursorKey(keyCode: Int, selecting: Boolean) {
        val meta = if (selecting) KeyEvent.META_SHIFT_ON else 0
        sendMetaKey(keyCode, meta)
    }

    private fun applySchemeSelection(scheme: String, shuangpinProfile: String, englishMode: Boolean) {
        if (englishMode) {
            currentLayer = KeyboardLayer.ALPHA_EN
            lastAlphaLayer = KeyboardLayer.ALPHA_EN
            if (engineReady) {
                runEngine { NativeEngine.setDedicatedEnglish(true) }
            }
        } else {
            prefs.scheme = scheme
            prefs.shuangpinProfile = shuangpinProfile
            currentLayer = KeyboardLayer.ALPHA_ZH
            lastAlphaLayer = KeyboardLayer.ALPHA_ZH
            syncConfigIfChanged()
            if (engineReady) {
                runEngine { NativeEngine.setDedicatedEnglish(false) }
            }
        }
        shiftState = ShiftState.OFF
        refreshKeyboardRows()
    }

    // ---- In-window Drag & Drop for Toolbar Customization ----

    private fun beginToolDrag(tool: ToolbarTool, fromSlot: Int, rawX: Float, rawY: Float) {
        val container = imeContainer ?: return
        removeDragGhost()

        draggingTool = tool
        draggingFromSlot = fromSlot
        lastHighlightedDropSlot = -1
        feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)

        if (fromSlot >= 0) {
            candidateBar?.setDraggingSlot(fromSlot)
        } else {
            quickMenuPanel?.setDraggingTool(tool)
        }

        val density = resources.displayMetrics.density
        val ghost = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding((14 * density).toInt(), (8 * density).toInt(), (14 * density).toInt(), (8 * density).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 22f * density
                setColor(palette.chipActiveBg)
            }
            elevation = 10f * density
        }
        ghost.addView(
            ImageView(this).apply {
                setImageResource(tool.iconRes)
                setColorFilter(palette.chipActiveFg)
            },
            LinearLayout.LayoutParams((20 * density).toInt(), (20 * density).toInt()).apply {
                marginEnd = (6 * density).toInt()
            }
        )
        ghost.addView(
            TextView(this).apply {
                text = tool.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(palette.chipActiveFg)
            }
        )
        ghost.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        container.addView(
            ghost,
            FrameLayout.LayoutParams(ghost.measuredWidth, ghost.measuredHeight, Gravity.TOP or Gravity.START)
        )
        dragGhostView = ghost
        updateToolDrag(rawX, rawY)
    }

    private fun updateToolDrag(rawX: Float, rawY: Float) {
        val container = imeContainer ?: return
        val ghost = dragGhostView ?: return

        val loc = IntArray(2)
        container.getLocationOnScreen(loc)
        ghost.translationX = rawX - loc[0] - ghost.measuredWidth / 2f
        ghost.translationY = rawY - loc[1] - ghost.measuredHeight / 2f

        val hitSlot = findHoveredToolbarSlot(rawX, rawY)
        if (hitSlot != lastHighlightedDropSlot) {
            lastHighlightedDropSlot = hitSlot
            candidateBar?.setHighlightedDropSlot(hitSlot)
            if (hitSlot >= 0) {
                feedback.performFeedback(FeedbackManager.KeyZone.SLIDE_TICK)
            }
        }
    }

    private fun endToolDrag(rawX: Float, rawY: Float, cancelled: Boolean) {
        val tool = draggingTool
        val fromSlot = draggingFromSlot
        val hitSlot = if (cancelled) -1 else findHoveredToolbarSlot(rawX, rawY)

        removeDragGhost()
        draggingTool = null
        draggingFromSlot = -1
        lastHighlightedDropSlot = -1
        candidateBar?.setHighlightedDropSlot(-1)
        candidateBar?.setDraggingSlot(-1)
        quickMenuPanel?.setDraggingTool(null)

        if (!cancelled && tool != null && hitSlot in pinnedTools.indices) {
            if (fromSlot in pinnedTools.indices) {
                if (fromSlot != hitSlot) {
                    val moved = pinnedTools.removeAt(fromSlot)
                    pinnedTools.add(hitSlot, moved)
                    persistAndRefreshToolbar()
                }
            } else {
                // Dragged from drawer onto toolbar slot -> replace that slot
                pinnedTools[hitSlot] = tool
                persistAndRefreshToolbar()
            }
        }
    }

    private fun persistAndRefreshToolbar() {
        prefs.toolbarToolIds = pinnedTools.map { it.id }
        feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
        candidateBar?.setPinnedTools(pinnedTools)
        quickMenuPanel?.refresh(
            pinned = pinnedTools,
            isEditMode = activeOverlay == ActiveOverlay.QUICK_MENU_EDIT,
            isEnglishMode = currentLayer == KeyboardLayer.ALPHA_EN,
        )
    }

    private fun findHoveredToolbarSlot(rawX: Float, rawY: Float): Int {
        val bar = candidateBar ?: return -1
        val barLocScreen = IntArray(2)
        val barLocWin = IntArray(2)
        bar.getLocationOnScreen(barLocScreen)
        bar.getLocationInWindow(barLocWin)
        val dxOffset = barLocScreen[0] - barLocWin[0]
        val dyOffset = barLocScreen[1] - barLocWin[1]

        val tolY = (20f * resources.displayMetrics.density).toInt()
        val slots = bar.getToolbarSlotRectsInWindow()
        for ((idx, rect) in slots.withIndex()) {
            val left = rect.left + dxOffset
            val right = rect.right + dxOffset
            val top = rect.top + dyOffset - tolY
            val bottom = rect.bottom + dyOffset + tolY
            if (rawX >= left && rawX <= right && rawY >= top && rawY <= bottom) {
                return idx
            }
        }
        return -1
    }

    private fun removeDragGhost() {
        dragGhostView?.let { imeContainer?.removeView(it) }
        dragGhostView = null
    }

    // ---- Layout & Lifecycle ----

    private fun applyRootBottomPadding() {
        val container = imeContainer ?: return
        val density = resources.displayMetrics.density
        val extraPx = (prefs.bottomPaddingExtraDp * density).toInt()
        val bottomPad = lastNavInsetBottom + extraPx
        container.setPadding(lastNavInsetLeft, 0, lastNavInsetRight, bottomPad)
    }

    private fun syncFixedBodyHeight() {
        val frame = bodyFrame ?: return
        val kb = keyboardView ?: return
        val targetH = kb.computeKeyboardHeightPx()
        if (frame.layoutParams.height != targetH) {
            frame.layoutParams = frame.layoutParams.apply { height = targetH }
            frame.requestLayout()
        }
    }

    private fun configureEdgeToEdgeWindow() {
        val w = window?.window ?: return
        WindowCompat.setDecorFitsSystemWindows(w, false)
        @Suppress("DEPRECATION")
        w.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            w.isNavigationBarContrastEnforced = false
        }
        WindowCompat.getInsetsController(w, w.decorView).isAppearanceLightNavigationBars = !palette.isDark
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        applyLatestPalette()
        applyRootBottomPadding()
        syncFixedBodyHeight()
        candidateBar?.setCandidateFontSizeSp(prefs.candidateFontSizeSp)
        pinnedTools = ToolbarTool.sanitizePinned(prefs.toolbarToolIds).toMutableList()
        candidateBar?.setPinnedTools(pinnedTools)

        val inputType = info?.inputType ?: 0
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        val cls = inputType and InputType.TYPE_MASK_CLASS
        passwordField = cls == InputType.TYPE_CLASS_TEXT && (
            variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            )
        val asciiPreferred = passwordField || (
            cls == InputType.TYPE_CLASS_TEXT && (
                variation == InputType.TYPE_TEXT_VARIATION_URI ||
                    variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
                )
            )

        currentImeAction = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        currentLayer = if (asciiPreferred) KeyboardLayer.ALPHA_EN else KeyboardLayer.ALPHA_ZH
        lastAlphaLayer = currentLayer
        shiftState = ShiftState.OFF
        hadComposingInEditor = false
        setOverlay(ActiveOverlay.NONE)

        syncConfigIfChanged()
        if (engineReady) {
            runEngine {
                NativeEngine.resetContext()
                NativeEngine.setDedicatedEnglish(currentLayer == KeyboardLayer.ALPHA_EN)
            }
        }
        refreshKeyboardRows()
        imeContainer?.let { ViewCompat.requestApplyInsets(it) }
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        removeDragGhost()
        candidateBar?.dismissPreeditPopup()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        removeDragGhost()
        setOverlay(ActiveOverlay.NONE)
        candidateBar?.dismissPreeditPopup()
        if (engineReady) {
            engineExecutor.execute {
                runCatching { NativeEngine.resetContext() }
            }
        }
        currentState = EngineState()
        hadComposingInEditor = false
        shiftState = ShiftState.OFF
        candidateBar?.updateCandidates("", emptyList())
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyLatestPalette()
    }

    private fun applyLatestPalette() {
        palette = MonetPalette.resolve(this)
        configureEdgeToEdgeWindow()
        imeContainer?.setBackgroundColor(palette.keyboardBg)
        rootLayout?.setBackgroundColor(palette.keyboardBg)
        candidateBar?.applyPalette(palette)
        keyboardView?.applyPalette(palette)
        emojiPanel?.applyPalette(palette)
        clipboardPanel?.applyPalette(palette)
        quickMenuPanel?.applyPalette(palette)
        textEditingPanel?.applyPalette(palette)
        schemeSwitcherPanel?.applyPalette(palette)
        expandedCandidatesPanel?.applyPalette(palette)
        resizeOverlay?.applyPalette(palette)
    }

    // ---- Engine Integration ----

    private fun bootstrapEngineAsync() {
        engineExecutor.execute {
            val result = runCatching {
                val dirs = AssetExtractor.ensureExtracted(this)
                val cfgVer = prefs.configVersion
                val resp = NativeEngine.init(
                    resourcesDir = dirs.resourcesDir.absolutePath,
                    userDataDir = dirs.userDataDir.absolutePath,
                    cacheDir = dirs.cacheDir.absolutePath,
                    contentId = dirs.contentId,
                    configJson = prefs.toEngineConfigJson(),
                )
                cfgVer to resp
            }
            mainHandler.post {
                result.onSuccess { (cfgVer, resp) ->
                    if (resp.ok) {
                        engineReady = true
                        appliedConfigVersion = cfgVer
                        candidateBar?.setStatusMessage(null)
                        applyEngineResponse(resp)
                    } else {
                        candidateBar?.setStatusMessage("初始化失败")
                        Toast.makeText(this, resp.error ?: "初始化失败", Toast.LENGTH_LONG).show()
                    }
                }.onFailure { err ->
                    candidateBar?.setStatusMessage("词库失败")
                    Toast.makeText(this, "词库准备失败: ${err.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun syncConfigIfChanged() {
        if (!engineReady) return
        val ver = prefs.configVersion
        if (ver == appliedConfigVersion) return
        appliedConfigVersion = ver
        val json = prefs.toEngineConfigJson()
        runEngine { NativeEngine.reconfigure(json) }
    }

    private fun runEngine(block: () -> EngineResponse) {
        engineExecutor.execute {
            val resp = runCatching(block).getOrNull() ?: return@execute
            mainHandler.post { applyEngineResponse(resp) }
        }
    }

    private fun applyEngineResponse(resp: EngineResponse) {
        val ic = currentInputConnection
        if (!resp.commit.isNullOrEmpty() && ic != null) {
            ic.commitText(resp.commit, 1)
            hadComposingInEditor = false
        }
        val filteredCandidates = GlyphFilter.filterRenderable(resp.state.candidates)
        currentState = resp.state.copy(candidates = filteredCandidates)
        if (ic != null) {
            if (currentState.composing) {
                ic.setComposingText(currentState.preedit.ifEmpty { currentState.editingText }, 1)
                hadComposingInEditor = true
            } else if (hadComposingInEditor) {
                ic.setComposingText("", 1)
                ic.finishComposingText()
                hadComposingInEditor = false
            }
        }
        candidateBar?.updateCandidates(currentState.preedit, currentState.candidates)
        if (currentState.candidates.isEmpty() && activeOverlay == ActiveOverlay.EXPANDED_CANDIDATES) {
            setOverlay(ActiveOverlay.NONE)
        } else if (activeOverlay == ActiveOverlay.EXPANDED_CANDIDATES) {
            expandedCandidatesPanel?.updateData(currentState.preedit, currentState.candidates, resetFilter = false)
        }
        refreshKeyboardRows()
    }

    private fun toggleEnglishMode() {
        commitPendingBeforeAction()
        setOverlay(ActiveOverlay.NONE)
        val nextEn = currentLayer != KeyboardLayer.ALPHA_EN
        currentLayer = if (nextEn) KeyboardLayer.ALPHA_EN else KeyboardLayer.ALPHA_ZH
        lastAlphaLayer = currentLayer
        shiftState = ShiftState.OFF
        if (engineReady) {
            runEngine { NativeEngine.setDedicatedEnglish(nextEn) }
        }
        refreshKeyboardRows()
    }

    private fun handleBackspaceAction() {
        if (engineReady && currentState.composing) {
            runEngine { NativeEngine.command(EngineCommands.BACKSPACE) }
        } else if (currentState.candidates.isNotEmpty()) {
            // Prediction candidates showing after commit: first Backspace clears prediction bar instead of deleting text!
            currentState = currentState.copy(candidates = emptyList())
            candidateBar?.updateCandidates("", emptyList())
            if (activeOverlay == ActiveOverlay.EXPANDED_CANDIDATES) {
                setOverlay(ActiveOverlay.NONE)
            }
            if (engineReady) {
                runEngine { NativeEngine.resetContext() }
            }
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
    }

    private fun handleKeyTap(key: KeySpec) {
        when (key.action) {
            KeyActionType.CHAR -> {
                val ch = key.primaryChar
                if (shiftState != ShiftState.OFF) {
                    val upper = ch.uppercaseChar().toString()
                    if (shiftState == ShiftState.SHIFT_ONCE) {
                        shiftState = ShiftState.OFF
                        refreshKeyboardRows()
                    }
                    commitPendingAndThen {
                        currentInputConnection?.commitText(upper, 1)
                    }
                } else if (passwordField || !engineReady) {
                    currentInputConnection?.commitText(ch.toString(), 1)
                } else {
                    runEngine { NativeEngine.inputChar(ch.lowercaseChar(), false) }
                }
            }

            KeyActionType.SHIFT -> {
                val now = SystemClock.uptimeMillis()
                shiftState = when (shiftState) {
                    ShiftState.OFF -> {
                        lastShiftTapTimeMs = now
                        ShiftState.SHIFT_ONCE
                    }
                    ShiftState.SHIFT_ONCE -> {
                        if (now - lastShiftTapTimeMs <= DOUBLE_TAP_SHIFT_MS) {
                            ShiftState.CAPS_LOCK
                        } else {
                            ShiftState.OFF
                        }
                    }
                    ShiftState.CAPS_LOCK -> ShiftState.OFF
                }
                refreshKeyboardRows()
            }

            KeyActionType.BACKSPACE -> handleBackspaceAction()

            KeyActionType.LAYER_SYMBOLS_1 -> {
                if (currentLayer == KeyboardLayer.ALPHA_ZH || currentLayer == KeyboardLayer.ALPHA_EN) {
                    lastAlphaLayer = currentLayer
                }
                setOverlay(ActiveOverlay.NONE)
                currentLayer = KeyboardLayer.SYMBOLS_1
                refreshKeyboardRows()
            }

            KeyActionType.LAYER_SYMBOLS_2 -> {
                currentLayer = KeyboardLayer.SYMBOLS_2
                refreshKeyboardRows()
            }

            KeyActionType.LAYER_ALPHA -> {
                currentLayer = lastAlphaLayer
                refreshKeyboardRows()
            }

            KeyActionType.EMOJI -> {
                commitPendingBeforeAction()
                setOverlay(ActiveOverlay.EMOJI)
            }

            KeyActionType.COMMA -> handleCommaTap()

            KeyActionType.PERIOD -> {
                if (currentLayer == KeyboardLayer.ALPHA_EN || passwordField || !engineReady) {
                    currentInputConnection?.commitText(".", 1)
                } else {
                    runEngine { NativeEngine.inputPunctuation('.') }
                }
            }

            KeyActionType.SPACE -> {
                if (engineReady && currentState.composing) {
                    runEngine { NativeEngine.command(EngineCommands.COMMIT_CANDIDATE) }
                } else {
                    currentInputConnection?.commitText(" ", 1)
                }
            }

            KeyActionType.ENTER -> {
                if (engineReady && currentState.composing) {
                    runEngine { NativeEngine.command(EngineCommands.COMMIT_RAW) }
                } else {
                    performEnterAction()
                }
            }

            KeyActionType.LITERAL -> {
                val text = key.longPressText.ifEmpty { key.label }
                commitPendingAndThen {
                    currentInputConnection?.commitText(text, 1)
                }
            }
        }
    }

    private fun handleCommaTap() {
        if (currentLayer == KeyboardLayer.ALPHA_EN || passwordField || !engineReady) {
            currentInputConnection?.commitText(",", 1)
            return
        }
        val shouldNarrow = currentState.composing &&
            prefs.scheme == LitePrefs.SCHEME_SHUANGPIN &&
            prefs.helpcodeEnabled &&
            prefs.directHelpcode &&
            prefs.commaNarrowing

        if (shouldNarrow) {
            runEngine { NativeEngine.inputChar('/', false) }
        } else {
            runEngine { NativeEngine.inputPunctuation(',') }
        }
    }

    private fun handleKeyLongPress(key: KeySpec) {
        if (key.action == KeyActionType.COMMA && currentLayer == KeyboardLayer.ALPHA_ZH && engineReady) {
            runEngine { NativeEngine.inputPunctuation(',') }
            return
        }
        val text = key.longPressText
        if (text.isNotEmpty()) {
            commitPendingAndThen {
                currentInputConnection?.commitText(text, 1)
            }
        }
    }

    private fun handleSpaceCursorMove(deltaSteps: Int) {
        if (currentState.composing) {
            val cmd = if (deltaSteps < 0) EngineCommands.MOVE_LEFT else EngineCommands.MOVE_RIGHT
            repeat(kotlin.math.abs(deltaSteps)) {
                runEngine { NativeEngine.command(cmd) }
            }
            return
        }
        val keyCode = if (deltaSteps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        repeat(kotlin.math.abs(deltaSteps)) {
            sendDownUpKeyEvents(keyCode)
        }
    }

    private fun handleBackspaceSwipeLeft() {
        if (engineReady && currentState.composing) {
            runEngine { NativeEngine.command(EngineCommands.CANCEL) }
            return
        }
        if (currentState.candidates.isNotEmpty()) {
            handleBackspaceAction()
            return
        }
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(24, 0)?.toString().orEmpty()
        if (before.isEmpty()) return
        val last = before.last()
        val delLen = if (last.isLetterOrDigit()) {
            before.takeLastWhile { it.isLetterOrDigit() }.length.coerceAtMost(16)
        } else {
            before.length.coerceAtMost(4)
        }
        ic.deleteSurroundingText(delLen, 0)
    }

    private fun selectCandidate(index: Int) {
        if (!engineReady) return
        setOverlay(ActiveOverlay.NONE)
        runEngine { NativeEngine.selectCandidate(index) }
    }

    private fun selectCandidateFirstChar(index: Int) {
        if (!engineReady) return
        setOverlay(ActiveOverlay.NONE)
        runEngine { NativeEngine.selectEdge(index, true) }
    }

    private fun commitPendingBeforeAction() {
        if (engineReady && currentState.composing) {
            runEngine { NativeEngine.finishComposition() }
        }
    }

    private fun commitPendingAndThen(afterCommit: () -> Unit) {
        if (engineReady && currentState.composing) {
            engineExecutor.execute {
                val resp = runCatching { NativeEngine.finishComposition() }.getOrNull()
                mainHandler.post {
                    if (resp != null) applyEngineResponse(resp)
                    afterCommit()
                }
            }
        } else {
            afterCommit()
        }
    }

    private fun performEnterAction() {
        val ic = currentInputConnection ?: return
        val handled = when (currentImeAction) {
            EditorInfo.IME_ACTION_SEARCH,
            EditorInfo.IME_ACTION_SEND,
            EditorInfo.IME_ACTION_GO,
            EditorInfo.IME_ACTION_DONE,
            EditorInfo.IME_ACTION_NEXT -> ic.performEditorAction(currentImeAction)

            else -> false
        }
        if (!handled) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    private fun setOverlay(target: ActiveOverlay) {
        removeDragGhost()
        activeOverlay = if (target == ActiveOverlay.EXPANDED_CANDIDATES && currentState.candidates.isEmpty()) {
            ActiveOverlay.NONE
        } else {
            target
        }

        val showKeyboardBehind = activeOverlay == ActiveOverlay.NONE || activeOverlay == ActiveOverlay.RESIZE
        val showQuickMenu = activeOverlay == ActiveOverlay.QUICK_MENU || activeOverlay == ActiveOverlay.QUICK_MENU_EDIT
        keyboardView?.visibility = if (showKeyboardBehind) View.VISIBLE else View.INVISIBLE
        emojiPanel?.visibility = if (activeOverlay == ActiveOverlay.EMOJI) View.VISIBLE else View.GONE
        clipboardPanel?.visibility = if (activeOverlay == ActiveOverlay.CLIPBOARD) View.VISIBLE else View.GONE
        quickMenuPanel?.visibility = if (showQuickMenu) View.VISIBLE else View.GONE
        textEditingPanel?.visibility = if (activeOverlay == ActiveOverlay.TEXT_EDIT) View.VISIBLE else View.GONE
        schemeSwitcherPanel?.visibility = if (activeOverlay == ActiveOverlay.SCHEME_SWITCHER) View.VISIBLE else View.GONE
        expandedCandidatesPanel?.visibility = if (activeOverlay == ActiveOverlay.EXPANDED_CANDIDATES) View.VISIBLE else View.GONE
        resizeOverlay?.visibility = if (activeOverlay == ActiveOverlay.RESIZE) View.VISIBLE else View.GONE

        candidateBar?.setExpanded(activeOverlay == ActiveOverlay.EXPANDED_CANDIDATES)
        val leftMode = when (activeOverlay) {
            ActiveOverlay.QUICK_MENU_EDIT -> CandidateBarView.LeftButtonMode.DONE_EDIT
            ActiveOverlay.QUICK_MENU -> CandidateBarView.LeftButtonMode.CLOSE
            else -> CandidateBarView.LeftButtonMode.MENU
        }
        candidateBar?.setToolbarMode(leftMode, activeOverlay == ActiveOverlay.QUICK_MENU_EDIT)

        if (activeOverlay != ActiveOverlay.NONE && activeOverlay != ActiveOverlay.EXPANDED_CANDIDATES) {
            candidateBar?.dismissPreeditPopup()
        }

        when (activeOverlay) {
            ActiveOverlay.EMOJI -> emojiPanel?.refreshRecent()
            ActiveOverlay.CLIPBOARD -> clipboardPanel?.refresh()
            ActiveOverlay.QUICK_MENU -> quickMenuPanel?.refresh(pinnedTools, isEditMode = false, isEnglishMode = currentLayer == KeyboardLayer.ALPHA_EN)
            ActiveOverlay.QUICK_MENU_EDIT -> quickMenuPanel?.refresh(pinnedTools, isEditMode = true, isEnglishMode = currentLayer == KeyboardLayer.ALPHA_EN)
            ActiveOverlay.TEXT_EDIT -> textEditingPanel?.resetState()
            ActiveOverlay.SCHEME_SWITCHER -> schemeSwitcherPanel?.refresh(currentLayer == KeyboardLayer.ALPHA_EN)
            ActiveOverlay.RESIZE -> resizeOverlay?.refreshInfo()
            ActiveOverlay.EXPANDED_CANDIDATES -> expandedCandidatesPanel?.updateData(currentState.preedit, currentState.candidates, resetFilter = true)
            ActiveOverlay.NONE -> {}
        }
    }

    private fun refreshKeyboardRows() {
        val kb = keyboardView ?: return
        val spaceLabel = if (currentLayer == KeyboardLayer.ALPHA_EN) {
            "English"
        } else {
            prefs.activeChineseSchemeLabel()
        }
        val (enterIconRes, enterLabel) = when (currentImeAction) {
            EditorInfo.IME_ACTION_SEARCH -> R.drawable.ic_key_search to ""
            EditorInfo.IME_ACTION_SEND -> R.drawable.ic_key_send to ""
            EditorInfo.IME_ACTION_DONE -> R.drawable.ic_key_done to ""
            EditorInfo.IME_ACTION_GO -> 0 to "前往"
            EditorInfo.IME_ACTION_NEXT -> 0 to "下一项"
            else -> R.drawable.ic_key_enter to ""
        }
        val showCommaNarrowHint = currentLayer == KeyboardLayer.ALPHA_ZH &&
            prefs.scheme == LitePrefs.SCHEME_SHUANGPIN &&
            prefs.helpcodeEnabled &&
            prefs.directHelpcode &&
            prefs.commaNarrowing

        kb.setRows(
            KeyboardModel.buildRows(
                layer = currentLayer,
                shiftState = shiftState,
                spaceLabel = spaceLabel,
                enterIconRes = enterIconRes,
                enterLabel = enterLabel,
                commaNarrowingHint = showCommaNarrowHint,
            )
        )
    }
}
