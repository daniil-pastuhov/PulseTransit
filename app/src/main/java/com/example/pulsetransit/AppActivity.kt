package com.example.pulsetransit

import android.app.HandoffActivityData
import android.app.HandoffActivityDataRequestInfo
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.pulsetransit.data.AppMode
import com.example.pulsetransit.data.SettingsRepository
import com.example.pulsetransit.data.journey.JourneyHandoff
import com.example.pulsetransit.data.journey.JourneyOpenRequests
import com.example.pulsetransit.data.journey.JourneyStore
import com.example.pulsetransit.data.review.ReviewPrompter
import com.example.pulsetransit.platform.JourneyLauncher
import com.example.pulsetransit.widget.WidgetRefresh
import com.google.android.play.core.ktx.launchReview
import com.google.android.play.core.ktx.requestReview
import com.google.android.play.core.review.ReviewManagerFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

class AppActivity : ComponentActivity() {
    private val settingsRepository: SettingsRepository by inject()
    private val journeyStore: JourneyStore by inject()
    private val journeyLauncher: JourneyLauncher by inject()
    private val journeyOpenRequests: JourneyOpenRequests by inject()
    private val journeyHandoff: JourneyHandoff by inject()
    private val reviewPrompter: ReviewPrompter by inject()

    /** A widget's request to open a screen ([EXTRA_OPEN]), until navigation has opened it. */
    private val openRequest = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        // Only on a fresh start: a recreated activity (rotation) gets the same intent again.
        if (savedInstanceState == null) {
            handleJourneyIntent(intent)
            handleOpenIntent(intent)
            handleHandoffIntent(intent)
        }

        // Continue On (Android 17): a followed journey is offered to the user's other devices,
        // and only while one is followed, so the board alone is never suggested there.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            lifecycleScope.launch {
                journeyStore.active.map { it != null }.distinctUntilChanged().collect { following ->
                    setHandoffEnabled(following, null)
                }
            }
        }

        // Full screen and always-on are wall-board settings; on-spot mode is a phone in the hand.
        val appMode = settingsRepository.getAppModeFlow()
        lifecycleScope.launch {
            combine(settingsRepository.getFullScreenModeFlow(), appMode) { fullScreen, mode ->
                fullScreen && mode == AppMode.BOARD
            }.collectLatest { isFullScreen ->
                if (isFullScreen) {
                    hideSystemBars()
                } else {
                    showSystemBars()
                }
            }
        }

        lifecycleScope.launch {
            combine(settingsRepository.getAlwaysOnEnabledFlow(), appMode) { alwaysOn, mode ->
                alwaysOn && mode == AppMode.BOARD
            }.collectLatest { alwaysOn ->
                if (alwaysOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }

        // A little after the app comes to the front, so the board is read before anything is asked.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                delay(REVIEW_PROMPT_DELAY_MILLIS)
                askForReviewIfDue()
            }
        }

        setContent {
            Surface(modifier = Modifier.fillMaxSize()) {
                MainNavigation(openRequest = openRequest.value, onOpenHandled = { openRequest.value = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleJourneyIntent(intent)
        handleOpenIntent(intent)
        handleHandoffIntent(intent)
    }

    /**
     * What another device needs to follow the journey on: this activity, started there with the
     * journey among its extras ([handleHandoffIntent]). Without a journey (it ended as the system
     * asked) the other device just opens the board.
     */
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    override fun onHandoffActivityDataRequested(handoffRequestInfo: HandoffActivityDataRequestInfo): HandoffActivityData {
        val extras = PersistableBundle()
        journeyStore.active.value?.let { extras.putString(JourneyHandoff.KEY, JourneyHandoff.encode(it)) }
        return HandoffActivityData.Builder(componentName).setExtras(extras).build()
    }

    override fun onStart() {
        super.onStart()
        // Picks a saved journey up again after its service was stopped (a reboot, or Android
        // refusing to restart it in the background). Started from here, it may read the location.
        if (journeyStore.active.value != null) journeyLauncher.start()
    }

    override fun onStop() {
        super.onStop()
        // A rotation stops the activity too, and is not the app being left.
        if (!isChangingConfigurations) LauncherIcon.update(this)
        // Favourites, destinations or filters may have changed while the app was open.
        WidgetRefresh.refreshNow(this)
    }

    /**
     * Asks Play for its rating sheet when [ReviewPrompter] finds the time right. Play decides
     * whether the sheet shows and reports nothing either way; without Play there is no sheet, and
     * the request simply fails.
     */
    private suspend fun askForReviewIfDue() {
        if (!reviewPrompter.isDue()) return
        try {
            val manager = ReviewManagerFactory.create(this)
            val review = manager.requestReview()
            reviewPrompter.markAsked()
            manager.launchReview(this, review)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // No Play Store, or no connection: asked again another time.
        }
    }

    /** A tap on a journey notification opens the followed journey's details. */
    private fun handleJourneyIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_SHOW_JOURNEY, false) == true) journeyOpenRequests.request()
    }

    /**
     * The user continued a journey followed on another device here: the board follows it on. Not
     * when the activity comes back from Recents with that old intent, which would bring back a
     * journey since stopped.
     */
    private fun handleHandoffIntent(intent: Intent?) {
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        intent.getStringExtra(JourneyHandoff.KEY)?.let { journeyHandoff.receive(it) }
    }

    /** A tap on a widget that is missing a stop or destination opens where to add one. */
    private fun handleOpenIntent(intent: Intent?) {
        intent?.getStringExtra(EXTRA_OPEN)?.takeIf { it != "BOARD" }?.let { openRequest.value = it }
    }

    private fun hideSystemBars() {
        val windowInsetsController = WindowCompat.getInsetsController(window, window.decorView)
        windowInsetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        windowInsetsController.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun showSystemBars() {
        val windowInsetsController = WindowCompat.getInsetsController(window, window.decorView)
        windowInsetsController.show(WindowInsetsCompat.Type.systemBars())
    }

    companion object {
        private const val REVIEW_PROMPT_DELAY_MILLIS = 20_000L

        const val EXTRA_SHOW_JOURNEY = "show_journey"

        /** A widget's tap target (`WidgetTarget`'s name): ADD_STOP or SETTINGS opens that screen over the board. */
        const val EXTRA_OPEN = "open"
    }
}
