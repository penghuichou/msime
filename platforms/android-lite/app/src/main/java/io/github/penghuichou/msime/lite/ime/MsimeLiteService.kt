package io.github.penghuichou.msime.lite.ime

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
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
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import io.github.penghuichou.msime.lite.R
import io.github.penghuichou.msime.lite.engine.AssetExtractor
import io.github.penghuichou.msime.lite.engine.CandidateItem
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
import io.github.penghuichou.msime.lite.ui.GboardKeyboardView
import io.github.penghuichou.msime.lite.ui.KeyActionType
import io.github.penghuichou.msime.lite.ui.KeySpec
import io.github.penghuichou.msime.lite.ui.KeyboardLayer
import io.github.penghuichou.msime.lite.ui.KeyboardModel
import io.github.penghuichou.msime.lite.ui.QuickMenuPanelView
import io.github.penghuichou.msime.lite.ui.ResizeOverlayView
import io.github.penghuichou.msime.lite.ui.ShiftState
import io.github.penghuichou.msime.lite.voice.VoiceInputLauncher
import java.util.concurrent.Executors

/**
 * MSIME Lite InputMethodService:
 * - Fixed-height body frame locking Emoji, Clipboard, QuickMenu, and Candidate drawer to exact keyboard height
 * - Generous Edge-to-Edge bottom clearance above Pixel gesture/IME bar (matching Gboard)
 * - Direct Rust msime-engine (Quanpin + Xiaohe Shuangpin + Ziranma Shuangpin + Xiaohe/Ziranma helpcodes)
 * - Spacebar long-press scheme switcher + Gboard icon toolbar with local Clipboard
 */
class MsimeLiteService : InputMethodService() {

    private enum class ActiveOverlay {
        NONE,
        EMOJI,
        CLIPBOARD,
        QUICK_MENU,
        EXPANDED_CANDIDATES,
        RESIZE,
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
    private var resizeOverlay: ResizeOverlayView? = null
    private var expandedDrawer: ScrollView? = null
    private var expandedGrid: GridLayout? = null

    private val engineExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var engineReady = false
    private var appliedConfigVersion = -1L

    companion object {
        private const val DOUBLE_TAP_SHIFT_MS = 400L
    }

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
        val density = resources.displayMetrics.density

        configureEdgeToEdgeWindow()

        val outerContainer = FrameLayout(this).apply {
            setBackgroundColor(palette.keyboardBg)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.keyboardBg)
        }

        // Edge-to-Edge bottom clearance: lift keyboard cleanly above Pixel's ⌄ / 🌐 bar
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

                override fun onQuickMenuClick() {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    if (activeOverlay == ActiveOverlay.QUICK_MENU) {
                        setOverlay(ActiveOverlay.NONE)
                    } else {
                        setOverlay(ActiveOverlay.QUICK_MENU)
                    }
                }

                override fun onClipboardClick() {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    if (activeOverlay == ActiveOverlay.CLIPBOARD) {
                        setOverlay(ActiveOverlay.NONE)
                    } else {
                        captureCurrentClipboard()
                        setOverlay(ActiveOverlay.CLIPBOARD)
                    }
                }

                override fun onEmojiToolbarClick() {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    if (activeOverlay == ActiveOverlay.EMOJI) {
                        setOverlay(ActiveOverlay.NONE)
                    } else {
                        commitPendingBeforeAction()
                        setOverlay(ActiveOverlay.EMOJI)
                    }
                }

                override fun onLangToggleClick() {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    toggleEnglishMode()
                }

