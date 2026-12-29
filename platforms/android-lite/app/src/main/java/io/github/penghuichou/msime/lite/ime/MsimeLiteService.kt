package io.github.penghuichou.msime.lite.ime

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.net.Uri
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
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import io.github.penghuichou.msime.lite.R
import io.github.penghuichou.msime.lite.contacts.ContactsNameReader
import io.github.penghuichou.msime.lite.engine.AssetExtractor
import io.github.penghuichou.msime.lite.engine.CandidateItem
import io.github.penghuichou.msime.lite.engine.EngineCommands
import io.github.penghuichou.msime.lite.engine.EngineResponse
import io.github.penghuichou.msime.lite.engine.EngineState
import io.github.penghuichou.msime.lite.engine.NativeEngine
import io.github.penghuichou.msime.lite.feedback.FeedbackManager
import io.github.penghuichou.msime.lite.prefs.ClipboardEntry
import io.github.penghuichou.msime.lite.prefs.LitePrefs
import io.github.penghuichou.msime.lite.settings.SettingsActivity
import io.github.penghuichou.msime.lite.theme.MonetPalette
import io.github.penghuichou.msime.lite.ui.CandidateActionPopup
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
import io.github.penghuichou.msime.lite.ui.KeyboardPickerDialog
import io.github.penghuichou.msime.lite.ui.QuickMenuPanelView
import io.github.penghuichou.msime.lite.ui.ResizeOverlayView
import io.github.penghuichou.msime.lite.ui.SchemeSwitcherPanelView
import io.github.penghuichou.msime.lite.ui.ShiftState
import io.github.penghuichou.msime.lite.ui.TextEditingPanelView
import io.github.penghuichou.msime.lite.ui.ToolbarTool
import io.github.penghuichou.msime.lite.voice.VoiceInputLauncher
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * MSIME Lite InputMethodService:
 * - Gboard-faithful customizable 5-slot top toolbar with in-window drag-and-drop editing
 * - Custom themes (Monet / Dark-Light override / Solid presets / Custom photo background)
 * - One-handed left/right layout, spatial touch-coordinate autocorrect, paired punctuation auto-close,
 *   auto CJK-ASCII spacing (盘古之白), double-space period, candidate Pin/Delete popup, and frequency tuning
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
        private const val DOUBLE_SPACE_PERIOD_MS = 450L
        private const val CLIP_SUGGESTION_MAX_AGE_MS = 15L * 60_000L
        private const val MAX_CLIPBOARD_IMAGE_BYTES = 12 * 1024 * 1024

        private val PAIRED_ZH = mapOf(
            "“" to "”",
            "‘" to "’",
            "（" to "）",
            "《" to "》",
            "【" to "】",
            "「" to "」",
            "(" to ")",
            "[" to "]",
            "{" to "}",
        )
        private val PAIRED_EN = mapOf(
            "\"" to "\"",
            "'" to "'",
            "(" to ")",
            "[" to "]",
            "{" to "}",
            "<" to ">",
        )
        private val ALL_PAIRS: Set<Pair<String, String>> =
            (PAIRED_ZH.entries + PAIRED_EN.entries).map { it.key to it.value }.toSet()
    }

    private lateinit var prefs: LitePrefs
    private lateinit var feedback: FeedbackManager
    private lateinit var palette: MonetPalette
    private lateinit var candidateActionPopup: CandidateActionPopup
    private lateinit var keyboardPickerDialog: KeyboardPickerDialog
    private var clipboardManager: ClipboardManager? = null

    private var imeContainer: FrameLayout? = null
    private var bgImageView: ImageView? = null
    private var bgScrimView: View? = null
    private var leftOneHandedStrip: LinearLayout? = null
    private var rightOneHandedStrip: LinearLayout? = null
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

    private var cachedBgBitmap: Bitmap? = null
    private var cachedBgStamp: Long = -1L

    private var pinnedTools: MutableList<ToolbarTool> = ToolbarTool.DEFAULT_PINNED.toMutableList()
    private var drawerTools: MutableList<ToolbarTool> =
        ToolbarTool.sanitizeDrawerOrder(emptyList(), ToolbarTool.DEFAULT_PINNED).toMutableList()
    private var dragGhostView: View? = null
    private var draggingTool: ToolbarTool? = null
    private var draggingFromSlot: Int = -1
    private var lastHighlightedDropSlot: Int = -1
    private var lastHighlightedDrawerTool: ToolbarTool? = null

    private val engineExecutor = Executors.newSingleThreadExecutor()
    private val clipboardExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeClipboardSuggestion: ClipboardEntry? = null
    private var cachedClipThumbBitmap: Bitmap? = null

    @Volatile
    private var engineReady = false
    private var appliedConfigVersion = -1L
    private var latestGeometryJson: String? = null

    private var currentLayer = KeyboardLayer.ALPHA_ZH
    private var lastAlphaLayer = KeyboardLayer.ALPHA_ZH
    private var shiftState = ShiftState.OFF
    private var lastShiftTapTimeMs = 0L
    private var lastIdleSpaceTimeMs = 0L
    private var hadComposingInEditor = false
    private var lastComposingTextInEditor = ""
    private var tempEnglishActive = false
    private var enteredNumpadForVMode = false
    private var pendingEnAutoSpace = false
    private var currentEditorPackage = ""
    private var currentEditorFieldId = 0
    private var currentEditorInputType = 0
    private var currentEditorImeOptions = 0
    private var activeOverlay = ActiveOverlay.NONE
    private var currentState = EngineState()
    private var currentImeAction = EditorInfo.IME_ACTION_NONE
    private var passwordField = false
    private var asciiPreferred = false
    private var numericField = false
    private var dateTimeField = false
    private var userEnglishPreferred: Boolean? = null
    private var lastNavInsetBottom = 0
    private var lastNavInsetLeft = 0
    private var lastNavInsetRight = 0

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        captureCurrentClipboard(showSuggestionIfFresh = true)
    }

    override fun onCreate() {
        super.onCreate()
        prefs = LitePrefs(this)
        feedback = FeedbackManager(this, prefs)
        palette = MonetPalette.resolve(this)
        candidateActionPopup = CandidateActionPopup(this)
        keyboardPickerDialog = KeyboardPickerDialog(this, feedback)
        reloadToolOrders()
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        runCatching { clipboardManager?.addPrimaryClipChangedListener(clipListener) }
        bootstrapEngineAsync()
    }

    override fun onDestroy() {
        super.onDestroy()
        candidateActionPopup.dismiss()
        keyboardPickerDialog.dismiss()
        runCatching { clipboardManager?.removePrimaryClipChangedListener(clipListener) }
        feedback.release()
        cachedBgBitmap?.recycle()
        cachedBgBitmap = null
        cachedClipThumbBitmap?.recycle()
        cachedClipThumbBitmap = null
        clipboardExecutor.shutdown()
        engineExecutor.execute {
            runCatching { NativeEngine.shutdown() }
        }
        engineExecutor.shutdown()
    }

    private fun resolveClipboardImageMime(desc: ClipDescription, uri: Uri): String? {
        val resolverType = runCatching { contentResolver.getType(uri) }.getOrNull()
        if (!resolverType.isNullOrBlank() && resolverType.startsWith("image/", ignoreCase = true) && resolverType != "image/*") {
            return resolverType.lowercase()
        }
        for (i in 0 until desc.mimeTypeCount) {
            val mime = desc.getMimeType(i)
            if (mime.startsWith("image/", ignoreCase = true) && mime != "image/*") {
                return mime.lowercase()
            }
        }
        if (desc.hasMimeType("image/*") || resolverType?.startsWith("image/", ignoreCase = true) == true) {
            return "image/png"
        }
        return null
    }

    private fun normalizeImageExtensionAndMime(rawMime: String): Pair<String, String> = when {
        rawMime.contains("jpeg") || rawMime.contains("jpg") -> "jpg" to "image/jpeg"
        rawMime.contains("webp") -> "webp" to "image/webp"
        rawMime.contains("gif") -> "gif" to "image/gif"
        else -> "png" to "image/png"
    }

    private fun decodeSmallThumbnail(file: File, maxPx: Int = 96): Bitmap? = runCatching {
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
        if (maxDim <= 0) return null
        var sample = 1
        while (maxDim / (sample * 2) >= maxPx) {
            sample *= 2
        }
        BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }
        )
    }.getOrNull()

    private fun shouldShowClipboardSuggestion(entry: ClipboardEntry): Boolean {
        if (!prefs.clipboardSuggestionEnabled) return false
        if (entry.isImage && (!prefs.clipboardImageEnabled || passwordField || numericField)) return false
        if (currentState.composing || activeOverlay != ActiveOverlay.NONE) return false
        val key = entry.suggestionKey()
        if (key == prefs.lastConsumedClipKey) return false
        val ageMs = System.currentTimeMillis() - entry.timestampMs
        return ageMs in -60_000L..CLIP_SUGGESTION_MAX_AGE_MS
    }

    private fun dismissClipboardSuggestion(consume: Boolean) {
        val current = activeClipboardSuggestion
        if (consume && current != null) {
            prefs.lastConsumedClipKey = current.suggestionKey()
        }
        activeClipboardSuggestion = null
        candidateBar?.setClipboardSuggestion(null, null)
    }

    private fun captureCurrentClipboard(showSuggestionIfFresh: Boolean = true) {
        runCatching {
            val clip = clipboardManager?.primaryClip ?: return
            if (clip.itemCount <= 0) return
            val desc = clip.description
            val item = clip.getItemAt(0)
            val timestampMs = desc.timestamp.let { if (it > 0L) it else System.currentTimeMillis() }
            val sensitive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                (desc.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true)

            val uri = item.uri
            val imageMime = if (uri != null) resolveClipboardImageMime(desc, uri) else null
            if (uri != null && imageMime != null) {
                if (!prefs.clipboardImageEnabled) return
                val (ext, normalizedMime) = normalizeImageExtensionAndMime(imageMime)
                clipboardExecutor.execute {
                    val saved = runCatching {
                        val bytes = contentResolver.openInputStream(uri)?.use { input ->
                            val out = ByteArrayOutputStream()
                            val buf = ByteArray(16 * 1024)
                            var total = 0
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                total += n
                                if (total > MAX_CLIPBOARD_IMAGE_BYTES) return@use null
                                out.write(buf, 0, n)
                            }
                            out.toByteArray()
                        } ?: return@runCatching null
                        if (bytes.isEmpty()) return@runCatching null
                        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
                        val hash = digest.joinToString("") { "%02x".format(it) }.take(16)
                        val dir = LitePrefs.clipboardImagesDir(this)
                        val file = File(dir, "clip_$hash.$ext")
                        if (!file.isFile) {
                            FileOutputStream(file).use { it.write(bytes) }
                        }
                        val entry = prefs.recordClipboardImage(
                            contentHash = hash,
                            imageFileName = file.name,
                            mimeType = normalizedMime,
                            timestampMs = timestampMs,
                            sensitive = sensitive,
                        )
                        val thumb = decodeSmallThumbnail(file, 96)
                        entry to thumb
                    }.getOrNull() ?: return@execute

                    mainHandler.post {
                        val (entry, thumb) = saved
                        if (activeOverlay == ActiveOverlay.CLIPBOARD) {
                            clipboardPanel?.refresh()
                        }
                        if (showSuggestionIfFresh && shouldShowClipboardSuggestion(entry)) {
                            cachedClipThumbBitmap?.recycle()
                            cachedClipThumbBitmap = thumb
                            activeClipboardSuggestion = entry
                            candidateBar?.setClipboardSuggestion(entry, thumb)
                        } else {
                            thumb?.recycle()
                        }
                    }
                }
                return
            }

            val text = item.coerceToText(this)?.toString().orEmpty()
            if (text.isNotBlank()) {
                val entry = prefs.recordClipboardText(text, timestampMs, sensitive) ?: return
                if (activeOverlay == ActiveOverlay.CLIPBOARD) {
                    clipboardPanel?.refresh()
                }
                if (showSuggestionIfFresh && shouldShowClipboardSuggestion(entry)) {
                    activeClipboardSuggestion = entry
                    candidateBar?.setClipboardSuggestion(entry, null)
                }
            }
        }
    }

    private fun pasteClipboardImage(entry: ClipboardEntry) {
        val ic = currentInputConnection ?: return
        val file = File(LitePrefs.clipboardImagesDir(this), entry.imageFileName)
        if (!file.isFile) {
            Toast.makeText(this, "图片已过期或不存在", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = runCatching {
            FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        }.getOrNull()
        if (uri == null) {
            Toast.makeText(this, "无法读取剪贴板图片", Toast.LENGTH_SHORT).show()
            return
        }
        val mime = entry.mimeType.ifBlank { "image/png" }
        val contentInfo = InputContentInfo(
            uri,
            ClipDescription("Clipboard Image", arrayOf(mime)),
            null
        )
        val accepted = runCatching {
            ic.commitContent(contentInfo, InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
        }.getOrDefault(false)
        if (!accepted) {
            Toast.makeText(this, "当前输入框不支持直接粘贴图片", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreateInputView(): View {
        palette = MonetPalette.resolve(this)
        reloadToolOrders()

        configureEdgeToEdgeWindow()

        val outerContainer = FrameLayout(this).apply {
            setBackgroundColor(palette.keyboardBg)
        }

        val bgImg = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
        }
        val bgScrim = View(this).apply {
            visibility = View.GONE
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.keyboardBg)
        }

        val leftStrip = buildOneHandedStrip(isLeftSide = true)
        val rightStrip = buildOneHandedStrip(isLeftSide = false)

        val oneHandedRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            addView(leftStrip, LinearLayout.LayoutParams(dp(54), ViewGroup.LayoutParams.MATCH_PARENT))
            addView(root, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(rightStrip, LinearLayout.LayoutParams(dp(54), ViewGroup.LayoutParams.MATCH_PARENT))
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

                override fun onCandidateLongClick(anchor: View, item: CandidateItem) {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    showCandidateActions(anchor, item)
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
                    dismissClipboardSuggestion(consume = false)
                    setOverlay(ActiveOverlay.NONE)
                    commitPendingBeforeAction()
                    VoiceInputLauncher.launch(this@MsimeLiteService)
                }

                override fun onClipboardSuggestionClick(entry: ClipboardEntry) {
                    feedback.performFeedback(FeedbackManager.KeyZone.LETTER)
                    dismissClipboardSuggestion(consume = true)
                    commitPendingAndThen {
                        if (entry.isImage) {
                            pasteClipboardImage(entry)
                        } else {
                            currentInputConnection?.commitText(entry.text, 1)
                        }
                    }
                }

                override fun onClipboardSuggestionDismiss(entry: ClipboardEntry) {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    dismissClipboardSuggestion(consume = true)
                }
            }
        }

        val kb = GboardKeyboardView(this, prefs, feedback).apply {
            applyPalette(palette)
            listener = object : GboardKeyboardView.Listener {
                override fun onKeyTap(key: KeySpec, touchX: Float, touchY: Float) =
                    handleKeyTap(key, touchX, touchY)

                override fun onKeyLongPress(key: KeySpec) = handleKeyLongPress(key)
                override fun onSpaceCursorMove(deltaSteps: Int) = handleSpaceCursorMove(deltaSteps)
                override fun onSpaceLongPress() {
                    // 弹出 Pixel Material 3 Expressive 居中「键盘」选择器：MSIME Lite 中/英置顶，下方仅展示其他真实键盘
                    commitPendingBeforeAction()
                    val token = keyboardView?.windowToken ?: window?.window?.decorView?.windowToken
                    keyboardPickerDialog.show(
                        windowToken = token,
                        palette = palette,
                        isEnglish = lastAlphaLayer == KeyboardLayer.ALPHA_EN,
                        chineseSchemeLabel = prefs.activeChineseSchemeLabel(),
                        listener = object : KeyboardPickerDialog.Listener {
                            override fun onSelectChinese() {
                                applySchemeSelection(prefs.scheme, prefs.shuangpinProfile, englishMode = false)
                                setOverlay(ActiveOverlay.NONE)
                            }

                            override fun onSelectEnglish() {
                                applySchemeSelection(prefs.scheme, prefs.shuangpinProfile, englishMode = true)
                                setOverlay(ActiveOverlay.NONE)
                            }

                            override fun onSwitchToSystemIme(imeId: String) {
                                val switched = runCatching {
                                    switchInputMethod(imeId)
                                    true
                                }.getOrDefault(false)
                                if (!switched) {
                                    val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
                                    imm?.showInputMethodPicker()
                                }
                            }

                            override fun onOpenSystemImePicker() {
                                val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
                                imm?.showInputMethodPicker()
                            }

                            override fun onOpenSettings() {
                                setOverlay(ActiveOverlay.NONE)
                                val intent = Intent(this@MsimeLiteService, SettingsActivity::class.java).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                startActivity(intent)
                            }
                        }
                    )
                }

                override fun onBackspaceSwipeLeft() = handleBackspaceSwipeLeft()

                override fun onKeyGeometryChanged(geometryJson: String) {
                    latestGeometryJson = geometryJson
                    if (engineReady) {
                        engineExecutor.execute {
                            runCatching { NativeEngine.setKeyGeometry(geometryJson) }
                        }
                    }
                }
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
                    dismissClipboardSuggestion(consume = true)
                    commitPendingAndThen {
                        currentInputConnection?.commitText(text, 1)
                    }
                    setOverlay(ActiveOverlay.NONE)
                }

                override fun onPasteImage(entry: ClipboardEntry) {
                    dismissClipboardSuggestion(consume = true)
                    commitPendingAndThen {
                        pasteClipboardImage(entry)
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

                override fun onCandidateLongClick(anchor: View, item: CandidateItem) {
                    showCandidateActions(anchor, item)
                }

                override fun onBackspace() {
                    handleBackspaceAction()
                }

                override fun onEnter() {
                    if (engineReady && currentState.composing) {
                        val exitTemp = tempEnglishActive
                        if (exitTemp) tempEnglishActive = false
                        runEngine {
                            val resp = NativeEngine.command(EngineCommands.COMMIT_RAW)
                            if (exitTemp && !resp.state.composing) {
                                runCatching { NativeEngine.setDedicatedEnglish(false) }
                            }
                            resp
                        }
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

        outerContainer.addView(bgImg, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        outerContainer.addView(bgScrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        outerContainer.addView(oneHandedRow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        outerContainer.addView(resize, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        imeContainer = outerContainer
        bgImageView = bgImg
        bgScrimView = bgScrim
        leftOneHandedStrip = leftStrip
        rightOneHandedStrip = rightStrip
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

        applyCustomBackground()
        applyOneHandedLayout()
        applyRootBottomPadding()
        refreshKeyboardRows()
        ViewCompat.requestApplyInsets(outerContainer)
        return outerContainer
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildOneHandedStrip(isLeftSide: Boolean): LinearLayout {
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(24), dp(6), dp(12))
            visibility = View.GONE
        }
        val expandBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_one_handed_expand)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(9), dp(9), dp(9), dp(9))
            setOnClickListener {
                feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                prefs.oneHandedMode = LitePrefs.ONE_HANDED_OFF
                applyOneHandedLayout()
            }
        }
        val swapBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_one_handed_swap)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(9), dp(9), dp(9), dp(9))
            setOnClickListener {
                feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                prefs.oneHandedMode = if (isLeftSide) LitePrefs.ONE_HANDED_LEFT else LitePrefs.ONE_HANDED_RIGHT
                applyOneHandedLayout()
            }
        }
        strip.addView(expandBtn, LinearLayout.LayoutParams(dp(40), dp(40)).apply { bottomMargin = dp(18) })
        strip.addView(swapBtn, LinearLayout.LayoutParams(dp(40), dp(40)))
        return strip
    }

    private fun styleOneHandedStrip(strip: LinearLayout?) {
        if (strip == null) return
        for (i in 0 until strip.childCount) {
            val child = strip.getChildAt(i) as? ImageView ?: continue
            child.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(palette.keyFnBg)
            }
            child.setColorFilter(palette.keyText)
        }
    }

    private fun applyOneHandedLayout() {
        val mode = prefs.oneHandedMode
        leftOneHandedStrip?.visibility = if (mode == LitePrefs.ONE_HANDED_RIGHT) View.VISIBLE else View.GONE
        rightOneHandedStrip?.visibility = if (mode == LitePrefs.ONE_HANDED_LEFT) View.VISIBLE else View.GONE
        styleOneHandedStrip(leftOneHandedStrip)
        styleOneHandedStrip(rightOneHandedStrip)
        refreshQuickMenuPanel()
    }

    private fun applyCustomBackground() {
        val img = bgImageView ?: return
        val scrim = bgScrimView ?: return
        if (palette.hasCustomBgImage) {
            val file = LitePrefs.customBackgroundFile(this)
            if (file.isFile) {
                val stamp = file.lastModified()
                if (cachedBgBitmap == null || cachedBgStamp != stamp) {
                    cachedBgBitmap?.recycle()
                    cachedBgBitmap = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
                    cachedBgStamp = stamp
                }
                if (cachedBgBitmap != null) {
                    img.setImageBitmap(cachedBgBitmap)
                    img.visibility = View.VISIBLE
                    scrim.setBackgroundColor(palette.customBgScrimColor)
                    scrim.visibility = View.VISIBLE
                    imeContainer?.setBackgroundColor(Color.BLACK)
                    rootLayout?.setBackgroundColor(Color.TRANSPARENT)
                    return
                }
            }
        }
        img.visibility = View.GONE
        scrim.visibility = View.GONE
        imeContainer?.setBackgroundColor(palette.keyboardBg)
        rootLayout?.setBackgroundColor(palette.keyboardBg)
    }

    private fun showCandidateActions(anchor: View, item: CandidateItem) {
        candidateActionPopup.show(
            anchor = anchor,
            item = item,
            palette = palette,
            listener = object : CandidateActionPopup.Listener {
                override fun onPin(item: CandidateItem) {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    if (!engineReady) return
                    engineExecutor.execute {
                        val resp = runCatching { NativeEngine.pinCandidate(item.index) }.getOrNull() ?: return@execute
                        mainHandler.post {
                            applyEngineResponse(resp)
                            val msg = if (resp.handled) "已置顶「${item.word}」" else "该候选不支持置顶"
                            Toast.makeText(this@MsimeLiteService, msg, Toast.LENGTH_SHORT).show()
                        }
                    }
                }

                override fun onRemove(item: CandidateItem) {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    if (!engineReady) return
                    engineExecutor.execute {
                        val resp = runCatching { NativeEngine.removeCandidate(item.index) }.getOrNull() ?: return@execute
                        mainHandler.post {
                            applyEngineResponse(resp)
                            val msg = if (resp.handled) "已删除「${item.word}」" else "单字或系统项不支持删除"
                            Toast.makeText(this@MsimeLiteService, msg, Toast.LENGTH_SHORT).show()
                        }
                    }
                }

                override fun onFirstChar(item: CandidateItem) {
                    feedback.performFeedback(FeedbackManager.KeyZone.LETTER)
                    selectCandidateFirstChar(item.index)
                }
            }
        )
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
                    captureCurrentClipboard(showSuggestionIfFresh = false)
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

            ToolbarTool.ONE_HANDED -> {
                prefs.oneHandedMode = when (prefs.oneHandedMode) {
                    LitePrefs.ONE_HANDED_OFF -> LitePrefs.ONE_HANDED_RIGHT
                    LitePrefs.ONE_HANDED_RIGHT -> LitePrefs.ONE_HANDED_LEFT
                    else -> LitePrefs.ONE_HANDED_OFF
                }
                applyOneHandedLayout()
                setOverlay(ActiveOverlay.NONE)
            }

            ToolbarTool.INPUT_SCHEME -> {
                if (activeOverlay == ActiveOverlay.SCHEME_SWITCHER) {
                    setOverlay(ActiveOverlay.NONE)
                } else {
                    commitPendingBeforeAction()
                    setOverlay(ActiveOverlay.SCHEME_SWITCHER)
                }
            }

            ToolbarTool.LANG_TOGGLE -> {
                toggleEnglishMode()
            }

            ToolbarTool.TRADITIONAL -> {
                prefs.traditionalChinese = !prefs.traditionalChinese
                syncConfigIfChanged()
                refreshKeyboardRows()
                refreshQuickMenuPanel()
                val msg = if (prefs.traditionalChinese) "已切换为繁体输出" else "已切换为简体输出"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }

            ToolbarTool.NUM_CONVERT -> {
                enterLocalToolMode(EngineState.LOCAL_MODE_EXPRESSION)
            }

            ToolbarTool.CHAIZI -> {
                enterLocalToolMode(EngineState.LOCAL_MODE_CHAIZI)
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
                refreshQuickMenuPanel()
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
                refreshQuickMenuPanel()
                val msg = if (prefs.helpcodeEnabled && prefs.directHelpcode && prefs.commaNarrowing) "逗号四码收缩已开启" else "逗号四码收缩已关闭"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun performUndo() {
        if (engineReady && currentState.composing) {
            val exitTemp = tempEnglishActive
            if (exitTemp) tempEnglishActive = false
            runEngine {
                val resp = NativeEngine.command(EngineCommands.CANCEL)
                if (exitTemp && !resp.state.composing) {
                    runCatching { NativeEngine.setDedicatedEnglish(false) }
                }
                resp
            }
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

    private fun enterLocalToolMode(mode: String) {
        if (!engineReady) return
        dismissClipboardSuggestion(consume = false)
        setOverlay(ActiveOverlay.NONE)
        tempEnglishActive = false
        shiftState = ShiftState.OFF
        commitPendingAndThen {
            if (mode == EngineState.LOCAL_MODE_EXPRESSION) {
                if (currentLayer == KeyboardLayer.ALPHA_ZH || currentLayer == KeyboardLayer.ALPHA_EN) {
                    lastAlphaLayer = currentLayer
                }
                enteredNumpadForVMode = true
                currentLayer = KeyboardLayer.NUMPAD
            } else {
                enteredNumpadForVMode = false
                currentLayer = KeyboardLayer.ALPHA_ZH
                lastAlphaLayer = KeyboardLayer.ALPHA_ZH
            }
            refreshKeyboardRows()
            runEngine { NativeEngine.enterLocalMode(mode) }
        }
    }

    private fun isVModeActive(): Boolean =
        engineReady && currentState.localMode == EngineState.LOCAL_MODE_EXPRESSION

    private fun isChaiziActive(): Boolean =
        engineReady && currentState.localMode == EngineState.LOCAL_MODE_CHAIZI

    /**
     * V（数字/日期/单位换算）与 C（拆字反查）本地模式下的按键路由：
     * - V 模式仅放行数字、小数点、首位负号（负温度）、单位字母与分隔符 `'`，拦截纯算式运算符
     * - C 模式放行字母与部件分隔符 `'`
     */
    private fun tryRouteCharToLocalMode(ch: Char): Boolean {
        if (isVModeActive()) {
            val isAllowed = (ch in '0'..'9') ||
                ch == '.' ||
                ch == '\'' ||
                (ch in 'a'..'z') ||
                (ch in 'A'..'Z') ||
                (ch == '-' && currentState.editingText == "V")
            if (isAllowed) {
                val send = if (ch in 'A'..'Z') ch.lowercaseChar() else ch
                runEngine { NativeEngine.inputChar(send, false) }
                return true
            }
            if (ch in charArrayOf('+', '*', '/', '%', '^', '(', ')', '-')) {
                return true
            }
            return false
        }
        if (isChaiziActive()) {
            val isAllowed = (ch in 'a'..'z') ||
                (ch in 'A'..'Z') ||
                (ch == '\'' && currentState.spellingSymbols.contains('\''))
            if (isAllowed) {
                val send = if (ch in 'A'..'Z') ch.lowercaseChar() else ch
                runEngine { NativeEngine.inputChar(send, false) }
                return true
            }
            return false
        }
        return false
    }

    private fun applySchemeSelection(scheme: String, shuangpinProfile: String, englishMode: Boolean) {
        userEnglishPreferred = englishMode
        tempEnglishActive = false
        enteredNumpadForVMode = false
        if (englishMode) {
            currentLayer = KeyboardLayer.ALPHA_EN
            lastAlphaLayer = KeyboardLayer.ALPHA_EN
            if (engineReady) {
                runEngine { NativeEngine.setDedicatedEnglish(true) }
            }
        } else {
            prefs.scheme = scheme
            prefs.shuangpinProfile = shuangpinProfile
            if (!prefs.autoSpaceCjkEn) {
                trimPendingEnAutoSpaceIfNeeded(currentInputConnection)
            }
            currentLayer = KeyboardLayer.ALPHA_ZH
            lastAlphaLayer = KeyboardLayer.ALPHA_ZH
            syncConfigIfChanged()
            if (engineReady) {
                runEngine { NativeEngine.setDedicatedEnglish(false) }
            }
        }
        shiftState = ShiftState.OFF
        maybeAutoCapitalizeEnglish()
        refreshKeyboardRows()
    }

    // ---- Smart Commit: Auto CJK-ASCII Spacing (盘古之白) & Paired Punctuation Auto-Close ----

    private fun isHanChar(c: Char): Boolean {
        val code = c.code
        return (code in 0x4E00..0x9FFF) || (code in 0x3400..0x4DBF) || (code in 0xF900..0xFAFF)
    }

    private fun isAsciiDigit(c: Char): Boolean = c in '0'..'9'

    private fun isAsciiLetter(c: Char): Boolean =
        (c in 'a'..'z') || (c in 'A'..'Z')

    private fun isAutoSpaceTrimPunct(c: Char): Boolean =
        c in ",.!?;:)]}，。！？；：、）》】"

    /**
     * 拆分为两个独立规则：
     * - 汉字 ↔ 英文字母：由 `autoSpaceCjkEn` 控制
     * - 数字 ↔ 汉字 / 英文字母：由 `autoSpaceDigit` 控制
     */
    private fun needsAutoSpaceBetween(prev: Char, next: Char): Boolean {
        val cjkEn = (isHanChar(prev) && isAsciiLetter(next)) ||
            (isAsciiLetter(prev) && isHanChar(next))
        if (cjkEn) return prefs.autoSpaceCjkEn

        val digitOther = (isAsciiDigit(prev) && (isHanChar(next) || isAsciiLetter(next))) ||
            ((isHanChar(prev) || isAsciiLetter(prev)) && isAsciiDigit(next))
        if (digitOther) return prefs.autoSpaceDigit

        return false
    }

    private fun trimPendingEnAutoSpaceIfNeeded(ic: InputConnection?) {
        if (!pendingEnAutoSpace || hadComposingInEditor || ic == null) return
        val prev1 = runCatching { ic.getTextBeforeCursor(1, 0)?.toString() }.getOrNull()
        if (prev1 == " ") {
            runCatching { ic.deleteSurroundingText(1, 0) }
        }
        pendingEnAutoSpace = false
    }

    private fun findAutoClosePair(text: String, prevChar: Char?): Pair<String, String>? {
        if (text.length != 1) return null
        val isEn = currentLayer == KeyboardLayer.ALPHA_EN
        if (isEn) {
            if (!prefs.pairedPunctEn) return null
            // Avoid auto-closing apostrophe inside contractions like don't / I'm
            if (text == "'" && prevChar != null && prevChar.isLetter()) return null
            val close = PAIRED_EN[text] ?: return null
            return text to close
        } else {
            if (prefs.pairedPunctZh) {
                PAIRED_ZH[text]?.let { return text to it }
            }
            if (prefs.pairedPunctEn) {
                if (text == "'" && prevChar != null && prevChar.isLetter()) return null
                PAIRED_EN[text]?.let { return text to it }
            }
            return null
        }
    }

    private fun readPrevCharBeforeComposing(ic: android.view.inputmethod.InputConnection): Char? {
        val composingLen = if (hadComposingInEditor) lastComposingTextInEditor.length else 0
        val before = runCatching { ic.getTextBeforeCursor(composingLen + 1, 0)?.toString() }.getOrNull()
            ?: return null
        if (composingLen == 0) return before.lastOrNull()
        val stripped = if (before.endsWith(lastComposingTextInEditor)) {
            before.dropLast(composingLen)
        } else {
            before
        }
        return stripped.lastOrNull()
    }

    private fun commitTextSmart(
        rawText: String,
        allowAutoSpace: Boolean = true,
        allowPairedAutoClose: Boolean = false,
        allowEnPunctSpace: Boolean = false,
        appendEnTrailingSpace: Boolean = false,
    ) {
        val ic = currentInputConnection ?: return
        if (rawText.isEmpty()) return

        // 纯英文词尾自动补空格后：紧跟标点，或（关掉对应自动空格开关时）紧跟中文/数字，回删多余尾随空格
        val firstCh = rawText.first()
        val shouldTrimPendingSpace = pendingEnAutoSpace && !hadComposingInEditor && (
            isAutoSpaceTrimPunct(firstCh) ||
                (isHanChar(firstCh) && !prefs.autoSpaceCjkEn) ||
                (isAsciiDigit(firstCh) && !prefs.autoSpaceDigit)
            )
        if (shouldTrimPendingSpace) {
            val prev1 = runCatching { ic.getTextBeforeCursor(1, 0)?.toString() }.getOrNull()
            if (prev1 == " ") {
                runCatching { ic.deleteSurroundingText(1, 0) }
            }
        }
        pendingEnAutoSpace = false

        // 在批量编辑外部读取光标前文字，避免 Compose/Gemini 在 batchEdit 内读到过期快照或中断事务
        val prevChar = readPrevCharBeforeComposing(ic)

        if (allowPairedAutoClose) {
            val pair = findAutoClosePair(rawText, prevChar)
            if (pair != null) {
                runCatching { ic.beginBatchEdit() }
                try {
                    // commitText 会原子替换当前 composing 区域，禁止前置 setComposingText("", 1)
                    runCatching { ic.commitText(pair.first, 1) }
                    runCatching { ic.commitText(pair.second, 0) }
                    hadComposingInEditor = false
                    lastComposingTextInEditor = ""
                } finally {
                    runCatching { ic.endBatchEdit() }
                }
                if (engineReady && (pair.first == "“" || pair.first == "‘")) {
                    val openingAscii = if (pair.first == "“") '"' else '\''
                    engineExecutor.execute {
                        runCatching { NativeEngine.balancePairedPunctuation(openingAscii) }
                    }
                }
                return
            }
        }

        var out = rawText
        val prependEnWordSpace = allowAutoSpace &&
            currentLayer == KeyboardLayer.ALPHA_ZH &&
            prefs.enAutoSpaceAfterWord &&
            !passwordField &&
            !asciiPreferred &&
            prevChar != null &&
            isAsciiLetter(prevChar) &&
            isAsciiLetter(rawText.first())
        if (allowAutoSpace && !passwordField && !asciiPreferred && prevChar != null) {
            if (prependEnWordSpace || needsAutoSpaceBetween(prevChar, rawText.first())) {
                out = " $rawText"
            }
        }
        if (allowEnPunctSpace && currentLayer == KeyboardLayer.ALPHA_EN && prefs.enSpaceAfterPunct && !passwordField && !asciiPreferred) {
            if (rawText.length == 1 && rawText[0] in charArrayOf(',', '.', '!', '?', ';', ':')) {
                out = "$out "
            }
        }
        // 仅在纯英文键盘下向词尾附带尾随空格；中文键盘下的英文词改由下一输入按开关决定是否前置空格，彻底避免关闭中英自动空格后串扰
        val didAppendEnSpace = appendEnTrailingSpace &&
            currentLayer == KeyboardLayer.ALPHA_EN &&
            prefs.enAutoSpaceAfterWord &&
            !passwordField &&
            !asciiPreferred &&
            out.isNotEmpty() &&
            isAsciiLetter(out.last())
        if (didAppendEnSpace) {
            out = "$out "
        }
        // 单次 commitText 直接替换已有组字区并提交，不先清 composing，完全兼容 Jetpack Compose 与 Gemini 输入框
        runCatching { ic.commitText(out, 1) }
        hadComposingInEditor = false
        lastComposingTextInEditor = ""
        pendingEnAutoSpace = didAppendEnSpace
    }

    private fun maybeAutoCapitalizeEnglish() {
        if (currentLayer != KeyboardLayer.ALPHA_EN || !prefs.englishAutoCapitalize || passwordField || asciiPreferred) {
            return
        }
        if (shiftState != ShiftState.OFF) return
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(4, 0)?.toString().orEmpty()
        val atStart = before.isEmpty() || before.endsWith('\n')
        val lastNonSpace = before.trimEnd().lastOrNull()
        val afterSentenceEnd = before.endsWith(' ') && lastNonSpace != null && lastNonSpace in ".!?"
        if (atStart || afterSentenceEnd) {
            shiftState = ShiftState.SHIFT_ONCE
            refreshKeyboardRows()
        }
    }

    // ---- In-window Drag & Drop for Toolbar & Drawer Customization ----

    private fun reloadToolOrders() {
        pinnedTools = ToolbarTool.sanitizePinned(prefs.toolbarToolIds).toMutableList()
        drawerTools = ToolbarTool.sanitizeDrawerOrder(prefs.drawerToolOrderIds, pinnedTools).toMutableList()
    }

    private fun refreshQuickMenuPanel(isEditMode: Boolean = activeOverlay == ActiveOverlay.QUICK_MENU_EDIT) {
        quickMenuPanel?.refresh(
            pinned = pinnedTools,
            drawerOrder = drawerTools,
            isEditMode = isEditMode,
            isEnglishMode = lastAlphaLayer == KeyboardLayer.ALPHA_EN,
        )
    }

    private fun beginToolDrag(tool: ToolbarTool, fromSlot: Int, rawX: Float, rawY: Float) {
        val container = imeContainer ?: return
        removeDragGhost()

        draggingTool = tool
        draggingFromSlot = fromSlot
        lastHighlightedDropSlot = -1
        lastHighlightedDrawerTool = null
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

        if (hitSlot >= 0) {
            if (lastHighlightedDrawerTool != null) {
                lastHighlightedDrawerTool = null
                quickMenuPanel?.setHighlightedDrawerTool(null)
            }
            return
        }

        // 手指位于抽屉区域时，支持贴边自动翻页及目标胶囊实时高亮（支持抽屉内排序与工具栏→抽屉互换）
        if (quickMenuPanel?.maybeAutoFlipPageForDrag(rawX, rawY) == true) {
            feedback.performFeedback(FeedbackManager.KeyZone.SLIDE_TICK)
        }
        val hitDrawer = quickMenuPanel?.findHoveredDrawerTool(rawX, rawY)?.takeIf { it != draggingTool }
        if (hitDrawer != lastHighlightedDrawerTool) {
            lastHighlightedDrawerTool = hitDrawer
            quickMenuPanel?.setHighlightedDrawerTool(hitDrawer)
            if (hitDrawer != null) {
                feedback.performFeedback(FeedbackManager.KeyZone.SLIDE_TICK)
            }
        }
    }

    private fun endToolDrag(rawX: Float, rawY: Float, cancelled: Boolean) {
        val tool = draggingTool
        val fromSlot = draggingFromSlot
        val hitSlot = if (cancelled) -1 else findHoveredToolbarSlot(rawX, rawY)
        val hitDrawer = if (cancelled || hitSlot >= 0) {
            null
        } else {
            quickMenuPanel?.findHoveredDrawerTool(rawX, rawY)?.takeIf { it != tool }
        }
        val droppedInDrawerArea = !cancelled &&
            hitSlot < 0 &&
            quickMenuPanel?.getDrawerBoundsOnScreen()?.contains(rawX.toInt(), rawY.toInt()) == true

        removeDragGhost()
        draggingTool = null
        draggingFromSlot = -1
        lastHighlightedDropSlot = -1
        lastHighlightedDrawerTool = null
        candidateBar?.setHighlightedDropSlot(-1)
        candidateBar?.setDraggingSlot(-1)
        quickMenuPanel?.setHighlightedDrawerTool(null)
        quickMenuPanel?.setDraggingTool(null)

        if (cancelled || tool == null) return

        var changed = false
        if (hitSlot in pinnedTools.indices) {
            if (fromSlot in pinnedTools.indices) {
                // 工具栏内部左右排序
                if (fromSlot != hitSlot) {
                    val moved = pinnedTools.removeAt(fromSlot)
                    pinnedTools.add(hitSlot, moved)
                    changed = true
                }
            } else {
                // 抽屉 → 工具栏：替换目标槽位，原工具栏图标放回抽屉中被拖走的位置
                val displaced = pinnedTools[hitSlot]
                pinnedTools[hitSlot] = tool
                val drawerIdx = drawerTools.indexOf(tool)
                if (drawerIdx >= 0) {
                    drawerTools[drawerIdx] = displaced
                } else {
                    drawerTools.add(0, displaced)
                }
                changed = true
            }
        } else if (hitDrawer != null) {
            if (fromSlot in pinnedTools.indices) {
                // 工具栏 → 抽屉指定胶囊：双向互换位置
                val drawerIdx = drawerTools.indexOf(hitDrawer)
                pinnedTools[fromSlot] = hitDrawer
                if (drawerIdx >= 0) {
                    drawerTools[drawerIdx] = tool
                } else {
                    drawerTools.add(0, tool)
                }
                changed = true
            } else {
                // 抽屉内部拖拽排序（含跨页排序）
                val fromIdx = drawerTools.indexOf(tool)
                val toIdx = drawerTools.indexOf(hitDrawer)
                if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
                    val moved = drawerTools.removeAt(fromIdx)
                    drawerTools.add(toIdx, moved)
                    changed = true
                }
            }
        } else if (fromSlot in pinnedTools.indices && droppedInDrawerArea && drawerTools.isNotEmpty()) {
            // 工具栏图标拖放到抽屉空白处：与抽屉首位功能互换，将原工具栏图标移入抽屉末尾
            val replacement = drawerTools.removeAt(0)
            pinnedTools[fromSlot] = replacement
            drawerTools.add(tool)
            changed = true
        }

        if (changed) {
            drawerTools = ToolbarTool.sanitizeDrawerOrder(drawerTools.map { it.id }, pinnedTools).toMutableList()
            prefs.toolbarToolIds = pinnedTools.map { it.id }
            prefs.drawerToolOrderIds = drawerTools.map { it.id }
            // 延迟到当前 ACTION_UP 触摸分发完全结束后再重建视图树，彻底避免 ViewGroup 触摸目标被同步移除引发异常
            mainHandler.post {
                feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                candidateBar?.setPinnedTools(pinnedTools)
                refreshQuickMenuPanel()
            }
        }
    }

    private fun persistAndRefreshToolbar() {
        prefs.toolbarToolIds = pinnedTools.map { it.id }
        prefs.drawerToolOrderIds = drawerTools.map { it.id }
        feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
        candidateBar?.setPinnedTools(pinnedTools)
        refreshQuickMenuPanel()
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

    private fun isEnglishSubtype(subtype: InputMethodSubtype?): Boolean {
        if (subtype == null) return false
        val extra = subtype.extraValue.orEmpty()
        if (extra.contains("mode=en")) return true
        val locale = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            subtype.languageTag.ifEmpty {
                @Suppress("DEPRECATION")
                subtype.locale
            }
        } else {
            @Suppress("DEPRECATION")
            subtype.locale
        }
        return locale.startsWith("en", ignoreCase = true)
    }

    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype?) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        val wantEn = isEnglishSubtype(newSubtype)
        userEnglishPreferred = wantEn
        lastAlphaLayer = if (wantEn) KeyboardLayer.ALPHA_EN else KeyboardLayer.ALPHA_ZH
        if (!numericField) {
            if (!wantEn && !prefs.autoSpaceCjkEn) {
                trimPendingEnAutoSpaceIfNeeded(currentInputConnection)
            }
            currentLayer = lastAlphaLayer
            shiftState = ShiftState.OFF
            tempEnglishActive = false
            enteredNumpadForVMode = false
            setOverlay(ActiveOverlay.NONE)
            if (engineReady) {
                runEngine {
                    NativeEngine.resetContext()
                    NativeEngine.setDedicatedEnglish(wantEn)
                }
            }
            maybeAutoCapitalizeEnglish()
            refreshKeyboardRows()
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        applyLatestPalette()
        applyOneHandedLayout()
        applyRootBottomPadding()
        syncFixedBodyHeight()
        candidateBar?.setCandidateFontSizeSp(prefs.candidateFontSizeSp)
        reloadToolOrders()
        candidateBar?.setPinnedTools(pinnedTools)

        val nextPkg = info?.packageName.orEmpty()
        val nextFieldId = info?.fieldId ?: 0
        val nextInputType = info?.inputType ?: 0
        val nextImeOpts = info?.imeOptions ?: 0
        val sameEditorRestart = restarting &&
            nextPkg == currentEditorPackage &&
            nextFieldId == currentEditorFieldId &&
            nextInputType == currentEditorInputType &&
            nextImeOpts == currentEditorImeOptions

        currentEditorPackage = nextPkg
        currentEditorFieldId = nextFieldId
        currentEditorInputType = nextInputType
        currentEditorImeOptions = nextImeOpts

        val inputType = nextInputType
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        val cls = inputType and InputType.TYPE_MASK_CLASS
        val isNumberClass = cls == InputType.TYPE_CLASS_NUMBER
        val isPhoneClass = cls == InputType.TYPE_CLASS_PHONE
        val isDateTimeClass = cls == InputType.TYPE_CLASS_DATETIME
        numericField = isNumberClass || isPhoneClass || isDateTimeClass
        dateTimeField = isDateTimeClass

        passwordField = (cls == InputType.TYPE_CLASS_TEXT && (
            variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            )) || (isNumberClass && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        asciiPreferred = passwordField || numericField || (
            cls == InputType.TYPE_CLASS_TEXT && (
                variation == InputType.TYPE_TEXT_VARIATION_URI ||
                    variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
                )
            )
        keyboardView?.suppressPopupPreview = passwordField

        val imeOpts = info?.imeOptions ?: 0
        val noEnterAction = (imeOpts and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        val isMultiLine = cls == InputType.TYPE_CLASS_TEXT &&
            (inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        val rawAction = imeOpts and EditorInfo.IME_MASK_ACTION
        currentImeAction = if (noEnterAction || (isMultiLine && rawAction == EditorInfo.IME_ACTION_DONE)) {
            EditorInfo.IME_ACTION_NONE
        } else {
            rawAction
        }

        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        val preferEn = userEnglishPreferred ?: isEnglishSubtype(imm?.currentInputMethodSubtype)
        lastAlphaLayer = if (asciiPreferred || preferEn) KeyboardLayer.ALPHA_EN else KeyboardLayer.ALPHA_ZH
        currentLayer = when {
            isPhoneClass -> KeyboardLayer.PHONE_PAD
            isNumberClass || isDateTimeClass -> KeyboardLayer.NUMPAD
            else -> lastAlphaLayer
        }

        // 同一输入框因布局/按钮变化触发 restartInput（如 Gemini / Compose 动态输入栏）时，若输入框内仍保留组字文本，保留当前引擎会话
        val retainComposingAcrossRestart = sameEditorRestart && currentState.composing && !numericField && !passwordField && run {
            val ic = currentInputConnection
            val expected = lastComposingTextInEditor
            if (ic != null && expected.isNotEmpty()) {
                val before = runCatching { ic.getTextBeforeCursor(expected.length, 0)?.toString() }.getOrNull()
                if (before == expected) {
                    val selEnd = info?.initialSelEnd ?: -1
                    if (selEnd >= expected.length && selEnd == info?.initialSelStart) {
                        runCatching { ic.setComposingRegion(selEnd - expected.length, selEnd) }
                    }
                    true
                } else {
                    false
                }
            } else {
                false
            }
        }

        if (!retainComposingAcrossRestart) {
            shiftState = ShiftState.OFF
            tempEnglishActive = false
            enteredNumpadForVMode = false
            pendingEnAutoSpace = false
            lastIdleSpaceTimeMs = 0L
            hadComposingInEditor = false
            lastComposingTextInEditor = ""
            setOverlay(ActiveOverlay.NONE)
            dismissClipboardSuggestion(consume = false)

            syncConfigIfChanged()
            if (engineReady) {
                runEngine {
                    NativeEngine.resetContext()
                    NativeEngine.setDedicatedEnglish(currentLayer == KeyboardLayer.ALPHA_EN)
                }
            }
            maybeAutoCapitalizeEnglish()
            mainHandler.post { captureCurrentClipboard(showSuggestionIfFresh = true) }
        } else {
            hadComposingInEditor = true
            syncConfigIfChanged()
        }
        refreshKeyboardRows()
        imeContainer?.let { ViewCompat.requestApplyInsets(it) }
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        removeDragGhost()
        candidateActionPopup.dismiss()
        keyboardPickerDialog.dismiss()
        candidateBar?.dismissPreeditPopup()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        removeDragGhost()
        candidateActionPopup.dismiss()
        keyboardPickerDialog.dismiss()
        setOverlay(ActiveOverlay.NONE)
        dismissClipboardSuggestion(consume = false)
        candidateBar?.dismissPreeditPopup()
        if (engineReady) {
            engineExecutor.execute {
                runCatching { NativeEngine.resetContext() }
            }
        }
        currentState = EngineState()
        hadComposingInEditor = false
        lastComposingTextInEditor = ""
        tempEnglishActive = false
        enteredNumpadForVMode = false
        pendingEnAutoSpace = false
        shiftState = ShiftState.OFF
        lastIdleSpaceTimeMs = 0L
        candidateBar?.updateCandidates("", emptyList())
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyLatestPalette()
    }

    private fun applyLatestPalette() {
        palette = MonetPalette.resolve(this)
        configureEdgeToEdgeWindow()
        applyCustomBackground()
        styleOneHandedStrip(leftOneHandedStrip)
        styleOneHandedStrip(rightOneHandedStrip)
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
                latestGeometryJson?.let { runCatching { NativeEngine.setKeyGeometry(it) } }
                if (prefs.contactsNameEnabled) {
                    if (ContactsNameReader.hasPermission(this)) {
                        val (count, namesJson) = ContactsNameReader.readChineseNamesJson(this)
                        runCatching { NativeEngine.syncContacts(namesJson) }
                        prefs.contactsSyncedCount = count
                    } else {
                        runCatching { NativeEngine.clearContacts() }
                        prefs.contactsNameEnabled = false
                        prefs.contactsSyncedCount = 0
                    }
                }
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
        val filteredCandidates = GlyphFilter.filterRenderable(resp.state.candidates)
        currentState = resp.state.copy(candidates = filteredCandidates)
        val nextComposingText = if (currentState.composing) {
            currentState.preedit.ifEmpty { currentState.editingText }
        } else {
            ""
        }

        if (ic != null) {
            val hasCommit = !resp.commit.isNullOrEmpty()
            val committedEnglishWord = hasCommit &&
                !currentState.composing &&
                currentState.localMode == EngineState.LOCAL_MODE_NONE &&
                resp.commit!!.all { it in 'a'..'z' || it in 'A'..'Z' || it == '\'' || it == '-' } &&
                isAsciiLetter(resp.commit!!.last())
            if (hasCommit && nextComposingText.isNotEmpty()) {
                pendingEnAutoSpace = false
                // 部分上屏并继续组字：合并为单次批量编辑，先 commitText 替换旧组字，再设置新组字
                val prevChar = readPrevCharBeforeComposing(ic)
                var out = resp.commit!!
                if (!passwordField && !asciiPreferred && prevChar != null) {
                    if (needsAutoSpaceBetween(prevChar, out.first())) {
                        out = " $out"
                    }
                }
                runCatching { ic.beginBatchEdit() }
                try {
                    runCatching { ic.commitText(out, 1) }
                    runCatching { ic.setComposingText(nextComposingText, 1) }
                    hadComposingInEditor = true
                    lastComposingTextInEditor = nextComposingText
                } finally {
                    runCatching { ic.endBatchEdit() }
                }
            } else if (hasCommit) {
                commitTextSmart(
                    rawText = resp.commit!!,
                    allowAutoSpace = true,
                    allowPairedAutoClose = false,
                    allowEnPunctSpace = false,
                    appendEnTrailingSpace = committedEnglishWord,
                )
            } else if (nextComposingText.isNotEmpty()) {
                pendingEnAutoSpace = false
                runCatching { ic.setComposingText(nextComposingText, 1) }
                hadComposingInEditor = true
                lastComposingTextInEditor = nextComposingText
            } else if (hadComposingInEditor) {
                runCatching { ic.beginBatchEdit() }
                try {
                    runCatching { ic.setComposingText("", 1) }
                    runCatching { ic.finishComposingText() }
                } finally {
                    runCatching { ic.endBatchEdit() }
                }
                hadComposingInEditor = false
                lastComposingTextInEditor = ""
            }
        }
        if (tempEnglishActive && !currentState.composing) {
            tempEnglishActive = false
            if (engineReady && currentLayer != KeyboardLayer.ALPHA_EN) {
                engineExecutor.execute {
                    runCatching { NativeEngine.setDedicatedEnglish(false) }
                }
            }
        }
        if (enteredNumpadForVMode && currentState.localMode == EngineState.LOCAL_MODE_NONE) {
            enteredNumpadForVMode = false
            if (!numericField && currentLayer != lastAlphaLayer) {
                currentLayer = lastAlphaLayer
            }
        }
        val emptyHint = when {
            currentState.candidates.isNotEmpty() -> ""
            currentState.localMode == EngineState.LOCAL_MODE_EXPRESSION ->
                "输数字/金额 · 2026.10.1 · 点ABC输单位(如5km)"
            currentState.localMode == EngineState.LOCAL_MODE_CHAIZI ->
                "输部件拼音反查生僻字，如 huohuohuo → 焱"
            else -> ""
        }
        candidateBar?.updateCandidates(currentState.preedit, currentState.candidates, emptyHint)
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
        if (!nextEn && !prefs.autoSpaceCjkEn) {
            trimPendingEnAutoSpaceIfNeeded(currentInputConnection)
        }
        userEnglishPreferred = nextEn
        tempEnglishActive = false
        enteredNumpadForVMode = false
        currentLayer = if (nextEn) KeyboardLayer.ALPHA_EN else KeyboardLayer.ALPHA_ZH
        lastAlphaLayer = currentLayer
        shiftState = ShiftState.OFF
        if (engineReady) {
            runEngine { NativeEngine.setDedicatedEnglish(nextEn) }
        }
        maybeAutoCapitalizeEnglish()
        refreshKeyboardRows()
    }

    private fun deleteTextBeforeCursor() {
        // Smart paired punctuation delete: if cursor is between an empty pair like (|), delete both!
        val ic = currentInputConnection
        if (ic != null && (prefs.pairedPunctZh || prefs.pairedPunctEn)) {
            val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
            val after = ic.getTextAfterCursor(1, 0)?.toString().orEmpty()
            if (before.length == 1 && after.length == 1 && (before to after) in ALL_PAIRS) {
                ic.deleteSurroundingText(1, 1)
                return
            }
        }
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    private fun clearPredictionCandidates() {
        currentState = currentState.copy(candidates = emptyList())
        candidateBar?.updateCandidates("", emptyList())
        if (activeOverlay == ActiveOverlay.EXPANDED_CANDIDATES) {
            setOverlay(ActiveOverlay.NONE)
        }
        if (engineReady) {
            runEngine { NativeEngine.resetContext() }
        }
    }

    private fun handleBackspaceAction() {
        lastIdleSpaceTimeMs = 0L
        pendingEnAutoSpace = false
        if (engineReady && currentState.composing) {
            val exitTemp = tempEnglishActive && currentState.editingText.length <= 1
            if (exitTemp) tempEnglishActive = false
            runEngine {
                val resp = NativeEngine.command(EngineCommands.BACKSPACE)
                if (exitTemp && !resp.state.composing) {
                    runCatching { NativeEngine.setDedicatedEnglish(false) }
                }
                resp
            }
        } else if (currentState.candidates.isNotEmpty()) {
            clearPredictionCandidates()
            if (prefs.backspaceDeleteWithPrediction) {
                deleteTextBeforeCursor()
            }
        } else {
            deleteTextBeforeCursor()
        }
    }

    private fun handleCharKeyTap(ch: Char, touchX: Float, touchY: Float) {
        pendingEnAutoSpace = false
        if (passwordField || !engineReady) {
            val out = if (shiftState != ShiftState.OFF) ch.uppercaseChar() else ch.lowercaseChar()
            if (shiftState == ShiftState.SHIFT_ONCE) {
                shiftState = ShiftState.OFF
                refreshKeyboardRows()
            }
            currentInputConnection?.commitText(out.toString(), 1)
            return
        }

        if (isVModeActive() || isChaiziActive()) {
            if (shiftState == ShiftState.SHIFT_ONCE) {
                shiftState = ShiftState.OFF
                refreshKeyboardRows()
            }
            if (tryRouteCharToLocalMode(ch)) return
        }

        val isShifted = shiftState != ShiftState.OFF
        val isEnglishLayer = currentLayer == KeyboardLayer.ALPHA_EN

        // 1) 纯英文模式：无论是否按 Shift，全部送入英文组字以保留首字母大写与完整单词候选
        if (isEnglishLayer) {
            val letter = if (isShifted) ch.uppercaseChar() else ch.lowercaseChar()
            if (shiftState == ShiftState.SHIFT_ONCE) {
                shiftState = ShiftState.OFF
                refreshKeyboardRows()
            }
            runEngine { NativeEngine.inputTouchChar(letter, false, touchX, touchY) }
            return
        }

        // 2) 中文模式已在临时英文组字中：继续保留大小写送入英文组字（支持 GitHub / API 等）
        if (tempEnglishActive) {
            val letter = if (isShifted) ch.uppercaseChar() else ch.lowercaseChar()
            if (shiftState == ShiftState.SHIFT_ONCE) {
                shiftState = ShiftState.OFF
                refreshKeyboardRows()
            }
            runEngine { NativeEngine.inputTouchChar(letter, false, touchX, touchY) }
            return
        }

        // 3) 中文模式按下 Shift + 字母
        if (isShifted) {
            val upper = ch.uppercaseChar()
            if (shiftState == ShiftState.SHIFT_ONCE) {
                shiftState = ShiftState.OFF
                refreshKeyboardRows()
            }
            if (prefs.shiftTempEnglish) {
                tempEnglishActive = true
                val hadChineseComposing = currentState.composing
                engineExecutor.execute {
                    val finishResp = if (hadChineseComposing) {
                        runCatching { NativeEngine.finishComposition() }.getOrNull()
                    } else {
                        null
                    }
                    runCatching { NativeEngine.setDedicatedEnglish(true) }
                    val nextResp = runCatching {
                        NativeEngine.inputTouchChar(upper, false, touchX, touchY)
                    }.getOrNull()
                    mainHandler.post {
                        if (finishResp != null && !finishResp.commit.isNullOrEmpty()) {
                            commitTextSmart(finishResp.commit, allowAutoSpace = true)
                        }
                        if (nextResp != null) {
                            applyEngineResponse(nextResp)
                        }
                    }
                }
            } else {
                commitPendingAndThen {
                    commitTextSmart(upper.toString(), allowAutoSpace = true)
                }
            }
            return
        }

        // 4) 中文模式常规小写字母输入
        val lower = ch.lowercaseChar()
        runEngine { NativeEngine.inputTouchChar(lower, false, touchX, touchY) }
    }

    private fun handleKeyTap(key: KeySpec, touchX: Float, touchY: Float) {
        if (activeClipboardSuggestion != null) {
            dismissClipboardSuggestion(consume = true)
        }
        if (key.action != KeyActionType.SPACE) {
            lastIdleSpaceTimeMs = 0L
        }
        when (key.action) {
            KeyActionType.CHAR -> handleCharKeyTap(key.primaryChar, touchX, touchY)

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

            KeyActionType.LAYER_NUMPAD -> {
                setOverlay(ActiveOverlay.NONE)
                currentLayer = KeyboardLayer.NUMPAD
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
                if (tryRouteCharToLocalMode('.')) return
                if (currentLayer == KeyboardLayer.ALPHA_EN || passwordField || !engineReady) {
                    commitTextSmart(".", allowAutoSpace = false, allowEnPunctSpace = true)
                    maybeAutoCapitalizeEnglish()
                } else if (tempEnglishActive) {
                    commitTempEnglishThenPunctuation('.')
                } else {
                    runEngine { NativeEngine.inputPunctuation('.') }
                }
            }

            KeyActionType.SPACE -> handleSpaceTap()

            KeyActionType.ENTER -> {
                if (isVModeActive() || isChaiziActive()) {
                    val cmd = if (currentState.candidates.isNotEmpty()) {
                        EngineCommands.COMMIT_CANDIDATE
                    } else {
                        EngineCommands.CANCEL
                    }
                    runEngine { NativeEngine.command(cmd) }
                } else if (engineReady && currentState.composing) {
                    val exitTemp = tempEnglishActive
                    if (exitTemp) tempEnglishActive = false
                    runEngine {
                        val resp = NativeEngine.command(EngineCommands.COMMIT_RAW)
                        if (exitTemp && !resp.state.composing) {
                            runCatching { NativeEngine.setDedicatedEnglish(false) }
                        }
                        resp
                    }
                } else {
                    performEnterAction()
                    maybeAutoCapitalizeEnglish()
                }
            }

            KeyActionType.LITERAL -> {
                val text = key.label.ifEmpty { key.longPressText }
                if (text.length == 1 && tryRouteCharToLocalMode(text[0])) {
                    return
                }
                if (tryCommitAlnumJoinWithDigit(text)) {
                    return
                }
                val isPadLayer = currentLayer == KeyboardLayer.NUMPAD || currentLayer == KeyboardLayer.PHONE_PAD
                commitPendingAndThen {
                    commitTextSmart(
                        rawText = text,
                        allowAutoSpace = !isPadLayer || (!numericField && !passwordField),
                        allowPairedAutoClose = !isPadLayer,
                        allowEnPunctSpace = !isPadLayer,
                    )
                    if (prefs.autoSwitchAfterApostrophe &&
                        (currentLayer == KeyboardLayer.SYMBOLS_1 || currentLayer == KeyboardLayer.SYMBOLS_2) &&
                        (text == "'" || text == "’")
                    ) {
                        currentLayer = lastAlphaLayer
                        refreshKeyboardRows()
                    }
                    if (text == "!" || text == "?") {
                        maybeAutoCapitalizeEnglish()
                    }
                }
            }
        }
    }

    private fun handleSpaceTap() {
        pendingEnAutoSpace = false
        if (engineReady && currentState.composing) {
            lastIdleSpaceTimeMs = 0L
            val exitTemp = tempEnglishActive
            if (exitTemp) tempEnglishActive = false
            runEngine {
                val resp = NativeEngine.command(EngineCommands.COMMIT_CANDIDATE)
                if (exitTemp && !resp.state.composing) {
                    runCatching { NativeEngine.setDedicatedEnglish(false) }
                }
                resp
            }
            return
        }
        val ic = currentInputConnection ?: return
        if (currentLayer == KeyboardLayer.NUMPAD || currentLayer == KeyboardLayer.PHONE_PAD || numericField) {
            ic.commitText(" ", 1)
            return
        }
        val now = SystemClock.uptimeMillis()
        if (prefs.doubleSpacePeriod && !passwordField && !asciiPreferred && (now - lastIdleSpaceTimeMs <= DOUBLE_SPACE_PERIOD_MS)) {
            val before2 = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
            if (before2.length == 2 && before2[1] == ' ' && !before2[0].isWhitespace() && before2[0] !in ".。!！?？,，") {
                ic.deleteSurroundingText(1, 0)
                val replacement = if (currentLayer == KeyboardLayer.ALPHA_EN) ". " else "。"
                ic.commitText(replacement, 1)
                lastIdleSpaceTimeMs = 0L
                maybeAutoCapitalizeEnglish()
                return
            }
        }
        ic.commitText(" ", 1)
        lastIdleSpaceTimeMs = now
        maybeAutoCapitalizeEnglish()
    }

    private fun commitTempEnglishThenPunctuation(punct: Char) {
        tempEnglishActive = false
        engineExecutor.execute {
            val finishResp = runCatching { NativeEngine.finishComposition() }.getOrNull()
            runCatching { NativeEngine.setDedicatedEnglish(false) }
            val punctResp = runCatching { NativeEngine.inputPunctuation(punct) }.getOrNull()
            mainHandler.post {
                if (finishResp != null && !finishResp.commit.isNullOrEmpty()) {
                    commitTextSmart(finishResp.commit, allowAutoSpace = true)
                }
                if (punctResp != null) {
                    applyEngineResponse(punctResp)
                }
            }
        }
    }

    private fun handleCommaTap() {
        if ((isVModeActive() || isChaiziActive()) && currentState.spellingSymbols.contains('\'')) {
            runEngine { NativeEngine.inputChar('\'', false) }
            return
        }
        if (currentLayer == KeyboardLayer.ALPHA_EN || passwordField || !engineReady) {
            commitTextSmart(",", allowAutoSpace = false, allowEnPunctSpace = true)
            return
        }
        if (tempEnglishActive) {
            commitTempEnglishThenPunctuation(',')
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

    /**
     * 组字态下输入数字（如顶排下滑/上滑/长按 0-9 或数字键）时：
     * 若当前处于临时英文/纯英文模式，或当前字母串拼不成完整中文拼音（如 ipv + 4、web + 3、h + 265、rtx + 5090），
     * 直接将原始字母串与数字无缝拼接上屏，无需先按回车，且字母与数字间不插入空格。
     */
    private fun tryCommitAlnumJoinWithDigit(digitText: String): Boolean {
        if (digitText.length != 1 || digitText[0] !in '0'..'9') return false
        if (!engineReady || !currentState.composing) return false
        if (currentState.localMode != EngineState.LOCAL_MODE_NONE) return false
        if (!currentState.rawAlnumJoinHint) return false
        val rawPrefix = currentState.editingText
        if (rawPrefix.isEmpty()) return false

        val joined = rawPrefix + digitText
        val exitTemp = tempEnglishActive
        if (exitTemp) tempEnglishActive = false
        // 同步清空本地组字快照，防止快速连续滑数字（如 h + 2 + 6 + 5）读到过期 editingText
        currentState = currentState.copy(
            composing = false,
            preedit = "",
            editingText = "",
            rawAlnumJoinHint = false,
            candidates = emptyList(),
        )
        candidateBar?.updateCandidates("", emptyList())
        if (activeOverlay == ActiveOverlay.EXPANDED_CANDIDATES) {
            setOverlay(ActiveOverlay.NONE)
        }
        commitTextSmart(
            rawText = joined,
            allowAutoSpace = true,
            allowPairedAutoClose = false,
            allowEnPunctSpace = false,
            appendEnTrailingSpace = false,
        )
        runEngine {
            val resp = NativeEngine.command(EngineCommands.CANCEL)
            if (exitTemp) {
                runCatching { NativeEngine.setDedicatedEnglish(false) }
            }
            resp
        }
        return true
    }

    private fun handleKeyLongPress(key: KeySpec) {
        if (key.action == KeyActionType.COMMA && currentLayer == KeyboardLayer.ALPHA_ZH && engineReady) {
            if (tempEnglishActive) {
                commitTempEnglishThenPunctuation(',')
            } else {
                runEngine { NativeEngine.inputPunctuation(',') }
            }
            return
        }
        val text = key.longPressText
        if (text.isNotEmpty()) {
            if (text.length == 1 && tryRouteCharToLocalMode(text[0])) {
                return
            }
            if (tryCommitAlnumJoinWithDigit(text)) {
                return
            }
            val isPadLayer = currentLayer == KeyboardLayer.NUMPAD || currentLayer == KeyboardLayer.PHONE_PAD
            commitPendingAndThen {
                commitTextSmart(
                    rawText = text,
                    allowAutoSpace = !isPadLayer || (!numericField && !passwordField),
                    allowPairedAutoClose = !isPadLayer,
                    allowEnPunctSpace = !isPadLayer,
                )
                if (text == "!" || text == "?") {
                    maybeAutoCapitalizeEnglish()
                }
            }
        }
    }

    private fun handleSpaceCursorMove(deltaSteps: Int) {
        lastIdleSpaceTimeMs = 0L
        pendingEnAutoSpace = false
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
        lastIdleSpaceTimeMs = 0L
        if (engineReady && currentState.composing) {
            val exitTemp = tempEnglishActive
            if (exitTemp) tempEnglishActive = false
            runEngine {
                val resp = NativeEngine.command(EngineCommands.CANCEL)
                if (exitTemp && !resp.state.composing) {
                    runCatching { NativeEngine.setDedicatedEnglish(false) }
                }
                resp
            }
            return
        }
        if (currentState.candidates.isNotEmpty()) {
            clearPredictionCandidates()
            if (!prefs.backspaceDeleteWithPrediction) {
                return
            }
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
        val exitTemp = tempEnglishActive
        if (exitTemp) tempEnglishActive = false
        runEngine {
            val resp = NativeEngine.selectCandidate(index)
            if (exitTemp && !resp.state.composing) {
                runCatching { NativeEngine.setDedicatedEnglish(false) }
            }
            resp
        }
    }

    private fun selectCandidateFirstChar(index: Int) {
        if (!engineReady) return
        setOverlay(ActiveOverlay.NONE)
        runEngine { NativeEngine.selectEdge(index, true) }
    }

    private fun commitPendingBeforeAction() {
        if (engineReady && currentState.composing) {
            val exitTemp = tempEnglishActive
            if (exitTemp) tempEnglishActive = false
            runEngine {
                val resp = NativeEngine.finishComposition()
                if (exitTemp && !resp.state.composing) {
                    runCatching { NativeEngine.setDedicatedEnglish(false) }
                }
                resp
            }
        }
    }

    private fun commitPendingAndThen(afterCommit: () -> Unit) {
        if (engineReady && currentState.composing) {
            val exitTemp = tempEnglishActive
            if (exitTemp) tempEnglishActive = false
            engineExecutor.execute {
                val resp = runCatching { NativeEngine.finishComposition() }.getOrNull()
                if (exitTemp) {
                    runCatching { NativeEngine.setDedicatedEnglish(false) }
                }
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
        candidateActionPopup.dismiss()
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
            ActiveOverlay.QUICK_MENU -> refreshQuickMenuPanel(isEditMode = false)
            ActiveOverlay.QUICK_MENU_EDIT -> refreshQuickMenuPanel(isEditMode = true)
            ActiveOverlay.TEXT_EDIT -> textEditingPanel?.resetState()
            ActiveOverlay.SCHEME_SWITCHER -> schemeSwitcherPanel?.refresh(lastAlphaLayer == KeyboardLayer.ALPHA_EN)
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
            val base = prefs.activeChineseSchemeLabel()
            if (prefs.traditionalChinese) "$base·繁" else base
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
                isEnglishContext = lastAlphaLayer == KeyboardLayer.ALPHA_EN,
                numericFieldOnly = numericField,
                isDateTimeField = dateTimeField,
            )
        )
    }
}
