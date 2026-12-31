package com.example.pulsetransit.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** The app's widgets, each with its receiver. */
enum class WidgetKind(
    val receiver: Class<out GlanceAppWidgetReceiver>,
) {
    DEPARTURES(DeparturesWidgetReceiver::class.java),
    ROUTE(RouteWidgetReceiver::class.java),
    GLANCE(GlanceWidgetReceiver::class.java),
    ;

    fun widget(): BoardWidget<*> =
        when (this) {
            DEPARTURES -> DeparturesWidget()
            ROUTE -> RouteWidget()
            GLANCE -> AtAGlanceWidget()
        }

    fun hasWidgets(context: Context): Boolean = AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, receiver)).isNotEmpty()

    companion object {
        fun ofProvider(provider: ComponentName?): WidgetKind? = entries.firstOrNull { it.receiver.name == provider?.className }
    }
}

class DeparturesWidgetReceiver : BoardWidgetReceiver(WidgetKind.DEPARTURES)

class RouteWidgetReceiver : BoardWidgetReceiver(WidgetKind.ROUTE)

class GlanceWidgetReceiver : BoardWidgetReceiver(WidgetKind.GLANCE)

/** Keeps the periodic refresh scheduled while any widget is placed. */
abstract class BoardWidgetReceiver(
    kind: WidgetKind,
) : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = kind.widget()

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        WidgetRefresh.schedule(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetRefresh.cancelIfUnused(context)
    }
}

/**
 * Refreshes every placed widget through WorkManager, every [PERIOD_MINUTES]: WorkManager's minimum,
 * and the most a home screen needs, since the widgets print clock times rather than countdowns.
 * Between refreshes an alarm at the next departure ([scheduleRedraw]) redraws them without it.
 * The repositories' caches make each refresh cheap, and the weather one keeps it from asking MET
 * before its `Expires` time. No network constraint: offline, a refresh still drops departed rows
 * and says the data is from the cache.
 */
object WidgetRefresh {
    private const val PERIODIC = "widget-refresh"
    private const val ONCE = "widget-refresh-now"
    private const val PERIOD_MINUTES = 15L
    private const val AFTER_DEPARTURE_MILLIS = 1_000L

    fun schedule(context: Context) {
        WorkManager
            .getInstance(context)
            .enqueueUniquePeriodicWork(
                PERIODIC,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<WidgetRefreshWorker>(PERIOD_MINUTES, TimeUnit.MINUTES).build(),
            )
    }

    /** Refreshes the widgets now, if there are any: after the app was used, its settings may have changed. */
    fun refreshNow(context: Context) {
        if (WidgetKind.entries.none { it.hasWidgets(context) }) return
        WorkManager
            .getInstance(context)
            .enqueueUniqueWork(ONCE, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<WidgetRefreshWorker>().build())
    }

    fun cancelIfUnused(context: Context) {
        if (WidgetKind.entries.any { it.hasWidgets(context) }) return
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
        context.getSystemService(AlarmManager::class.java).cancel(redrawIntent(context))
    }

    /**
     * Has the widgets redrawn once the next departure any of them shows has left. The alarm does not
     * wake the device: with the screen off it waits until the user is back. It is inexact, so it can
     * come a little late, but needs no permission.
     */
    suspend fun scheduleRedraw(context: Context) {
        val now = System.currentTimeMillis()
        val next = placed(context).mapNotNull { (widget, id) -> widget.nextDepartureMillis(context, id, now) }.minOrNull() ?: return
        context.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, next + AFTER_DEPARTURE_MILLIS, redrawIntent(context))
    }

    /** Redraws every widget without what has left, and reloads them if one has nothing left to show. */
    suspend fun redraw(context: Context) {
        val now = System.currentTimeMillis()
        val drawn = placed(context).map { (widget, id) -> widget.dropDeparted(context, id, now) }
        if (drawn.any { !it }) refreshNow(context)
        scheduleRedraw(context)
    }

    private suspend fun placed(context: Context): List<Pair<BoardWidget<*>, GlanceId>> {
        val manager = GlanceAppWidgetManager(context)
        return WidgetKind.entries.flatMap { kind ->
            val widget = kind.widget()
            manager.getGlanceIds(widget.javaClass).map { widget to it }
        }
    }

    private fun redrawIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, WidgetRedrawReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Reloads and redraws every placed widget. */
    suspend fun refreshAll(context: Context) {
        for ((widget, id) in placed(context)) widget.refresh(context, id)
    }
}

/** The alarm of [WidgetRefresh.scheduleRedraw]. */
class WidgetRedrawReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                WidgetRefresh.redraw(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }
}

class WidgetRefreshWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        WidgetRefresh.refreshAll(applicationContext)
        return Result.success()
    }
}

/** The widgets' refresh button. */
class RefreshAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val kind = parameters[KIND]?.let { name -> WidgetKind.entries.firstOrNull { it.name == name } } ?: return
        kind.widget().refresh(context, glanceId)
    }

    companion object {
        val KIND = ActionParameters.Key<String>("kind")
    }
}