                override fun onSettingsClick() {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    val intent = Intent(this@MsimeLiteService, SettingsActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(intent)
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
                    setOverlay(ActiveOverlay.QUICK_MENU)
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
                override fun onSelectScheme(scheme: String, shuangpinProfile: String, englishMode: Boolean) {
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
                    setOverlay(ActiveOverlay.NONE)
                }

                override fun onSelectHelpcodeSchema(schema: String) {
                    prefs.helpcodeEnabled = true
                    prefs.helpcodeSchema = schema
                    syncConfigIfChanged()
                    refreshKeyboardRows()
                }

                override fun onToggleDirectHelpcode() {
                    if (!prefs.helpcodeEnabled) {
                        prefs.helpcodeEnabled = true
                        prefs.directHelpcode = true
                    } else {
                        prefs.directHelpcode = !prefs.directHelpcode
                    }
                    syncConfigIfChanged()
                    refreshKeyboardRows()
                }

                override fun onToggleCommaNarrowing() {
                    if (!prefs.helpcodeEnabled || !prefs.directHelpcode) {
                        prefs.helpcodeEnabled = true
                        prefs.directHelpcode = true
                        prefs.commaNarrowing = true
                    } else {
                        prefs.commaNarrowing = !prefs.commaNarrowing
                    }
                    syncConfigIfChanged()
                    refreshKeyboardRows()
                }

                override fun onStartResize() {
                    setOverlay(ActiveOverlay.RESIZE)
                }

                override fun onCloseQuickMenu() {
                    setOverlay(ActiveOverlay.NONE)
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

        val grid = GridLayout(this).apply {
            columnCount = 4
            setPadding((8 * density).toInt(), (6 * density).toInt(), (8 * density).toInt(), (8 * density).toInt())
        }
        val drawer = ScrollView(this).apply {
            visibility = View.GONE
            setBackgroundColor(palette.keyboardBg)
            addView(grid, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        // Lock bodyFrame to exact fixed keyboard height so ScrollView overlays NEVER expand full-screen!
        val fixedBodyHeight = kb.computeKeyboardHeightPx()
        val matchAll = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        val frame = FrameLayout(this).apply {
            addView(kb, FrameLayout.LayoutParams(matchAll))
            addView(emoji, FrameLayout.LayoutParams(matchAll))
            addView(clipboard, FrameLayout.LayoutParams(matchAll))
            addView(quickMenu, FrameLayout.LayoutParams(matchAll))
            addView(drawer, FrameLayout.LayoutParams(matchAll))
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
        resizeOverlay = resize
        expandedDrawer = drawer
        expandedGrid = grid

        applyRootBottomPadding()
        refreshKeyboardRows()
        ViewCompat.requestApplyInsets(outerContainer)
        return outerContainer
    }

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
        candidateBar?.dismissPreeditPopup()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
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
        resizeOverlay?.applyPalette(palette)
        expandedDrawer?.setBackgroundColor(palette.keyboardBg)
    }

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
        currentState = resp.state
        if (ic != null) {
            if (currentState.composing) {
                ic.setComposingText(currentState.preedit.ifEmpty { currentState.editingText }, 1)
                hadComposingInEditor = true
            } else if (hadComposingInEditor) {
                // Erase the editor's active composing span instead of committing stale preedit (e.g. after Backspace/Cancel)
                ic.setComposingText("", 1)
                ic.finishComposingText()
                hadComposingInEditor = false
            }
        }
        candidateBar?.updateCandidates(currentState.preedit, currentState.candidates)
        if (!currentState.composing && activeOverlay == ActiveOverlay.EXPANDED_CANDIDATES) {
            setOverlay(ActiveOverlay.NONE)
        } else if (activeOverlay == ActiveOverlay.EXPANDED_CANDIDATES) {
            populateExpandedDrawer(currentState.candidates)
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

            KeyActionType.BACKSPACE -> {
                if (engineReady && currentState.composing) {
                    runEngine { NativeEngine.command(EngineCommands.BACKSPACE) }
                } else {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                }
            }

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
        activeOverlay = if (target == ActiveOverlay.EXPANDED_CANDIDATES && currentState.candidates.isEmpty()) {
            ActiveOverlay.NONE
        } else {
            target
        }

        val showKeyboardBehind = activeOverlay == ActiveOverlay.NONE || activeOverlay == ActiveOverlay.RESIZE
        keyboardView?.visibility = if (showKeyboardBehind) View.VISIBLE else View.INVISIBLE
        emojiPanel?.visibility = if (activeOverlay == ActiveOverlay.EMOJI) View.VISIBLE else View.GONE
        clipboardPanel?.visibility = if (activeOverlay == ActiveOverlay.CLIPBOARD) View.VISIBLE else View.GONE
        quickMenuPanel?.visibility = if (activeOverlay == ActiveOverlay.QUICK_MENU) View.VISIBLE else View.GONE
        resizeOverlay?.visibility = if (activeOverlay == ActiveOverlay.RESIZE) View.VISIBLE else View.GONE
        expandedDrawer?.visibility = if (activeOverlay == ActiveOverlay.EXPANDED_CANDIDATES) View.VISIBLE else View.GONE
        candidateBar?.setExpanded(activeOverlay == ActiveOverlay.EXPANDED_CANDIDATES)

        if (activeOverlay != ActiveOverlay.NONE && activeOverlay != ActiveOverlay.EXPANDED_CANDIDATES) {
            candidateBar?.dismissPreeditPopup()
        }
        when (activeOverlay) {
            ActiveOverlay.EMOJI -> emojiPanel?.refreshRecent()
            ActiveOverlay.CLIPBOARD -> clipboardPanel?.refresh()
            ActiveOverlay.QUICK_MENU -> quickMenuPanel?.refresh(currentLayer == KeyboardLayer.ALPHA_EN)
            ActiveOverlay.RESIZE -> resizeOverlay?.refreshInfo()
            ActiveOverlay.EXPANDED_CANDIDATES -> populateExpandedDrawer(currentState.candidates)
            ActiveOverlay.NONE -> {}
        }
    }

    private fun populateExpandedDrawer(candidates: List<CandidateItem>) {
        val grid = expandedGrid ?: return
        val density = resources.displayMetrics.density
        grid.removeAllViews()
        for (item in candidates) {
            val cell = TextView(this).apply {
                text = if (item.annotation.isNotEmpty()) "${item.word} ${item.annotation}" else item.word
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, (prefs.candidateFontSizeSp - 2).coerceAtLeast(14).toFloat())
                setTextColor(palette.candidateText)
                setPadding((8 * density).toInt(), (10 * density).toInt(), (8 * density).toInt(), (10 * density).toInt())
                background = GradientDrawable().apply {
                    cornerRadius = 10f * density
                    setColor(palette.keyNormalBg)
                }
                setOnClickListener {
                    feedback.performFeedback(FeedbackManager.KeyZone.LETTER)
                    selectCandidate(item.index)
                }
                setOnLongClickListener {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    selectCandidateFirstChar(item.index)
                    true
                }
            }
            val lp = GridLayout.LayoutParams().apply {
                width = 0
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins((3 * density).toInt(), (3 * density).toInt(), (3 * density).toInt(), (3 * density).toInt())
            }
            grid.addView(cell, lp)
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
