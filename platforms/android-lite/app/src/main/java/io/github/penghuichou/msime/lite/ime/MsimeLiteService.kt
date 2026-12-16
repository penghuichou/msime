package io.github.penghuichou.msime.lite.ime

import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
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
import io.github.penghuichou.msime.lite.ui.GboardKeyboardView
import io.github.penghuichou.msime.lite.ui.KeyActionType
import io.github.penghuichou.msime.lite.ui.KeySpec
import io.github.penghuichou.msime.lite.ui.KeyboardLayer
import io.github.penghuichou.msime.lite.ui.KeyboardModel
import io.github.penghuichou.msime.lite.voice.VoiceInputLauncher
import java.util.concurrent.Executors

/**
 * MSIME Lite InputMethodService:
 * - Direct Rust msime-engine (Quanpin + Xiaohe Shuangpin + Xiaohe/Ziranma helpcodes)
 * - Material You Monet dynamic theming
 * - Gboard 26-key layout, gestures, ACTION_DOWN haptics & SoundPool audio
 * - Smart comma 4-code narrowing ('/') + long-press comma fallback
 * - One-tap Google Voice Typing integration
 */
class MsimeLiteService : InputMethodService() {

    private lateinit var prefs: LitePrefs
    private lateinit var feedback: FeedbackManager
    private lateinit var palette: MonetPalette

    private var rootLayout: LinearLayout? = null
    private var candidateBar: CandidateBarView? = null
    private var bodyFrame: FrameLayout? = null
    private var keyboardView: GboardKeyboardView? = null
    private var expandedDrawer: ScrollView? = null
    private var expandedGrid: GridLayout? = null

    private val engineExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var engineReady = false
    private var appliedConfigVersion = -1L

    private var currentLayer = KeyboardLayer.ALPHA_ZH
    private var lastAlphaLayer = KeyboardLayer.ALPHA_ZH
    private var shifted = false
    private var expandedCandidates = false
    private var currentState = EngineState()
    private var currentImeAction = EditorInfo.IME_ACTION_NONE
    private var passwordField = false

    override fun onCreate() {
        super.onCreate()
        prefs = LitePrefs(this)
        feedback = FeedbackManager(this, prefs)
        palette = MonetPalette.resolve(this)
        bootstrapEngineAsync()
    }

    override fun onDestroy() {
        super.onDestroy()
        feedback.release()
        engineExecutor.execute {
            runCatching { NativeEngine.shutdown() }
        }
        engineExecutor.shutdown()
    }

