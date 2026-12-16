package com.example.pulsetransit.di

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import co.touchlab.crashkios.crashlytics.enableCrashlytics
import co.touchlab.crashkios.crashlytics.setCrashlyticsUnhandledExceptionHook
import com.example.pulsetransit.data.journey.JourneyOpenRequests
import com.example.pulsetransit.data.journey.JourneyStore
import com.example.pulsetransit.data.journey.switchToFasterRoute
import com.example.pulsetransit.platform.CameraFrameMotionDetector
import com.example.pulsetransit.platform.CameraFrameSource
import com.example.pulsetransit.platform.ClockFormatter
import com.example.pulsetransit.platform.CompassSource
import com.example.pulsetransit.platform.CompassSourceSensor
import com.example.pulsetransit.platform.IosJourneyLauncher
import com.example.pulsetransit.platform.JourneyLauncher
import com.example.pulsetransit.platform.JourneyNotifier
import com.example.pulsetransit.platform.JourneyPermissions
import com.example.pulsetransit.platform.LightSource
import com.example.pulsetransit.platform.LightSourceSensorManager
import com.example.pulsetransit.platform.LocationProvider
import com.example.pulsetransit.platform.LocationSource
import com.example.pulsetransit.platform.LocationSourceProvider
import com.example.pulsetransit.platform.MotionActivitySensor
import com.example.pulsetransit.platform.MotionActivitySource
import com.example.pulsetransit.platform.WatchLink
import com.example.pulsetransit.platform.WatchMirror
import com.example.pulsetransit.platform.WatchMirrorSource
import com.example.pulsetransit.platform.WatchMirrorSourceMirror
import com.example.pulsetransit.platform.WatchSource
import com.example.pulsetransit.platform.WatchSourceLink
import com.example.pulsetransit.platform.WatchSourceWording
import com.example.pulsetransit.platform.WatchWording
import com.example.pulsetransit.platform.WatchWordingSource
import com.example.pulsetransit.ui.sensors.CameraMotionDetector
import com.example.pulsetransit.ui.sensors.CompassSensor
import com.example.pulsetransit.ui.sensors.NoVehicleMotionSensor
import com.example.pulsetransit.ui.sensors.SystemSensorManager
import com.example.pulsetransit.ui.sensors.VehicleMotionSensor
import com.example.pulsetransit.ui.viewmodel.AppUpdateViewModel
import com.example.pulsetransit.ui.viewmodel.DataSourcesViewModel
import com.example.pulsetransit.ui.viewmodel.JourneyAlertsViewModel
import com.example.pulsetransit.ui.viewmodel.ModeSelectionViewModel
import com.example.pulsetransit.ui.viewmodel.SettingsViewModel
import com.example.pulsetransit.ui.viewmodel.StopBoardViewModel
import com.russhwolf.settings.Settings
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import org.koin.core.context.startKoin
import org.koin.core.qualifier.named
import org.koin.dsl.module
import kotlin.time.Clock

