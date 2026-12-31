package dev.patrickgold.florisboard.ime.smartbar

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.FlorisPreferenceModel
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.ime.keyboard.BoardShape
import dev.patrickgold.florisboard.ime.keyboard.KeyboardProfile
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickAction
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.ime.text.keyboard.rememberHotspotLit
import dev.patrickgold.florisboard.ime.voice.VoiceManager
import dev.patrickgold.florisboard.voiceManager
import dev.patrickgold.jetpref.datastore.model.observeAsState
import kotlinx.coroutines.launch
import org.florisboard.lib.compose.stringRes

/**
 * The quick menu: phone and keyboard switches in the smart bar itself, where the suggestions stand
 * while there is something to suggest. It never takes room from them and never covers the letters;
 * the overflow panel ([TextKeyData.TOGGLE_ACTIONS_OVERFLOW]) holds only what is not here.
 *
 * It shows by itself while the bar has nothing to say ([isIdle]), and on request at any time. The
 * next change to the text ends a request.
 */
internal object QuickMenu {
    enum class Page {
        KEYS,

        /** The boards to choose from, see [LayoutChoice]. Stays open, so that several can be tried. */
        LAYOUTS,
    }

    enum class Request { KEYS, LAYOUTS, SUGGESTIONS }

    /** How long the bar is empty in the middle of a text before the keys show; predictions need a moment. */
    const val QUIET_MS = 700L

    /** What was asked for by hand, or null to let the bar decide. */
    var request by mutableStateOf<Request?>(null)

    fun page(request: Request?, isIdle: Boolean): Page? = when (request) {
        Request.KEYS -> Page.KEYS
        Request.LAYOUTS -> Page.LAYOUTS
        Request.SUGGESTIONS -> null
        null -> if (isIdle) Page.KEYS else null
    }

    /**
     * Whether the bar has nothing better to show. In an empty field that is so even if there are
     * guesses for the first word, but not if there is something to fill in ([hasFill]): a plate, a
     * copied text, a password.
     */
    fun isIdle(isFieldEmpty: Boolean, hasFill: Boolean, isQuiet: Boolean): Boolean =
        !hasFill && (isFieldEmpty || isQuiet)
}

/** One key of the quick menu, however the bar draws it. */
internal data class BarCell(
    val word: String,
    /** What a screen reader says. */
    val spoken: String,
    /** Lit: the hotspot while it is on, the board in use. */
    val isOn: Boolean = false,
    /** [word] is a setting's value rather than a command. */
    val isState: Boolean = false,
    /** Its share of the row. Longer words get more, so that all can be set alike. */
    val weight: Float = word.length + 3f,
    val onTap: () -> Unit,
)

/** The quick menu, with MORE at its left end where the bar has no other key for the overflow panel. */
@Composable
internal fun rememberQuickCells(hasMore: Boolean): List<BarCell> {
    val context = LocalContext.current
    val voiceManager by context.voiceManager()
    val provider by voiceManager.transcriptionProvider.collectAsState()
    val isHotspotOn = rememberHotspotLit(KeyCode.TOGGLE_HOTSPOT)

    fun run(data: TextKeyData) = QuickAction.InsertKey(data).let {
        it.onPointerDown(context)
        it.onPointerUp(context)
    }

    val more = BarCell(stringRes(R.string.smartbar__command__more).uppercase(), "More") {
        run(TextKeyData.TOGGLE_ACTIONS_OVERFLOW)
    }
    val keys = QuickKey.entries.map { key ->
        val word = stringRes(key.labelRes).uppercase()
        when (key) {
            QuickKey.PROVIDER -> BarCell(
                provider.shortName(), "Transcription by ${provider.shortName()}", isState = true,
                // The same for every provider, or a tap would move the keys beside it.
                weight = 9f,
            ) {
                voiceManager.cycleTranscriptionProvider()
            }
            QuickKey.LAYOUT -> BarCell(word, "Layouts") { QuickMenu.request = QuickMenu.Request.LAYOUTS }
            else -> BarCell(word, word, isOn = key == QuickKey.HOTSPOT && isHotspotOn) { key.data?.let(::run) }
        }
    }
    return if (hasMore) listOf(more) + keys else keys
}

/** Every board, the one in use lit. */
@Composable
internal fun rememberLayoutCells(): List<BarCell> {
    val prefs by FlorisPreferenceStore
    val scope = rememberCoroutineScope()
    val shape by prefs.keyboard.boardShape.observeAsState()
    val profile by prefs.keyboard.activeProfileId.observeAsState()
    return LayoutChoice.All.map { choice ->
        val word = stringRes(choice.labelRes).uppercase()
        BarCell(word, "$word layout", isOn = choice.isOn(KeyboardProfile.fromId(profile), shape)) {
            scope.launch { choice.choose(prefs) }
        }
    }
}

/** The keys of the quick menu, left to right. */
internal enum class QuickKey(@StringRes val labelRes: Int, val data: TextKeyData?) {
    CLIP(R.string.smartbar__command__clip, TextKeyData.IME_UI_MODE_CLIPBOARD),
    LAYOUT(R.string.smartbar__command__layout, null),
    HOTSPOT(R.string.smartbar__command__hotspot, TextKeyData.TOGGLE_HOTSPOT),
    DEV(R.string.smartbar__command__dev, TextKeyData.DEV_SETTINGS),

    /** Reads as the voice provider in use; a tap goes on to the next one. */
    PROVIDER(R.string.smartbar__command__voice, null),
}

/** What LAYOUT offers: every shape of the Coding board, and the Text board. */
internal data class LayoutChoice(val shape: BoardShape?, @StringRes val labelRes: Int) {
    fun isOn(profile: KeyboardProfile, boardShape: BoardShape): Boolean =
        if (shape == null) profile == KeyboardProfile.TEXT else profile == KeyboardProfile.CODING && shape == boardShape

    suspend fun choose(prefs: FlorisPreferenceModel) {
        if (shape != null) prefs.keyboard.boardShape.set(shape)
        prefs.keyboard.activeProfileId.set((if (shape == null) KeyboardProfile.TEXT else KeyboardProfile.CODING).id)
    }

    companion object {
        val All = BoardShape.entries.map { LayoutChoice(it, it.shortNameRes) } +
            LayoutChoice(null, R.string.smartbar__command__text)
    }
}

/** A name for the board that fits a key of the smart bar. */
@get:StringRes
private val BoardShape.shortNameRes: Int
    get() = when (this) {
        BoardShape.HULL -> R.string.board_shape__short__one_row
        BoardShape.CLASSIC -> R.string.board_shape__short__two_rows
        BoardShape.FIVE_ROW_JOYSTICK -> R.string.board_shape__short__five_rows
        BoardShape.CENTER_BAND -> R.string.board_shape__short__band
    }

/** The provider's name as the bar shows it. */
internal fun VoiceManager.TranscriptionProvider.shortName(): String = when (this) {
    VoiceManager.TranscriptionProvider.OPENAI_CLOUD -> "OPENAI"
    VoiceManager.TranscriptionProvider.TITAN_LOCAL -> "TITAN"
    VoiceManager.TranscriptionProvider.WEAKLING_LOCAL -> "WEAKLING"
}

/** Sends the next take to the next provider. */
internal fun VoiceManager.cycleTranscriptionProvider() {
    val all = VoiceManager.TranscriptionProvider.entries
    setTranscriptionProvider(all[(transcriptionProvider.value.ordinal + 1) % all.size])
}