    override fun onCreateInputView(): View {
        palette = MonetPalette.resolve(this)
        val density = resources.displayMetrics.density

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.keyboardBg)
        }

        val topBar = CandidateBarView(this).apply {
            applyPalette(palette)
            updateToolbarState(prefs.scheme, prefs.helpcodeEnabled, prefs.directHelpcode)
            if (!engineReady) {
                setStatusMessage("正在准备词库...")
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
                    setCandidateDrawerExpanded(!expandedCandidates)
                }

                override fun onToggleScheme() {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    prefs.scheme = if (prefs.scheme == LitePrefs.SCHEME_SHUANGPIN) {
                        LitePrefs.SCHEME_QUANPIN
                    } else {
                        LitePrefs.SCHEME_SHUANGPIN
                    }
                    syncConfigIfChanged()
                    refreshKeyboardRows()
                    updateToolbarState(prefs.scheme, prefs.helpcodeEnabled, prefs.directHelpcode)
                }

                override fun onToggleDirectHelpcode() {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    if (!prefs.helpcodeEnabled) {
                        prefs.helpcodeEnabled = true
                        prefs.directHelpcode = true
                    } else {
                        prefs.directHelpcode = !prefs.directHelpcode
                    }
                    syncConfigIfChanged()
                    refreshKeyboardRows()
                    updateToolbarState(prefs.scheme, prefs.helpcodeEnabled, prefs.directHelpcode)
                }

                override fun onVoiceClick() {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    commitPendingBeforeAction()
                    VoiceInputLauncher.launch(this@MsimeLiteService)
                }

                override fun onSettingsClick() {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    val intent = Intent(this@MsimeLiteService, SettingsActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(intent)
                }

                override fun onHideKeyboardClick() {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    requestHideSelf(0)
                }
            }
        }

        val kb = GboardKeyboardView(this, prefs, feedback).apply {
            applyPalette(palette)
            listener = object : GboardKeyboardView.Listener {
                override fun onKeyTap(key: KeySpec) = handleKeyTap(key)
                override fun onKeyLongPress(key: KeySpec) = handleKeyLongPress(key)
                override fun onSpaceCursorMove(deltaSteps: Int) = handleSpaceCursorMove(deltaSteps)
                override fun onBackspaceSwipeLeft() = handleBackspaceSwipeLeft()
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

        val frame = FrameLayout(this).apply {
            addView(kb, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(drawer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }

        root.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        rootLayout = root
        candidateBar = topBar
        bodyFrame = frame
        keyboardView = kb
        expandedDrawer = drawer
        expandedGrid = grid

        refreshKeyboardRows()
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        applyLatestPalette()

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
        shifted = false
        setCandidateDrawerExpanded(false)

        syncConfigIfChanged()
        if (engineReady) {
            runEngine {
                NativeEngine.resetContext()
                NativeEngine.setDedicatedEnglish(currentLayer == KeyboardLayer.ALPHA_EN)
            }
        }
        keyboardView?.requestLayout()
        refreshKeyboardRows()
        candidateBar?.updateToolbarState(prefs.scheme, prefs.helpcodeEnabled, prefs.directHelpcode)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        setCandidateDrawerExpanded(false)
        if (engineReady) {
            engineExecutor.execute {
                runCatching { NativeEngine.resetContext() }
            }
        }
        currentState = EngineState()
        candidateBar?.updateCandidates("", emptyList())
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyLatestPalette()
    }

    private fun applyLatestPalette() {
        palette = MonetPalette.resolve(this)
        rootLayout?.setBackgroundColor(palette.keyboardBg)
        candidateBar?.applyPalette(palette)
        keyboardView?.applyPalette(palette)
        expandedDrawer?.setBackgroundColor(palette.keyboardBg)
        window?.window?.navigationBarColor = palette.keyboardBg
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
                    contentId = AssetExtractor.CONTENT_ID,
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
                        candidateBar?.setStatusMessage("引擎初始化失败")
                        Toast.makeText(this, resp.error ?: "初始化失败", Toast.LENGTH_LONG).show()
                    }
                }.onFailure { err ->
                    candidateBar?.setStatusMessage("词库加载失败")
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
        }
        currentState = resp.state
        if (ic != null) {
            if (currentState.composing) {
                ic.setComposingText(currentState.preedit.ifEmpty { currentState.editingText }, 1)
            } else {
                ic.finishComposingText()
            }
        }
        candidateBar?.updateCandidates(currentState.preedit, currentState.candidates)
        if (!currentState.composing && expandedCandidates) {
            setCandidateDrawerExpanded(false)
        } else if (expandedCandidates) {
            populateExpandedDrawer(currentState.candidates)
        }
        refreshKeyboardRows()
    }

    private fun handleKeyTap(key: KeySpec) {
        when (key.action) {
            KeyActionType.CHAR -> {
                val ch = key.primaryChar
                if (passwordField || !engineReady || currentLayer == KeyboardLayer.ALPHA_EN) {
                    if (passwordField || !engineReady) {
                        currentInputConnection?.commitText(ch.toString(), 1)
                    } else {
                        runEngine { NativeEngine.inputChar(ch, false) }
                    }
                } else {
                    runEngine { NativeEngine.inputChar(ch, shifted) }
                }
                if (shifted) {
                    shifted = false
                    refreshKeyboardRows()
                }
            }

            KeyActionType.SHIFT -> {
                shifted = !shifted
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
                setCandidateDrawerExpanded(false)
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

            KeyActionType.LANG_TOGGLE -> {
                commitPendingBeforeAction()
                val nextEn = currentLayer != KeyboardLayer.ALPHA_EN
                currentLayer = if (nextEn) KeyboardLayer.ALPHA_EN else KeyboardLayer.ALPHA_ZH
                lastAlphaLayer = currentLayer
                shifted = false
                if (engineReady) {
                    runEngine { NativeEngine.setDedicatedEnglish(nextEn) }
                }
                refreshKeyboardRows()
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
                commitPendingBeforeAction()
                currentInputConnection?.commitText(text, 1)
            }
        }
    }

    /**
     * Smart comma behavior:
     * - Idle: emits '，' (or ',' in English).
     * - Composing + Shuangpin + Direct Helpcode + Comma Narrowing ON:
     *   maps comma directly to msime-engine's native '/' (DIRECT_HELPCODE_SLASH) for 4-code narrowing!
     * - Otherwise while composing: commits top candidate + '，'.
     */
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
            // Long-press comma while composing: commit top candidate + Chinese comma '，'
            runEngine { NativeEngine.inputPunctuation(',') }
            return
        }
        val text = key.longPressText
        if (text.isNotEmpty()) {
            commitPendingBeforeAction()
            currentInputConnection?.commitText(text, 1)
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
        // Delete trailing word/clause segment
        var delLen = 1
        val last = before.last()
        if (last.isLetterOrDigit()) {
            delLen = before.takeLastWhile { it.isLetterOrDigit() }.length.coerceAtMost(16)
        } else {
            delLen = before.length.coerceAtMost(4)
        }
        ic.deleteSurroundingText(delLen, 0)
    }

    private fun selectCandidate(index: Int) {
        if (!engineReady) return
        setCandidateDrawerExpanded(false)
        runEngine { NativeEngine.selectCandidate(index) }
    }

    private fun selectCandidateFirstChar(index: Int) {
        if (!engineReady) return
        setCandidateDrawerExpanded(false)
        runEngine { NativeEngine.selectEdge(index, true) }
    }

    private fun commitPendingBeforeAction() {
        if (engineReady && currentState.composing) {
            runEngine { NativeEngine.finishComposition() }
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

    private fun setCandidateDrawerExpanded(expand: Boolean) {
        expandedCandidates = expand && currentState.candidates.isNotEmpty()
        candidateBar?.setExpanded(expandedCandidates)
        expandedDrawer?.visibility = if (expandedCandidates) View.VISIBLE else View.GONE
        keyboardView?.visibility = if (expandedCandidates) View.INVISIBLE else View.VISIBLE
        if (expandedCandidates) {
            populateExpandedDrawer(currentState.candidates)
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
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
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
        val spaceLabel = when (currentLayer) {
            KeyboardLayer.ALPHA_EN -> "English"
            else -> if (prefs.scheme == LitePrefs.SCHEME_QUANPIN) "全拼" else "小鹤"
        }
        val enterLabel = when (currentImeAction) {
            EditorInfo.IME_ACTION_SEARCH -> "搜索"
            EditorInfo.IME_ACTION_SEND -> "发送"
            EditorInfo.IME_ACTION_GO -> "前往"
            EditorInfo.IME_ACTION_DONE -> "完成"
            EditorInfo.IME_ACTION_NEXT -> "下一项"
            else -> "↵"
        }
        val showCommaNarrowHint = currentLayer == KeyboardLayer.ALPHA_ZH &&
            prefs.scheme == LitePrefs.SCHEME_SHUANGPIN &&
            prefs.helpcodeEnabled &&
            prefs.directHelpcode &&
            prefs.commaNarrowing

        kb.setRows(
            KeyboardModel.buildRows(
                layer = currentLayer,
                shifted = shifted,
                spaceLabel = spaceLabel,
                enterLabel = enterLabel,
                commaNarrowingHint = showCommaNarrowHint,
            )
        )
    }
}
