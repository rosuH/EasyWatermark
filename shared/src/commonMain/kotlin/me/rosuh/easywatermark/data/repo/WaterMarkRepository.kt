package me.rosuh.easywatermark.data.repo

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.TextPaintStyle
import me.rosuh.easywatermark.data.model.TextTypeface
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigRules
import me.rosuh.easywatermark.data.model.WatermarkFontRef
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.font.WatermarkFontCodec
import me.rosuh.easywatermark.data.repo.LiveWatermarkPreferences.Edit
import me.rosuh.easywatermark.data.repo.WaterMarkRepository.PreferenceKeys.KEY_ALPHA
import me.rosuh.easywatermark.data.repo.WaterMarkRepository.PreferenceKeys.KEY_DEGREE
import me.rosuh.easywatermark.data.repo.WaterMarkRepository.PreferenceKeys.KEY_ENABLE_BOUNDS
import me.rosuh.easywatermark.data.repo.WaterMarkRepository.PreferenceKeys.KEY_HORIZON_GAP
import me.rosuh.easywatermark.data.repo.WaterMarkRepository.PreferenceKeys.KEY_ICON_URI
import me.rosuh.easywatermark.data.repo.WaterMarkRepository.PreferenceKeys.KEY_MODE
import me.rosuh.easywatermark.data.repo.WaterMarkRepository.PreferenceKeys.KEY_TEXT
import me.rosuh.easywatermark.data.repo.WaterMarkRepository.PreferenceKeys.KEY_TEXT_COLOR
import me.rosuh.easywatermark.data.repo.WaterMarkRepository.PreferenceKeys.KEY_TEXT_SIZE
import me.rosuh.easywatermark.data.repo.WaterMarkRepository.PreferenceKeys.KEY_TEXT_STYLE
import me.rosuh.easywatermark.data.repo.WaterMarkRepository.PreferenceKeys.KEY_TEXT_TYPEFACE
import me.rosuh.easywatermark.data.repo.WaterMarkRepository.PreferenceKeys.KEY_TILE_MODE
import me.rosuh.easywatermark.data.repo.WaterMarkRepository.PreferenceKeys.KEY_VERTICAL_GAP
import me.rosuh.easywatermark.data.repo.WaterMarkRepository.PreferenceKeys.KEY_FONT_REF

/**
 * Owner of the live watermark config ([waterMark]), backed by DataStore.
 *
 * Two kinds of edit:
 * - **Live** (color, alpha, transform, degree, sizes, styles, tile mode, gaps, mark mode, bounds):
 *   the live value changes before the call returns and is stored right behind it ([flush] waits for
 *   that). The call suspends only while the store has never been read.
 * - **Stored** ([updateText], [updateIcon], [updateFontSelection]): "returned" means stored, and
 *   the live value changes only then. A failure is thrown and changes nothing. Hosts delete files
 *   after these, so an icon or font reference must never be ahead of the store.
 *
 * Export and Save As read the same live value as the preview.
 *
 * Session owns transient image selection and offsets. DataStore keys and defaults are
 * compatibility-critical.
 */
