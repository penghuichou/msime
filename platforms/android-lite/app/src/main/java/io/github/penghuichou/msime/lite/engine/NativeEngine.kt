package io.github.penghuichou.msime.lite.engine

import org.json.JSONObject

data class CandidateItem(
    val index: Int,
    val word: String,
    val annotation: String,
    val displayText: String = "",
)

data class EngineState(
    val composing: Boolean = false,
    val preedit: String = "",
    val editingText: String = "",
    val dedicatedEnglish: Boolean = false,
    val scheme: String = "shuangpin",
    val localMode: String = LOCAL_MODE_NONE,
    val spellingSymbols: String = "",
    val rawAlnumJoinHint: Boolean = false,
    val candidates: List<CandidateItem> = emptyList(),
) {
    companion object {
        const val LOCAL_MODE_NONE = "none"
        const val LOCAL_MODE_EXPRESSION = "expression"
        const val LOCAL_MODE_CHAIZI = "chaizi"
    }
}

data class EngineResponse(
    val ok: Boolean,
    val handled: Boolean,
    val commit: String?,
    val error: String?,
    val state: EngineState,
)

object EngineCommands {
    const val BACKSPACE = 0
    const val COMMIT_CANDIDATE = 1
    const val COMMIT_RAW = 2
    const val CANCEL = 3
    const val MOVE_LEFT = 4
    const val MOVE_RIGHT = 5
    const val COMMIT_RAW_NO_LEARN = 14
}

object NativeEngine {
    init {
        System.loadLibrary("msime_lite_jni")
    }

    @JvmStatic
    private external fun nativeInit(
        resourcesDir: String,
        userDataDir: String,
        cacheDir: String,
        contentId: String,
        configJson: String,
    ): String

    @JvmStatic
    private external fun nativeReconfigure(configJson: String): String

    @JvmStatic
    private external fun nativeInputChar(ch: Int, shiftOnly: Boolean): String

    @JvmStatic
    private external fun nativeInputTouchChar(ch: Int, shiftOnly: Boolean, x: Float, y: Float): String

    @JvmStatic
    private external fun nativeSetKeyGeometry(geometryJson: String): String

    @JvmStatic
    private external fun nativePinCandidate(index: Int): String

    @JvmStatic
    private external fun nativeRemoveCandidate(index: Int): String

    @JvmStatic
    private external fun nativeBalancePairedPunctuation(opening: Int)

    @JvmStatic
    private external fun nativeInputPunctuation(ch: Int): String

    @JvmStatic
    private external fun nativeCommand(cmdId: Int): String

    @JvmStatic
    private external fun nativeSelectCandidate(index: Int): String

    @JvmStatic
    private external fun nativeSelectEdge(index: Int, firstChar: Boolean): String

    @JvmStatic
    private external fun nativeFinishComposition(): String

    @JvmStatic
    private external fun nativeSetDedicatedEnglish(enabled: Boolean): String

    @JvmStatic
    private external fun nativeEnterLocalMode(mode: String): String

    @JvmStatic
    private external fun nativeSyncContacts(namesJson: String): String

    @JvmStatic
    private external fun nativeClearContacts(): String

    @JvmStatic
    private external fun nativeResetContext(): String

    @JvmStatic
    private external fun nativeGetState(): String

    @JvmStatic
    private external fun nativeExportUserDictionary(destPath: String): String

    @JvmStatic
    private external fun nativeImportUserDictionary(srcPath: String): String

    @JvmStatic
    private external fun nativeShutdown()

    fun init(
        resourcesDir: String,
        userDataDir: String,
        cacheDir: String,
        contentId: String,
        configJson: String,
    ): EngineResponse = parse(nativeInit(resourcesDir, userDataDir, cacheDir, contentId, configJson))

    fun reconfigure(configJson: String): EngineResponse = parse(nativeReconfigure(configJson))

    fun inputChar(ch: Char, shiftOnly: Boolean = false): EngineResponse =
        parse(nativeInputChar(ch.code, shiftOnly))

    fun inputTouchChar(ch: Char, shiftOnly: Boolean = false, x: Float = -1f, y: Float = -1f): EngineResponse =
        parse(nativeInputTouchChar(ch.code, shiftOnly, x, y))

    fun setKeyGeometry(geometryJson: String): EngineResponse =
        parse(nativeSetKeyGeometry(geometryJson))

    fun pinCandidate(index: Int): EngineResponse =
        parse(nativePinCandidate(index))

    fun removeCandidate(index: Int): EngineResponse =
        parse(nativeRemoveCandidate(index))

    fun balancePairedPunctuation(opening: Char) =
        nativeBalancePairedPunctuation(opening.code)

    fun inputPunctuation(ch: Char): EngineResponse = parse(nativeInputPunctuation(ch.code))

    fun command(cmdId: Int): EngineResponse = parse(nativeCommand(cmdId))

    fun selectCandidate(index: Int): EngineResponse = parse(nativeSelectCandidate(index))

    fun selectEdge(index: Int, firstChar: Boolean): EngineResponse =
        parse(nativeSelectEdge(index, firstChar))

    fun finishComposition(): EngineResponse = parse(nativeFinishComposition())

    fun setDedicatedEnglish(enabled: Boolean): EngineResponse =
        parse(nativeSetDedicatedEnglish(enabled))

    fun enterLocalMode(mode: String): EngineResponse =
        parse(nativeEnterLocalMode(mode))

    fun syncContacts(namesJson: String): EngineResponse =
        parse(nativeSyncContacts(namesJson))

    fun clearContacts(): EngineResponse =
        parse(nativeClearContacts())

    fun resetContext(): EngineResponse = parse(nativeResetContext())

    fun getState(): EngineResponse = parse(nativeGetState())

    fun exportUserDictionary(destPath: String): EngineResponse =
        parse(nativeExportUserDictionary(destPath))

    fun importUserDictionary(srcPath: String): EngineResponse =
        parse(nativeImportUserDictionary(srcPath))

    fun shutdown() = nativeShutdown()

    private fun parse(rawJson: String): EngineResponse {
        val root = JSONObject(rawJson)
        val ok = root.optBoolean("ok", false)
        val handled = root.optBoolean("handled", false)
        val commit = if (root.isNull("commit")) null else root.optString("commit", null)
        val error = if (root.isNull("error")) null else root.optString("error", null)
        val stateObj = root.optJSONObject("state")
        val state = if (stateObj != null) {
            val candArr = stateObj.optJSONArray("candidates")
            val candidates = ArrayList<CandidateItem>(candArr?.length() ?: 0)
            if (candArr != null) {
                for (i in 0 until candArr.length()) {
                    val c = candArr.optJSONObject(i) ?: continue
                    candidates.add(
                        CandidateItem(
                            index = c.optInt("index", i),
                            word = c.optString("word", ""),
                            annotation = c.optString("annotation", ""),
                            displayText = c.optString("displayText", ""),
                        )
                    )
                }
            }
            EngineState(
                composing = stateObj.optBoolean("composing", false),
                preedit = stateObj.optString("preedit", ""),
                editingText = stateObj.optString("editingText", ""),
                dedicatedEnglish = stateObj.optBoolean("dedicatedEnglish", false),
                scheme = stateObj.optString("scheme", "shuangpin"),
                localMode = stateObj.optString("localMode", EngineState.LOCAL_MODE_NONE),
                spellingSymbols = stateObj.optString("spellingSymbols", ""),
                rawAlnumJoinHint = stateObj.optBoolean("rawAlnumJoinHint", false),
                candidates = candidates,
            )
        } else {
            EngineState()
        }
        return EngineResponse(ok, handled, commit, error, state)
    }
}
