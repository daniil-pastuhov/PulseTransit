package com.example.pulsetransit.journey

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import com.example.pulsetransit.AppActivity
import com.example.pulsetransit.R
import com.example.pulsetransit.data.MapAction
import com.example.pulsetransit.data.MapLinkPlatform
import com.example.pulsetransit.data.MapLinks
import com.example.pulsetransit.data.journey.JourneyAlert
import com.example.pulsetransit.data.journey.JourneyPhase
import com.example.pulsetransit.data.journey.JourneyProgress
import com.example.pulsetransit.data.journey.ScheduledAlert
import com.example.pulsetransit.data.journey.TrackedJourney
import com.example.pulsetransit.platform.ClockFormatter
import com.example.pulsetransit.platform.JourneyNotifier
import com.example.pulsetransit.ui.resources.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

/**
 * Journey alerts as Android notifications: the latest alert on a high-importance channel, and the
 * progress as the ongoing notification of [JourneyTrackingService]. Strings are Compose resources,
 * which load asynchronously, so notifications are built in order on one queue.
 */
class AndroidJourneyNotifier(
    private val context: Context,
    private val clockFormatter: ClockFormatter,
) : JourneyNotifier {
    private val manager = NotificationManagerCompat.from(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val queue = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val content = JourneyProgressContent(clockFormatter)
    private val alertContent = JourneyAlertContent(clockFormatter)

    init {
        scope.launch {
            for (task in queue) {
                ensureChannels()
                task()
            }
        }
    }

    private var channelsCreated = false

    /** Creates the channels, named in the current language, before anything is posted to them. */
    private suspend fun ensureChannels() {
        if (channelsCreated || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val system = context.getSystemService(NotificationManager::class.java)
        system.createNotificationChannel(
            NotificationChannel(ALERTS_CHANNEL, getString(Res.string.journey_channel_alerts), NotificationManager.IMPORTANCE_HIGH),
        )
        system.createNotificationChannel(
            NotificationChannel(PROGRESS_CHANNEL, getString(Res.string.journey_channel_progress), NotificationManager.IMPORTANCE_LOW),
        )
        channelsCreated = true
    }

    override fun show(
        journey: TrackedJourney,
        alert: JourneyAlert,
    ) {
        queue.trySend {
            val tag = alertTag(journey)
            val leaves = leavesAt(alert) != null
            post(if (leaves) DEPARTURE_ALERT_ID else ALERT_ID, buildAlert(alert), tag)
            // Each alert replaces the one before, whichever id that had.
            manager.cancel(tag, if (leaves) ALERT_ID else DEPARTURE_ALERT_ID)
        }
    }

    override fun updateProgress(progress: JourneyProgress) {
        queue.trySend { post(PROGRESS_ID, buildProgress(progress)) }
    }

    // Android keeps the service, and so the alerts' timing, running: nothing is scheduled ahead.
    override fun scheduleUpcoming(
        journey: TrackedJourney,
        upcoming: List<ScheduledAlert>,
    ) = Unit

    override fun end(
        journey: TrackedJourney,
        clearAlerts: Boolean,
    ) {
        queue.trySend {
            manager.cancel(PROGRESS_ID)
            if (clearAlerts) {
                val tag = alertTag(journey)
                context
                    .getSystemService(NotificationManager::class.java)
                    .activeNotifications
                    .filter { it.tag == tag }
                    .forEach { manager.cancel(tag, it.id) }
            }
        }
    }

    @SuppressLint("MissingPermission") // areNotificationsEnabled is checked; without it nothing is posted.
    private fun post(
        id: Int,
        notification: Notification,
        tag: String? = null,
    ) {
        if (manager.areNotificationsEnabled()) manager.notify(tag, id, notification)
    }

    /**
     * The ongoing notification the service starts with, before the first progress is known; without
     * a journey (it ended before the service started), just the channel's name.
     */
    suspend fun buildInitial(journey: TrackedJourney?): Notification {
        ensureChannels()
        val title =
            if (journey == null) {
                getString(Res.string.journey_channel_progress)
            } else {
                getString(Res.string.journey_progress_title, journey.trip.destinationName)
            }
        return baseProgress().setContentTitle(title).build()
    }

    private fun baseProgress() =
        NotificationCompat
            .Builder(context, PROGRESS_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_journey)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            // Otherwise the header shows when the notification was built, which reads as a journey time.
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(showJourneyIntent())

    /**
     * The ongoing notification: what to do now as the title, the facts for this step under it (see
     * [JourneyProgress.details]), the journey as a progress bar, and the steps still to come when
     * expanded. On Android 16 it is a Live Update, with the minutes to the next moment in its chip.
     */
    private suspend fun buildProgress(progress: JourneyProgress): Notification {
        val details = content.details(progress)
        val builder =
            baseProgress()
                .setContentTitle(content.headline(progress))
                .setContentText(details)
                .setSubText(getString(Res.string.journey_progress_title, progress.destinationName))
                .setRequestPromotedOngoing(true)
        // The header shows the next moment as a clock time, the one the text names. Not a
        // chronometer: its "16:35" countdown reads as a time of day.
        val next = progress.nextAtMillis?.takeIf { progress.phase != JourneyPhase.ARRIVED }
        if (next != null) builder.setWhen(next).setShowWhen(true) else builder.setShowWhen(false)
        progress.minutesToNext?.let { builder.setShortCriticalText(getString(Res.string.journey_progress_in_minutes, it)) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            builder.setStyle(JourneyProgressContent.progressStyle(progress))
        } else {
            val expanded = (listOf(details) + content.upcomingLines(progress)).joinToString("\n")
            val max = JourneyProgressContent.PROGRESS_MAX
            builder
                .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
                .setProgress(max, (progress.elapsedFraction * max).toInt(), false)
        }
        builder.addAction(0, getString(Res.string.journey_stop_button), stopIntent())
        return builder.build()
    }

    private suspend fun buildAlert(alert: JourneyAlert): Notification {
        val (title, text) = alertContent.text(alert)
        val builder =
            NotificationCompat
                .Builder(context, ALERTS_CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_journey)
                .setContentTitle(title)
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(showJourneyIntent())
        leavesAt(alert)?.let { builder.setTimeoutAfter((it - System.currentTimeMillis()).coerceAtLeast(0) + CLEAR_AFTER_DEPARTURE_MILLIS) }
        if (alert is JourneyAlert.FasterRoute) {
            builder.addAction(0, getString(Res.string.journey_action_switch), switchIntent())
        }
        if (alert !is JourneyAlert.MissedJourney && alert !is JourneyAlert.Arrived) {
            builder.addAction(0, getString(Res.string.journey_stop_button), stopIntent())
        }
        directionsTo(alert)?.let { (latitude, longitude) ->
            navigateIntent(latitude, longitude)?.let { navigate ->
                builder.addAction(0, getString(Res.string.journey_action_open_map), navigate)
            }
        }
        return builder.build()
    }

    /** The departure an alert is about, after which it has nothing more to say and goes by itself. */
    private fun leavesAt(alert: JourneyAlert): Long? =
        when (alert) {
            is JourneyAlert.DepartingSoon -> alert.departsAtMillis
            is JourneyAlert.Transfer -> alert.departsAtMillis
            else -> null
        }

    /** Where an alert's "Open map" leads: the end of a walk it is about; null when it offers none. */
    private fun directionsTo(alert: JourneyAlert): Pair<Double, Double>? =
        when {
            alert is JourneyAlert.WalkTo && alert.canNavigate -> alert.latitude!! to alert.longitude!!
            alert is JourneyAlert.Transfer && alert.canNavigate -> alert.latitude!! to alert.longitude!!
            else -> null
        }

    private fun showJourneyIntent(): PendingIntent =
        PendingIntent.getActivity(
            context,
            REQUEST_SHOW,
            Intent(context, AppActivity::class.java)
                .putExtra(AppActivity.EXTRA_SHOW_JOURNEY, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun stopIntent(): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_STOP,
            Intent(context, JourneyActionReceiver::class.java).setAction(JourneyActionReceiver.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun switchIntent(): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_SWITCH,
            Intent(context, JourneyActionReceiver::class.java).setAction(JourneyActionReceiver.ACTION_SWITCH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /**
     * Walking directions in Google Maps, or else a map app that opens `geo:` links; null without
     * either. An activity, not a receiver: Android does not let a notification's broadcast open an
     * app. The intent names the app it resolved to, so no other app can step in to receive it.
     */
    private fun navigateIntent(
        latitude: Double,
        longitude: Double,
    ): PendingIntent? {
        // The map apps' links only: a notification's action is no place to open a web page.
        val intent =
            MapLinks
                .uris(MapLinkPlatform.ANDROID, MapAction.NAVIGATE, latitude, longitude, null)
                .filterNot(MapLinks::isWebLink)
                .firstNotNullOfOrNull { uri ->
                    val candidate = Intent(Intent.ACTION_VIEW, uri.toUri())
                    candidate.resolveActivity(context.packageManager)?.let { candidate.setComponent(it) }
                } ?: return null
        return PendingIntent.getActivity(
            context,
            REQUEST_NAVIGATE,
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** Marks a journey's alerts, so they can be taken down when another journey replaces it. */
    private fun alertTag(journey: TrackedJourney) = "journey.${journey.startedAtMillis}"

    companion object {
        const val PROGRESS_ID = 4_100

        /** One for every alert: each replaces the one before, which is no longer what to do now. */
        private const val ALERT_ID = 4_200

        /**
         * Except those about a departure, which time out: before Android 15 the timeout stays with
         * the id and would take down whatever alert came next under it.
         */
        private const val DEPARTURE_ALERT_ID = 4_201

        /** How long an alert about a departure stays once it has left; see [leavesAt]. */
        private const val CLEAR_AFTER_DEPARTURE_MILLIS = 60_000L
        private const val ALERTS_CHANNEL = "journey_alerts"
        const val PROGRESS_CHANNEL = "journey_progress"
        private const val REQUEST_SHOW = 1
        private const val REQUEST_STOP = 2
        private const val REQUEST_NAVIGATE = 3
        private const val REQUEST_SWITCH = 4
    }
}