/** The iOS app's entry point into the shared code. */
object PulseTransitIos : KoinComponent {
    /**
     * Starts Koin with the shared modules and the services the Swift app implements. Call once, at
     * launch. [crashReporting] is true when the app has configured Firebase; unhandled Kotlin
     * exceptions then reach Crashlytics with Kotlin stack traces rather than as a bare abort.
     *
     * [compassSource] is only started while on-spot mode shows a stop's direction, and
     * [motionSource] only while on-spot mode follows the device and Motion & Fitness is allowed.
     *
     * [journeyLocationSource] is a second location source of its own for journey alerts, which may
     * run in the background alongside the board's. A journey saved before the app was closed is
     * followed again at once. [watchSource] (Garmin) and [watchMirror] (Apple Watch) show a followed journey on a watch, worded by [watchWording].
     *
     * One parameter per service Swift implements, as Swift calls it once, by name.
     *
     * [uiTest] swaps in the UI tests' fixed data and settings store (debug builds launched with
     * -PTUITest YES); [uiTestReset] empties that store first.
     */
    @Suppress("LongParameterList")
    fun start(
        crashReporting: Boolean,
        clockFormatter: ClockFormatter,
        locationSource: LocationSource,
        lightSource: LightSource,
        cameraFrameSource: CameraFrameSource,
        compassSource: CompassSource,
        motionSource: MotionActivitySource,
        journeyLocationSource: LocationSource,
        journeyNotifier: JourneyNotifier,
        journeyPermissions: JourneyPermissions,
        watchSource: WatchSource,
        watchWording: WatchWordingSource,
        watchMirror: WatchMirrorSource,
        uiTest: Boolean,
        uiTestReset: Boolean,
    ) {
        if (crashReporting) {
            enableCrashlytics()
            setCrashlyticsUnhandledExceptionHook()
        }
        startKoin {
            modules(
                sharedModule,
                iosPlatformModule,
                module {
                    single<ClockFormatter> { clockFormatter }
                    single<LocationProvider> { LocationSourceProvider(locationSource) }
                    single<SystemSensorManager> { LightSourceSensorManager(lightSource) }
                    single<CameraMotionDetector> { CameraFrameMotionDetector(cameraFrameSource, settingsRepository = get()) }
                    single<CompassSensor> { CompassSourceSensor(compassSource) }
                    single<VehicleMotionSensor> { MotionActivitySensor(motionSource) }
                    single<LocationProvider>(named(JOURNEY_LOCATION)) { LocationSourceProvider(journeyLocationSource) }
                    single<JourneyNotifier> { journeyNotifier }
                    single<JourneyPermissions> { journeyPermissions }
                    single<JourneyLauncher> { IosJourneyLauncher(tracker = get()) }
                    single<WatchLink> { WatchSourceLink(watchSource) }
                    single<WatchWording> { WatchSourceWording(watchWording) }
                    single<WatchMirror> { WatchMirrorSourceMirror(watchMirror) }
                },
            )
            if (uiTest) {
                modules(
                    uiTestModule(launchMillis = Clock.System.now().toEpochMilliseconds()),
                    module {
                        single<Settings> { uiTestSettings(reset = uiTestReset) }
                        single<Settings>(named(DEVICE_STATE)) { uiTestDeviceState(reset = uiTestReset) }
                        // No Motion & Fitness prompt in the UI tests.
                        single<VehicleMotionSensor> { NoVehicleMotionSensor }
                    },
                )
            }
        }
        if (uiTest) seedUiTestSettings(get())
        if (get<JourneyStore>().active.value != null) get<JourneyLauncher>().start()
    }

    /** A tap on a journey notification: the board opens the followed journey's details. */
    fun requestOpenJourney() = get<JourneyOpenRequests>().request()

    /** "Stop following" from a notification: ends the journey, as the button in the app does. */
    fun stopFollowingJourney() {
        get<JourneyStore>().finish(Clock.System.now().toEpochMilliseconds())
        get<JourneyLauncher>().stop()
    }

    /** "Switch to it" on a faster route found at a transfer: that route is followed instead. */
    fun switchToFasterRoute() {
        get<JourneyStore>().switchToFasterRoute(Clock.System.now().toEpochMilliseconds())
    }

    fun stopBoardViewModel(owner: ViewModelOwner): StopBoardViewModel = owner.viewModel { get<StopBoardViewModel>() }

    fun settingsViewModel(owner: ViewModelOwner): SettingsViewModel = owner.viewModel { get<SettingsViewModel>() }

    fun modeSelectionViewModel(owner: ViewModelOwner): ModeSelectionViewModel = owner.viewModel { get<ModeSelectionViewModel>() }

    fun appUpdateViewModel(owner: ViewModelOwner): AppUpdateViewModel = owner.viewModel { get<AppUpdateViewModel>() }

    fun journeyAlertsViewModel(owner: ViewModelOwner): JourneyAlertsViewModel = owner.viewModel { get<JourneyAlertsViewModel>() }

    fun dataSourcesViewModel(owner: ViewModelOwner): DataSourcesViewModel = owner.viewModel { get<DataSourcesViewModel>() }
}

/**
 * Owns the ViewModels of one SwiftUI screen. Swift must call [clear] when the screen goes away:
 * that cancels `viewModelScope`, which is what stops the board's clock and refresh loops.
 */
class ViewModelOwner : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()

    internal inline fun <reified T : ViewModel> viewModel(noinline create: () -> T): T = ViewModelProvider.create(this, viewModelFactory { initializer { create() } })[T::class]

    fun clear() = viewModelStore.clear()
}
