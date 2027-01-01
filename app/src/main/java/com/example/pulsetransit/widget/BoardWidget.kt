package com.example.pulsetransit.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.currentState
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import com.example.pulsetransit.R
import com.example.pulsetransit.data.widget.BoardWidgetSource
import com.example.pulsetransit.data.widget.WidgetFreshness
import com.example.pulsetransit.platform.ClockFormatter
import com.example.pulsetransit.ui.resources.*
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * A widget that shows a view of type [V], loaded by [load] and kept as JSON in its Glance state
 * (see `WidgetViews.kt`). [refresh] loads a new one and redraws; the first draw loads one itself
 * when the stored one is missing or older than [RELOAD_AFTER_MILLIS].
 */
abstract class BoardWidget<V : TimedView<V>> :
    GlanceAppWidget(),
    KoinComponent {
    protected val source: BoardWidgetSource by inject()
    protected val clockFormatter: ClockFormatter by inject()

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    // The layouts adapt to any size, by LocalSize, rather than to a few fixed buckets.
    override val sizeMode: SizeMode = SizeMode.Exact

    /** Builds the view from fresh data; [configuredId] is the stop or destination the widget was set to. */
    protected abstract suspend fun load(
        context: Context,
        configuredId: String?,
    ): V

    protected abstract fun encode(view: V): String

    protected abstract fun decode(json: String): V

    @Composable
    protected abstract fun Content(view: V?)

    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        val state = getAppWidgetState(context, PreferencesGlanceStateDefinition, id)
        val loadedAt = state[LOADED_AT]
        val isDue = state[VIEW] == null || loadedAt == null || System.currentTimeMillis() - loadedAt > RELOAD_AFTER_MILLIS
        // The session may have read the state before this load stored its view, and looks again only
        // on an update, so the first draw is given the view: a new widget would else stay empty.
        val loaded = if (isDue) store(context, id) else null
        provideContent {
            val stored = currentState<Preferences>()
            val json = if (loaded != null && (stored[LOADED_AT] ?: 0L) < loaded.atMillis) loaded.json else stored[VIEW]
            // What has left since is not drawn; a view with nothing else is shown as it was until the new one is in.
            val view = json?.let(::decoded)
            WidgetTheme { Content(view?.without(System.currentTimeMillis()) ?: view) }
        }
    }

    private fun decoded(json: String): V? = runCatching { decode(json) }.getOrNull()

    /** The view the widget [id] has stored. */
    private suspend fun stored(
        context: Context,
        id: GlanceId,
    ): V? = getAppWidgetState(context, PreferencesGlanceStateDefinition, id)[VIEW]?.let(::decoded)

    /** When the next thing the widget [id] shows leaves after [nowMillis]; null when nothing does. */
    suspend fun nextDepartureMillis(
        context: Context,
        id: GlanceId,
        nowMillis: Long,
    ): Long? = stored(context, id)?.departsAtMillis?.filter { it >= nowMillis }?.minOrNull()

    /**
     * Redraws the widget [id] without what has left, from the stored view (or a new one once that is
     * older than [RELOAD_AFTER_MILLIS], as with any draw). False when nothing is left to show, so
     * that it must be loaded anew.
     */
    suspend fun dropDeparted(
        context: Context,
        id: GlanceId,
        nowMillis: Long,
    ): Boolean {
        val view = stored(context, id) ?: return false
        if (view.without(nowMillis) == null) return false
        // A running session redraws only when the state changes.
        updateAppWidgetState(context, id) { it[DRAWN_AT] = nowMillis }
        update(context, id)
        return true
    }

    /** Loads fresh data and redraws the widget [id]. */
    suspend fun refresh(
        context: Context,
        id: GlanceId,
    ) {
        store(context, id)
        update(context, id)
    }

    private suspend fun store(
        context: Context,
        id: GlanceId,
    ): Loaded {
        val configuredId = getAppWidgetState(context, PreferencesGlanceStateDefinition, id)[PLACE_ID]
        val json = encode(load(context, configuredId))
        val loaded = Loaded(json, System.currentTimeMillis())
        updateAppWidgetState(context, id) { prefs ->
            prefs[VIEW] = loaded.json
            prefs[LOADED_AT] = loaded.atMillis
        }
        WidgetRefresh.scheduleRedraw(context)
        return loaded
    }

    private class Loaded(
        val json: String,
        val atMillis: Long,
    )

    protected fun time(epochMillis: Long): String = clockFormatter.clockText(epochMillis).time

    protected suspend fun labels() = WidgetLabels(getString(Res.string.refresh), getString(Res.string.widget_realtime))

    protected fun appName(context: Context): String = context.getString(R.string.app_name)

    /** The footer line: when the data is from, a warning when it is not live; null when nothing was fetched. */
    protected suspend fun status(freshness: WidgetFreshness): StatusView? {
        val stale = freshness.staleSinceMillis
        return when {
            // The message in the widget's body already says so (T5).
            freshness.failed -> null
            stale != null -> StatusView(getString(Res.string.widget_offline_since, time(stale)), isWarning = true)
            else -> StatusView(getString(Res.string.widget_updated, time(System.currentTimeMillis())), isWarning = false)
        }
    }

    protected suspend fun message(
        icon: WidgetIcon,
        title: StringResource,
        body: StringResource? = null,
        target: WidgetTarget = WidgetTarget.BOARD,
    ) = MessageView(icon, getString(title), body?.let { getString(it) }, target)

    companion object {
        /** The stop or destination id the widget was set to in [WidgetConfigActivity]. */
        val PLACE_ID = stringPreferencesKey("place_id")
        private val VIEW = stringPreferencesKey("view")
        private val LOADED_AT = longPreferencesKey("loaded_at")
        private val DRAWN_AT = longPreferencesKey("drawn_at")

        /** A session restart within this of the last load redraws without asking the network. */
        private const val RELOAD_AFTER_MILLIS = 5 * 60_000L

        val json = Json { ignoreUnknownKeys = true }
    }
}