class WaterMarkRepository(
    dataStore: DataStore<Preferences>,
    // the localized default watermark text is injected from the Android Koin edge
    // (RepositoryModule), removing the app-resource coupling. A provider lambda (not a precomputed
    // String) preserves the original per-emission resolution inside the flow `.map`.
    private val defaultTextProvider: () -> String,
    // the persisted-tile-id -> WatermarkTileMode read mapper is injected from the Android edge
    // (RepositoryModule passes the SDK-gated legacy mapper), so the repository no longer depends on the
    // Android `Build.VERSION`-gated extension. The injected mapper preserves the legacy behavior
    // (pre-Android-12 stored DECAL id 3 -> REPEAT), pinned by WatermarkTileModeMappingTest. NOT the pure
    // `WatermarkTileMode.fromStorageId`, which lacks the SDK gate.
    private val tileModeFromStorageId: (Int?) -> WatermarkTileMode,
) {

    private object PreferenceKeys {
        val KEY_TEXT = stringPreferencesKey(SP_KEY_TEXT)
        val KEY_TEXT_SIZE = floatPreferencesKey(SP_KEY_TEXT_SIZE)
        val KEY_TEXT_COLOR = intPreferencesKey(SP_KEY_TEXT_COLOR)
        val KEY_TEXT_STYLE = intPreferencesKey(SP_KEY_TEXT_STYLE)
        val KEY_TEXT_TYPEFACE = intPreferencesKey(SP_KEY_TEXT_TYPEFACE)
        val KEY_ALPHA = intPreferencesKey(SP_KEY_ALPHA)
        val KEY_HORIZON_GAP = intPreferencesKey(SP_KEY_HORIZON_GAP)
        val KEY_VERTICAL_GAP = intPreferencesKey(SP_KEY_VERTICAL_GAP)
        val KEY_DEGREE = floatPreferencesKey(SP_KEY_DEGREE)
        val KEY_ICON_URI = stringPreferencesKey(SP_KEY_ICON_URI)
        val KEY_MODE = intPreferencesKey(SP_KEY_WATERMARK_MODE)
        val KEY_ENABLE_BOUNDS = booleanPreferencesKey(SP_KEY_ENABLE_BOUNDS)
        val KEY_TILE_MODE = intPreferencesKey(SP_KEY_TILE_MODEL)
        val KEY_OFFSET_X = floatPreferencesKey(SP_KEY_OFFSET_X)
        val KEY_OFFSET_Y = floatPreferencesKey(SP_KEY_OFFSET_Y)
        val KEY_REPEAT_X = floatPreferencesKey("repeat_pattern_x")
        val KEY_REPEAT_Y = floatPreferencesKey("repeat_pattern_y")
        val KEY_FONT_REF = stringPreferencesKey(SP_KEY_FONT_REF)
    }

    private val live = LiveWatermarkPreferences(dataStore)

    /** The live config; its first value waits for the store to load (migrations included). */
    val waterMark: Flow<WaterMark> = live.data.map(::toWaterMark).distinctUntilChanged()

    private fun toWaterMark(it: Preferences) = WaterMark(
        text = it[KEY_TEXT] ?: defaultTextProvider(),
        textSize = WatermarkConfigRules.clampTextSize(
            it[KEY_TEXT_SIZE] ?: WatermarkConfigRules.DEFAULT_TEXT_SIZE
        ),
        // platform-neutral opaque ARGB constant equal to Color.parseColor("#FFB800")
        // (pinned by WaterMarkDefaultColorTest), removing the android.graphics.Color edge.
        textColor = it[KEY_TEXT_COLOR] ?: WaterMark.default.textColor,
        textStyle = TextPaintStyle.obtainSealedClass(it[KEY_TEXT_STYLE] ?: 0),
        textTypeface = TextTypeface.obtainSealedClass(it[KEY_TEXT_TYPEFACE] ?: 0),
        alpha = it[KEY_ALPHA] ?: WaterMark.default.alpha,
        degree = it[KEY_DEGREE] ?: WaterMark.default.degree,
        hGap = it[KEY_HORIZON_GAP] ?: WaterMark.default.hGap,
        vGap = it[KEY_VERTICAL_GAP] ?: WaterMark.default.vGap,
        iconUri = MediaRef.parse(it[KEY_ICON_URI] ?: ""),
        markMode = WatermarkMode.fromValue(it[KEY_MODE] ?: WatermarkMode.Text.value),
        tileMode = tileModeFromStorageId(it[KEY_TILE_MODE]),
        enableBounds = it[KEY_ENABLE_BOUNDS] ?: false,
        fontRef = WatermarkFontCodec.decode(it[KEY_FONT_REF]),
        repeatOffsetX = it[PreferenceKeys.KEY_REPEAT_X]?.takeIf(Float::isFinite) ?: 0f,
        repeatOffsetY = it[PreferenceKeys.KEY_REPEAT_Y]?.takeIf(Float::isFinite) ?: 0f,
    )

    /** The live config: every edit that returned is in it, stored or not. */
    suspend fun currentConfig(): WaterMark = toWaterMark(live.current())

    /** Reads the store once if nothing has; after that, live edits do not suspend. */
    internal suspend fun awaitLoaded() {
        live.current()
    }

    /** Returns when every edit made before the call is on disk; throws when the store refuses it. */
    @OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
    @kotlin.native.HiddenFromObjC
    suspend fun flush() = live.flush()

    suspend fun updateText(text: String) {
        live.editStored {
            it[KEY_MODE] = WatermarkConfigRules.MODE_ON_TEXT_UPDATE.value
            it[KEY_TEXT] = text
        }
    }

    suspend fun updateTextSize(size: Float) {
        live.editLive(Edit(KEY_TEXT_SIZE, size))
    }

    suspend fun updateColor(color: Int) {
        live.editLive(Edit(KEY_TEXT_COLOR, color))
    }

    suspend fun updateTextStyle(style: TextPaintStyle) {
        live.editLive(Edit(KEY_TEXT_STYLE, style.serializeKey()))
    }

    suspend fun updateTypeFace(typeface: TextTypeface) {
        live.editLive(Edit(KEY_TEXT_TYPEFACE, typeface.serializeKey()))
    }

    /**
     * One stored edit: persist [fontRef] and keep or normalize the current typeface
     * against [supportedStyles] (ADR-0035). [supportedStyles] must include at least Normal
     * or the actual loaded face style.
     */
    suspend fun updateFontSelection(fontRef: WatermarkFontRef, supportedStyles: Set<TextTypeface>) {
        require(fontRef.isSelectable()) { "Unavailable cannot be written as a selection" }
        val allowed = if (supportedStyles.isEmpty()) {
            setOf(TextTypeface.Normal)
        } else {
            supportedStyles
        }
        live.editStored { prefs ->
            prefs[KEY_FONT_REF] = WatermarkFontCodec.encode(fontRef)
            val current = TextTypeface.obtainSealedClass(prefs[KEY_TEXT_TYPEFACE] ?: 0)
            val next = when {
                current in allowed -> current
                TextTypeface.Normal in allowed -> TextTypeface.Normal
                else -> allowed.first()
            }
            prefs[KEY_TEXT_TYPEFACE] = next.serializeKey()
        }
    }

    suspend fun updateAlpha(alpha: Int) {
        live.editLive(Edit(KEY_ALPHA, WatermarkConfigRules.clampAlphaByte(alpha)))
    }

    suspend fun updateHorizon(gap: Int) {
        live.editLive(Edit(KEY_HORIZON_GAP, WatermarkConfigRules.clampHorizontalGap(gap)))
    }

    suspend fun updateVertical(gap: Int) {
        live.editLive(Edit(KEY_VERTICAL_GAP, WatermarkConfigRules.clampVerticalGap(gap)))
    }

    suspend fun updateTransform(size: Float, degree: Float, repeatX: Float? = null, repeatY: Float? = null) {
        require(size.isFinite() && degree.isFinite() && (repeatX == null || repeatX.isFinite()) && (repeatY == null || repeatY.isFinite()))
        live.editLive(
            *listOfNotNull(
                Edit(KEY_TEXT_SIZE, size.coerceIn(WatermarkConfigRules.MIN_TEXT_SIZE, WatermarkConfigRules.MAX_TEXT_SIZE)),
                Edit(KEY_DEGREE, ((degree % 360f) + 360f) % 360f),
                repeatX?.let { Edit(PreferenceKeys.KEY_REPEAT_X, it) },
                repeatY?.let { Edit(PreferenceKeys.KEY_REPEAT_Y, it) },
            ).toTypedArray(),
        )
    }

    suspend fun updateDegree(degree: Float) {
        live.editLive(Edit(KEY_DEGREE, WatermarkConfigRules.clampDegree(degree)))
    }

    suspend fun updateIcon(iconUri: MediaRef) {
        live.editStored {
            it[KEY_MODE] = WatermarkConfigRules.MODE_ON_ICON_UPDATE.value
            it[KEY_ICON_URI] = iconUri.value
        }
    }

    suspend fun updateTileMode(mode: WatermarkTileMode) {
        live.editLive(Edit(KEY_TILE_MODE, mode.storageId))
    }

    suspend fun resetModeToText() {
        live.editLive(Edit(KEY_MODE, WatermarkMode.Text.value))
    }

    /** Persist mark mode only (form Text|Icon segment); does not touch text/icon payloads. */
    suspend fun updateMarkMode(mode: WatermarkMode) {
        live.editLive(Edit(KEY_MODE, mode.value))
    }

    suspend fun toggleBounds(enable: Boolean) {
        live.editLive(Edit(KEY_ENABLE_BOUNDS, enable))
    }

    companion object {
        const val SP_NAME = "sp_water_mark_config"

        const val SP_KEY_TEXT = "${SP_NAME}_key_text"
        const val SP_KEY_TEXT_SIZE = "${SP_NAME}_key_text_size"
        const val SP_KEY_TEXT_COLOR = "${SP_NAME}_key_text_color"
        const val SP_KEY_TEXT_STYLE = "${SP_NAME}_key_text_style"
        const val SP_KEY_TEXT_TYPEFACE = "${SP_NAME}_key_text_typeface"
        const val SP_KEY_ALPHA = "${SP_NAME}_key_alpha"
        const val SP_KEY_HORIZON_GAP = "${SP_NAME}_key_horizon_gap"
        const val SP_KEY_VERTICAL_GAP = "${SP_NAME}_key_vertical_gap"
        const val SP_KEY_DEGREE = "${SP_NAME}_key_degree"
        const val SP_KEY_CHANGE_LOG = "${SP_NAME}_key_change_log"
        const val SP_KEY_ENABLE_BOUNDS = "${SP_NAME}_key_enable_bounds"
        const val SP_KEY_ICON_URI = "${SP_NAME}_key_icon_uri"
        const val SP_KEY_WATERMARK_MODE = "${SP_NAME}_key_watermark_mode"
        const val SP_KEY_IMAGE_ROTATION = "${SP_NAME}_key_watermark_mode"
        const val SP_KEY_TILE_MODEL = "${SP_NAME}_key_tile_model"
        const val SP_KEY_OFFSET_X = "${SP_NAME}_key_offset_x"
        const val SP_KEY_OFFSET_Y = "${SP_NAME}_key_offset_y"
        const val SP_KEY_FONT_REF = "${SP_NAME}_key_font_ref"
        // Single source of truth = commonMain WatermarkConfigRules; these aliases stay so the
        // editor sliders (EditorScreen reads WaterMarkRepository.MAX_*) keep their public references.
        const val MAX_TEXT_SIZE = WatermarkConfigRules.MAX_TEXT_SIZE
        const val MIN_TEXT_SIZE = WatermarkConfigRules.MIN_TEXT_SIZE
        const val DEFAULT_TEXT_SIZE = WatermarkConfigRules.DEFAULT_TEXT_SIZE
        const val MAX_DEGREE = WatermarkConfigRules.MAX_DEGREE
        const val MAX_HORIZON_GAP = WatermarkConfigRules.MAX_HORIZONTAL_GAP
        const val MAX_VERTICAL_GAP = WatermarkConfigRules.MAX_VERTICAL_GAP

    }
}
