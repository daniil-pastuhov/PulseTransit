# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

PulseTransit — an Android app (Kotlin, Jetpack Compose), with an iOS app (SwiftUI) on the way, that shows a live public-transport departure board for Norwegian stops using the Entur APIs, plus weather from MET Norway. It is designed to run as an always-on wall display, so a lot of the code is about burn-in protection, sensor-driven screen wake/dim, and adaptive refresh rates.

## Commands

Requires JDK 17 (Gradle toolchain resolves it automatically via foojay). Modules:

- `:shared` — Kotlin Multiplatform library (Android + `iosArm64`/`iosSimulatorArm64`, framework
  `Shared`, + a `jvm("desktop")` target): models, repositories, the Room cache, settings, both
  ViewModels and Koin's `sharedModule`. `commonMain` holds everything platform-neutral;
  `androidMain`/`iosMain`/`desktopMain` hold the platform implementations and each platform's Koin
  module (`desktopPlatformModule`: IP location, network-interface connectivity, no sensors).
- `:ui` — Compose Multiplatform (Android + desktop JVM): all the screens (`MainScreen`,
  `OnSpotContent`, `StopBoardPanel`, sheets, theme, mode selection, Settings) and **all strings**, as
  Compose resources (`Res.string.x`, generated in `com.example.pulsetransit.ui.resources`, imported
  whole). Only JVM targets, so `commonMain` may use `java.*`. What has no common API (permissions,
  system bars, Play updates) is `expect`/`actual` in `ui/platform/PlatformEffects.kt`.
- `:app` — the Android app: `AppActivity`, `Application`, Navigation 3. Depends on `:ui`.
- `:desktopApp` — runs the board on the desktop for Compose Hot Reload: `./gradlew :desktopApp:hotRun --auto`
  (edits to `:ui` and `:shared` reload live; resize the window to try phone/tablet widths). Seeds
  Oslo S + Jernbanetorget on first run; settings persist in Java preferences. Location is by IP
  address (`IpLocationProvider`, approximate only; `-Dpulsetransit.location=lat,lon` pins one).
  `:desktopApp:renderGallery` draws the board-mode board (`GalleryBoard`) offscreen from fixtures, no
  network, one PNG per scenario, state and size: `<out>/<scenario>-<state>-<size>[-fs150].png`
  (scenarios `simple`, `long`, `two`, `three`, `five`, `states`; states collapsed/expanded/mixed (only the last card open);
  on-spot route prompt (`GalleryOnSpot`): `spotnew`, `spotidle`, `spotnone`, `spotpace` (spotidle with a walking speed proposal) in states open/stopfolded/min; sizes
  `phone`, `phoneL` (on its side), `tabP`, `tabL`, `tv`, `tvdp`; `-Pscenarios=`, `-Psizes=`, `-PfontScale=1.5`,
  `-Plocale=nb`, `-Pout=`). Look at the images after changing the board's layout.
- `garminApp/` — the Garmin watch app (Monkey C; the watches listed in its manifest: round ones with Connect IQ 5+, 218 to 466 px, the square Venus and the two-colour Instincts, buttons or touch), not a Gradle module
  and not built by CI: the Connect IQ SDK only installs through Garmin's SDK Manager with a login.
  `scripts/build-garmin-app.sh [device]` builds `garminApp/build/PulseTransit-<device>.prg` with the
  developer key in `~/.garmin/` (never in the repo; store updates need the same key). Add
  `--unit-test` and run the result with `monkeydo <prg> <device> -t` for its tests
  (`JourneyPlanTest.mc`), and `-f monkey-demo.jungle` for a build that opens on a made-up journey,
  since the simulator cannot receive a phone's messages. It shows what the phone sends
  (`WatchMessages` in `:shared` is the format; `JourneyPlan.mc` reads it) and has no wording of its
  own beyond a few labels in `resources*/strings`. Lay out from `dc`'s size and
  through `Draw.bounds`, which knows the screen's shape: text wraps to a round screen's circle, a
  square one's width, and around the Instincts' corner window (`Draw.subscreen()`, which also
  marks their two-colour screens: use `Draw.muted()`, never a grey). The journey is a ring on round
  screens, a bar on square ones and a ring in the Instincts' window, which also shows the minutes.
  After changing a view, look in the simulator at the smallest round watch (`fr255s`), an AMOLED,
  `venusq2` and `instinct2` (the largest fonts for its size). The demo build sends the phone
  nothing, so the simulator shows no "no data connection" boxes.
- `iosApp/` — the iOS app (SwiftUI, iOS 15+), an Xcode project, not a Gradle module. Its
  "Compile Kotlin Framework" build phase runs `scripts/build-shared-framework.sh`, which builds
  `Shared` with `:shared:embedAndSignAppleFrameworkForXcode`.

Every build needs `app/google-services.json` (Firebase Crashlytics); without it the
`processDebugGoogleServices` task fails before anything compiles. See "Firebase setup" in README.MD.
Crash collection is off in debug builds by design, via the `crashlyticsCollectionEnabled` manifest
placeholder set per build type — a debug build reporting nothing is expected, not a broken integration.

```bash
./gradlew assembleDebug          # build debug APK
./gradlew installDebug           # build + install on connected device/emulator
./gradlew :shared:testAndroidHostTest    # unit tests (commonTest) on the JVM
./gradlew :shared:iosSimulatorArm64Test   # the same tests on the iOS simulator (macOS + Xcode)
./gradlew :shared:allTests                # both of the above
./gradlew :shared:desktopTest   # desktop-only tests (desktopTest: IpLocationProvider)
./gradlew :desktopApp:hotRun --auto       # the board on the desktop under Compose Hot Reload
./gradlew :desktopApp:renderGallery       # the board offscreen to PNGs in desktopApp/build/gallery
./gradlew :shared:testAndroidHostTest --tests "*WeatherRepositoryImplTest*"  # single test class
./gradlew connectedDebugAndroidTest :shared:connectedAndroidDeviceTest  # instrumented tests (needs device/emulator)
./gradlew lintDebug :shared:lint          # Android lint
xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp \
  -destination 'platform=iOS Simulator,name=iPhone 17' build  # iOS app (also builds Shared)
```

**Releases** are cut with `scripts/release`, not by pushing to main: it bumps `versionName` on a
`release/vX.Y.Z` branch and writes `release-notes/vX.Y.Z/<play-locale>.txt`. CI publishes pushes to
`release/v*` to Play internal (copying the notes into GPP's git-ignored
`app/src/main/play/release-notes/` via `scripts/stage-release-notes.sh`), and on the PR's merge
promotes that release to production and tags `vX.Y.Z`. Main publishes nothing. See "Releasing"
in README.MD. Both apps are checked and released by one workflow, `.github/workflows/ci.yml`, whose
jobs run in parallel. On PRs its `changes` job skips the app a change cannot affect, by path; a new
top-level directory or script that feeds a build must be added to its filters. The iOS app follows the same flow: release-branch pushes go to TestFlight
internal testers and the merge submits that build for App Store review, through the fastlane lanes
in `iosApp/fastlane/Fastfile`. Signing is cloud-managed with an App Store Connect API key (secrets
`ASC_KEY_ID`, `ASC_ISSUER_ID`, `ASC_KEY_P8`); there are no certificates in the repo.
`GoogleService-Info.plist` is committed like `google-services.json`, and Crashlytics on iOS is
skipped when it is absent (`CrashReporting.start()`); Kotlin crashes reach it through CrashKiOS.

**Tests.** The unit tests live in `shared/src/commonTest` and use `kotlin.test` (no JUnit), so they
run on both the JVM and the iOS simulator. Kotlin/Native rejects some characters in function names,
so backticked test names must not contain commas. They cover the offline cache and the MET caching
contract with Ktor's `MockEngine` and in-memory fake DAOs (`FakeCacheDaos.kt`); time helpers that
format like Entur and MET are in `TestTime.kt`. Those fakes reproduce the DAO queries by hand, so the
real SQL is pinned separately by `shared/src/androidDeviceTest` (`CacheDatabaseTest`) against an
in-memory Room database. Its body is `CacheDatabaseContract` in `shared/src/cacheContractTest`, a
source dir compiled into both `androidDeviceTest` and `iosTest`, so the same queries are checked on
Android's framework SQLite and on the bundled driver iOS uses (`CacheDatabaseIosTest`). It is kept out
of `commonTest` because the device test APK cannot dex sentence-style test names below API 30. If
you change a `@Query`, those tests are what catch it. The settings migration is pinned in
`androidDeviceTest` too (`SettingsMigrationTest`).

`StopBoardViewModelTest` covers the auto-theme hysteresis, offline staleness, grouping and
auto-dim against fakes (`ui/viewmodel/Fakes.kt`). Two things about it are load-bearing: the
ViewModel's clock and auto-refresh are `while (true)` loops on the test dispatcher, so
`advanceUntilIdle()` never returns — use `runCurrent()`/`advanceTimeBy()` — and every test runs
through the `boardTest` helper, which cancels `viewModelScope` afterwards and gives `runTest` a 10 s
timeout. Without that cancellation runTest cannot drain the scheduler and the whole suite stalls
until it times out.

## Architecture

MVVM with Koin for DI. Wiring is split in two: `sharedModule` (`shared/src/commonMain/.../di/SharedModule.kt`) registers the HTTP client, DAOs, repositories and ViewModels; each platform supplies what they need — the HTTP engine, `Settings`, `CacheDatabase` and the `platform/`/`ui/sensors/` implementations — in `androidPlatformModule` (`androidMain`) or `iosPlatformModule` (`iosMain`). `PulseTransitApplication` starts `sharedModule + androidPlatformModule`. ViewModels are obtained in composables via `koinViewModel()`. A new repository or ViewModel goes in `sharedModule`; a new platform service gets an interface in `commonMain` and an implementation in each platform module.

**Navigation** uses androidx **Navigation 3** (`NavDisplay` + `rememberNavBackStack`), not the classic Navigation component. `Navigation.kt` defines the entry provider; route keys (`Main`, `Settings`) are `NavKey` objects in `NavigationKeys.kt`. Navigation is done by mutating the back stack (`backStack.add(...)` / `removeLastOrNull()`).

**Data layer** (`data/`) follows an interface + `*Impl` pair convention:

- `EnturRepositoryImpl` talks to two Entur services via a shared Ktor `HttpClient`: the Geocoder v3 REST API (stop search / nearby stops) and the Journey Planner v3 GraphQL API (departures, quays, trips). GraphQL queries are raw strings POSTed with kotlinx.serialization — there is no GraphQL client library. Every Entur request must send the `ET-Client-Name` header.
- `WeatherRepositoryImpl` calls `api.met.no` locationforecast, which requires a `User-Agent` header.
- `SettingsRepositoryImpl` persists all *settings* through a synchronous multiplatform-settings `Settings` (SharedPreferences file `app_settings` on Android, built by `createAppSettings` in `data/AndroidSettings.kt`). Complex objects (favorites, destination stations) and string sets (filtered lines, selected quays) are stored as kotlinx.serialization JSON strings, because NSUserDefaults has no string-set type; `migrateLegacyStringSets` converts sets written by older builds once at startup. There is no DataStore.
- `data/cache/` is a Room KMP database (`CacheDatabase`, built per platform by `cacheDatabaseBuilder` and finished by `buildCacheDatabase()`; schema history in `shared/schemas/`) holding **only** the offline cache of network data — departures, fastest-route trips, and the MET forecast. It is disposable derived data, never a source of truth, so schema changes drop the tables rather than migrate. Settings do not live here.
- No JVM or Android APIs in `commonMain` — the compiler enforces this, since it also builds for iOS: time is `kotlin.time.Clock`/`Instant` plus kotlinx-datetime (core library desugaring covers API < 26), HTTP dates use Ktor's `fromHttpToGmtDate`, and the `HttpClient` comes from `createHttpClient(engine)`. Anything that genuinely needs the platform sits behind an interface in `platform/` — `ClockFormatter` (localized clock strings), `LocationProvider`, `ConnectivityMonitor` — with the Android implementation in `androidMain`, registered in `androidPlatformModule`. `LocationProvider` has two there: `FusedLocationProvider` (Play Services) and, on devices without Play Services, `SystemLocationProvider` (`LocationManager`); the module picks one at startup with `GoogleApiAvailability`. `ConnectivityMonitor` is also implemented in Kotlin on iOS (`PathConnectivityMonitor`, Network.framework) and registered in `iosPlatformModule`; it only labels failures and triggers a refresh on reconnect, never gates a request. `AppUpdateChecker` feeds the board's "new version" notice (`AppUpdateViewModel`): Play In-App Updates on Android (`PlayAppUpdateChecker`), the App Store lookup API on iOS (`AppStoreUpdateChecker`, in `commonMain` so it is tested). UI state carries no `R.string` ids; e.g. `SettingsViewModel.LocationStatus` is a sealed type the screen maps to strings.
- Shared domain models live in `data/Models.kt`; API response DTOs are private nested classes inside each repository impl and never leak out.
- Repositories still swallow exceptions rather than throwing, but the cached calls (`getDepartures`, `getFastestTrip`, `getWeather`) no longer return bare empty lists on failure: they return `Sourced<T>`, falling back to the last good cached response and reporting when it was fetched via `Sourced.fetchedAtMillis`. Only when nothing is cached is the result empty — keep this in mind when debugging "no data" symptoms. The searches (`searchStopPlaces`, `searchPlaces`, `getNearbyStopPlaces`) are not cached and return null when they fail, so a screen can tell that from finding nothing.
- `WeatherRepositoryImpl` must honour MET's terms: coordinates truncated to 4 decimals, no repeat request before the `Expires` time, and revalidation with `If-Modified-Since`/`304`. The cache is what implements this, so don't bypass it.

**iOS app** (`iosApp/iosApp/`). The Xcode project uses synchronized folders, so new Swift files are
picked up without editing `project.pbxproj`; versions and the bundle id live in
`iosApp/Configuration/Config.xcconfig`. The deployment target is iOS 15, so no `@Observable` and no
`NavigationStack`: screen models are `ObservableObject`s, and newer APIs go behind `#available`.
iPhone Duo needs the iOS 27.1 SDK (CI pins Xcode 27.1). There the system puts bars in a column
beside the content (folded, or unfolded in landscape) or in the status bar's row (unfolded in
portrait), and `VerticalBarHost` (`Board/DisplayModifiers.swift`) moves the board's header into
them as toolbar items: the buttons, then the date and weather (`BarHeader`), one item each and only
what fits, since the bar centres an item taller than its slot and collapses when it overflows.
Lay out from the space a view has, never `UIScreen.main`, the device idiom or orientation:
folding resizes the app mid-session. (Size classes and the idiom only choose which bar to use.)
The Swift side reaches Kotlin through SKIE, which turns a `StateFlow` into an `AsyncSequence` and
sealed or enum types into exhaustive Swift enums (`onEnum(of:)`).
- `PulseTransitIos.start(...)` (`shared/src/iosMain/.../di/PulseTransitIos.kt`) starts Koin, once at
  launch, with the services Swift implements. Swift cannot implement a `suspend fun` or produce a
  `Flow`, so those services are callback-style ports (`LocationSource`, `LightSource`,
  `CameraFrameSource` in `iosMain/.../platform/IosPorts.kt`) that small adapters turn into the shared
  interfaces. `ClockFormatter` has neither, so Swift implements it directly.
- Each screen gets its ViewModel through a `ViewModelOwner`, and **must call `owner.clear()` when the
  screen goes away** (`ScreenModel` in `iosApp/iosApp/Support/ScreenModel.swift` does it in `deinit`). Only that cancels `viewModelScope`; without it
  the board's clock and refresh loops keep running for the life of the app.
- **Strings:** `ui/src/commonMain/composeResources/values*/strings.xml` (Android-format XML) are the
  source of truth for all apps. Formats must be positional `%1$s`/`%1$d` (Compose resources format
  nothing else). Only `app_name` stays in `app/src/main/res` for the manifest. After
  editing them, run `scripts/sync-ios-strings.py` and commit the regenerated
  `iosApp/iosApp/Localizable.xcstrings` (CI fails if it is out of date). Swift looks strings up by the
  Android resource name: `L("last_updated", time)`. Info.plist texts live in `InfoPlist.xcstrings`.
- Screens: `Board/` (the board, the counterpart of `MainScreen`/`StopBoardPanel`) and `Settings/`
  (a sheet; the board calls `loadSettings()` when it closes). Colours are the design tokens in
  `JourneyActivityShared/Palette.swift`; text uses `.font(.pulse(...))` (bundled Public Sans), never `.font(.body)`. In debug builds, launching with `-PTOpenSettings YES` opens Settings
  directly, and `-PTRequestLocation YES` also starts "Detect location", and `-PTDemo YES` plays the scripted
  tour the App Store previews are recorded from (see "Store screenshots and previews" in README).
  `-PTUITest YES` swaps in fixed data (a board at Oslo S with one route to Majorstuen, no network) and
  a settings store of its own, which `-PTUITestReset YES` empties first (`di/UiTestFixtures.kt`).
  `-PTUITestScenario onspot` seeds on-spot mode with no destination instead (the route prompt), and
  `onspotrecent` the same with four recent places to suggest, `onspotpace` with a measured walking pace
  that proposes Fast, `onboard` on-spot routing to Majorstuen for riding a line (see On board) (seeded in a device-state store of the tests' own); set a simulator location for them
  (`xcrun simctl location booted set 59.9111,10.7528`, Oslo S).
  The XCUITest target `iosAppUITests` checks journey alerts on it up to the notification prompt:
  on a fresh simulator (CI's) `requestAuthorization` never answers, so following a journey is not
  UI-tested on iOS. It runs with `scripts/run-ios-ui-tests.sh`, which CI's ios-build job runs on
  pull requests (in place of a plain build). xcodebuild may hang once they finish, so the script
  reads the outcome from the log and stops it
- iOS shows one system permission prompt at a time and silently drops a request made while another
  is up, with no callback. So permissions are asked for where the user turns the feature on (camera
  in Settings, location on "Detect location"), and `CoreLocationSource` re-asks when the app becomes
  active again and gives up after a timeout rather than waiting forever.
- Logic a SwiftUI view would otherwise reimplement belongs in `commonMain` (e.g.
  `departureCountdown`, `PixelShiftSchedule`, `parseWeatherSymbol`), so both apps share one tested
  version. Kotlin `Duration` values and default arguments do not reach Swift usefully, so such APIs
  also offer millisecond properties and explicit overloads (see `PixelShiftSchedule`).

**Design system ("Fjord", `docs/design/`).** `docs/design/tokens.json` is the source of the colour,
type and size tokens: `scripts/gen-design-tokens.py` generates `theme/FjordTokens.kt` and
`iosApp/JourneyActivityShared/FjordTokens.swift` (commit both; CI runs it with `--check`, which also fails on
AA contrast). Compose reads them through `MaterialTheme` plus `PulseTheme.colors`/`PulseTheme.type`
(line colours, `late`, `now`, `route`, callout containers). The font is bundled Public Sans with
tabular figures on both platforms. Icons are Material Symbols Rounded as `PulseIcons.*` (generated by
`scripts/gen-icons.py`; add a name there and rerun) and SF Symbols on iOS; no emoji in the UI.
Shared pieces: `LinePill`, `TransportIcon`, `DelayChip`, `Callout` (T4), `ScreenMessage` (T5),
`NoticeText`, in `ui/components` and `iosApp/JourneyActivityShared/Components.swift`. The remaining design
work is planned in `docs/design/implementation-plan.md`.

**Home-screen widgets** (At a glance, Departures, Fastest route, on both apps). What they show is loaded and
arranged in `commonMain` by `BoardWidgetSource` and `data/widget/BoardWidgets.kt` (tested), through
the cached repositories — never around them. The Glance widgets are in `app/.../widget/`: each
refresh builds a `*View` with strings and times resolved and stores it as JSON in the widget's
Glance state, so drawing never loads anything. `WidgetRefresh` refreshes all of them every 15 min
through WorkManager (`updatePeriodMillis` is 0) and once when `AppActivity` stops. In between, an inexact alarm
at the next departure shown (`WidgetRefresh.scheduleRedraw`) redraws them without what has left
(`TimedView.without`), loading anew only a widget with nothing left to show. Only the
picker's labels and descriptions are Android string resources.

The iOS widgets (WidgetKit, iOS 16.2+) live in the `JourneyActivity` extension beside the Live
Activity (`iosApp/JourneyActivity/HomeWidget*.swift`). The extension is its own process: it links the
static `Shared` framework (its own "Compile Kotlin Framework" phase; `-Wl,-U,_FIRCLSExceptionRecordNSException`
leaves CrashKiOS's Crashlytics hook unresolved, since the widget never enables crash reporting) and
starts Koin itself through `PulseTransitWidgets`. Settings and the Room cache are in the App Group
`group.com.homieapps.pulsetransit` (`iosMain/.../data/AppGroup.kt`; both targets' entitlements), so
the widgets read what the board does; the app copies settings from its own defaults into the group
once. Timelines reload every 15 min, with an entry a minute that drops departed times; the app asks
WidgetKit to reload when it goes to the background and when Settings closes. From iOS 17 the edit
sheet picks a widget's stop or destination (App Intents, `ConfigurableDeparturesWidget`); the iOS 16
versions have their own kinds and offer no sizes from 17. Swift shared by the app and the extension
(theme, `L()`, weather wording) is in `iosApp/JourneyActivityShared/`; `L()` and the fonts read the
app's bundle, and `sync-ios-strings.py` also writes the extension a `widget_*` catalog for the
configuration titles. Widgets have a ~30 MB memory limit, so keep the extension's Kotlin path lean.

**Holiday icon.** On Norway's national day, 17 May (`NorwegianNationalDays`, the day in Norway's time zone, tested), the app icon is the board on the Norwegian flag, when the setting is on (`HolidayIcon.isDue`; Settings > Theme; on by default, not offered on the desktop: `holidayIconDefault`). Nothing checks in the background on either platform: the icon follows the day when the app is used. Android can only change an icon by enabling one of two launcher `activity-alias`es of `AppActivity` (`LauncherIcon`): `.MainActivity`, the everyday one, keeps the name the activity had when it was the launcher entry so pinned icons survive, and `.HolidayLauncher` has the flag icon. Disabling a launcher entry closes the task opened through it, so the swap is made as `AppActivity` stops, never while it is on screen or a journey is followed. Explicit intents go to `AppActivity`, never to an alias. iOS changes an icon only while the app is open and shows its own alert each time, so on the day the board first asks (`HolidayAppIcon.shouldOffer`, once a day, saying the icon will change back by itself) and afterwards restores the everyday icon unasked (`restoreIfOver`), both when the app becomes active and when Settings closes (alternate icon `AppIconHoliday`, `ASSETCATALOG_COMPILER_ALTERNATE_APPICON_NAMES`). Both icons come from the same shapes: `ic_launcher_holiday_*.xml`, and `scripts/render-ios-icon.swift <png> holiday`. Android's themed icon is `ic_launcher_monochrome.xml`, the board with its rows cut out; change it with `ic_launcher_foreground.xml`.

**Rating prompt and feedback.** `ReviewPrompter` (`data/review/`, tested) counts the days the board showed live departures (reported by `StopBoardViewModel`, not for a sample place) and is due after 5 such days over at least a week, only on a day the board has already worked, at most every 120 days and never on an always-on wall display. Each app asks it 20 s after coming to the front and shows the store's own prompt (Play In-App Review in `AppActivity`, StoreKit in `ReviewPrompt.swift`), which decides for itself whether to appear. "Send feedback" in Settings > About opens an email to `Feedback.email` with the app version and device filled in (`Feedback.mailto`); the address is kept shifted in the source, never spelled out in the repo.

**Modes** (`AppMode`, chosen on first launch by `ModeSelectionViewModel`, changeable in Settings): `BOARD` is the wall display described below; `ON_SPOT` follows the device. Both run through the same `StopBoardViewModel` and departures pipeline: in on-spot mode `favorites` holds the one selected nearby stop, routes come from the live fix via `getTripOptions` (several alternatives per destination, `fastestTrips` is a list per destination), and the wall-board features (pixel shift, auto-dim, camera wake, full screen, always-on, night refresh stretch) are off. `DeviceFollower` does the following: precise then approximate fix, acting only after 20 m of movement and at most every 15 s. Settings screens show only the sections for the current mode. An install from before modes with stops or destinations counts as `BOARD`, so wall displays are not stopped by the first-launch prompt.

**Walking pace** (`data/pace/`, on-spot mode only). The app learns how fast the user walks from fixes it
already gets: the on-spot board's `DeviceFollower` and a followed journey's walk legs (`JourneyTracker`,
preferred while it runs). `LocationResult.Fix` carries the fix's time, accuracy and speed for it.
`WalkingBoutDetector` turns fixes into walking bouts and `WalkingPace` holds the proposal rule (enough
bouts on several days, the median mapped to a `WalkingSpeed` with dead zones, declines remembered);
`WalkingPaceRecorder` (a Koin single) feeds both ViewModels' `walkingSpeedProposal`. Only per-bout
speeds with a day stamp are kept, as JSON in the never-backed-up device-state store
(`SettingsRepository.getWalkingPace`), in memory only without one; nothing leaves the device and the
setting changes only when the user accepts. Board mode measures and proposes nothing, and nor does a
sample place.

**On board** (`data/onboard/`, on-spot mode only, tested in `OnBoardTest.kt`; design in `docs/design/on-board.md`). When the device moves like a vehicle (`RideDetector`: fixes over 4 m/s for 10 s, accuracy within 50 m) the board asks "Which line are you on?" as a bottom sheet, once per ride; after "Not on transport" it asks again only once the user has walked (a `WalkingBoutDetector` bout) and 15 min have passed, and Settings > On board turns it off (`isRideQuestionEnabled`). Candidates are the trips that called near the recent fixes (`getPassingCalls`, Entur's `nearest` quays) and those that left the stop the user was last at (`getStopCalls`), ranked by `RideMatcher` (each trip's position interpolated between its stops by live times, compared with the fixes; one that left the user's stop fits even without fixes, as on the underground metro). Ruter has no vehicle positions in Entur, so none are used. "I'm on this one" in a departure's details starts a ride by hand, and "On board?" beside the nearest stop's name opens the line picker at once (`openLinePicker`; what left the stop the user was at, then what passed nearby, filtered by a typed line number: `RideQuestion.OtherLines.leftAtStop`/`nearby`). The question offers up to three lines a tap each, the best marked when it fits clearly, and the lines are looked up at the first sign of a vehicle (`RideDetector.mayBeInVehicle`, `prefetchRideCandidates`) so it rarely opens on "Searching…". Where the user allows it, the platform's motion activity says "in a vehicle" sooner, and underground (`VehicleMotionSensor`: Activity Recognition with `ACTIVITY_RECOGNITION` on Android, Core Motion's `DeviceMotion.swift` behind the `MotionActivitySource` port on iOS, none on the desktop or in the iOS UI tests); it is read only while on-spot mode follows the device, and asked for only from "On board?", once, after the app's own explanation (`RideQuestion.AskMotionAccess`, remembered in the device-state store). While riding (`UiState.ride`) the stop panel shows the trip's stops (`RidePanel`) and routes are planned from its next stop a minute before it gets there (`getTripOptionsOnBoard`, `Ride.planningMillis`): Entur then offers staying on as the same service journey, which `OnBoardRoute.of` reads as "Stay on" / "Off at …". The ride ends past its last stop, after 2 min over 400 m off its way, on walking near one of its stops (`RideEndWatch`) or with "I got off", which the board's undo snackbar can take back (`BoardUndo.RideEnded`). The ride lives only in the ViewModel. Both apps draw it from the same state (Compose: `ui/.../screens/OnBoardViews.kt`; iOS: `Board/OnBoardViews.swift`); rules the views share are in `:shared` (`UiState.onBoardRoute`, `UiState.rideGetOffs`, `Ride.canBoardByHand`). On iOS, `-PTUITestScenario onboard` seeds on-spot mode routing to Majorstuen, with fixture departures that can be boarded by hand and a metro that just left Oslo S for the question; `OnBoardUITests` drives both (it moves the simulated location, so it needs iOS 16.4).

**Stop direction** (`ui/sensors/StopDirection.kt`, on-spot mode only, tested in `StopDirectionTrackerTest`). Beside a nearby stop's distance (the stop picker's header, its sheet's rows, the folded stop label) the board shows the way to the stop, and must never mislead: `StopDirectionTracker` holds every rule, and platforms only feed it readings. An arrow, turned from the top of the screen, only from a trusted heading: the GPS course (`LocationResult.Fix.courseDegrees`/`courseAccuracyDegrees`) while walking with a good course accuracy and a fresh fix, else a calibrated compass (`CompassSensor`, true north) that has not disagreed with the course; it settles for 1.5 s before showing and goes at once. Otherwise nothing but the distance: no compass point in words, and no arrow for a stop within the fix's accuracy or from a fix without one. A screen reader hears the arrow's direction relative to the user ("350 m, ahead to the right"); the folded stop label is text only, so it never shows a direction. At the stop (`NearbyStop.isHere`: it shows as 0 m, or lies within the fix's accuracy and 50 m) there is neither distance nor arrow (`shownDistanceMeters`). The arrow fades and grows in and out and the space it takes is animated, so what follows glides (Compose: `AnimatedVisibility`, which the system's animator scale turns off; iOS: `stopDirectionAnimation`, off with Reduce Motion); Android draws it (`StopDistance`) with strokes following the text's weight, to match iOS's SF Symbol. Thresholds are the tracker's constants. `StopBoardViewModel.stopDirections` is its own `StateFlow` (it changes with each compass reading); the compass is cold like `motionEvents()` and runs only between `startCompass()`/`stopCompass()` (the stop panel's `LifecycleStartEffect`), in on-spot mode, while following, never at a sample place. Only while the compass is asked for (on-spot, not at a sample place) does `DeviceFollower` ask the platform for fixes every 2 m and second (`setDetailedFixes`, which renews the request), and 20 m apart otherwise, to save battery; either way only fixes 20 m apart reach `onLocation` and the walking pace, and the stop direction reads every fix (`onEveryFix`). Android: `CompassSensorImpl` (rotation vector, magnetometer accuracy HIGH, `GeomagneticField`); iOS: the `CompassSource` port; the desktop has none (`NoCompassSensor`), and IP fixes have no accuracy, so it shows the distance alone.

**Watch** (`data/journey/watch/`, Garmin first). A followed journey can also show on a watch. `WatchJourneyNotifier` wraps the platform's `JourneyNotifier` when the platform registers a `WatchLink` (the connected watch and its app) and a `WatchWording` in Koin; without them the tracker gets the phone's notifier as before. It asks the watch to open the app once as a journey starts, and sends the open app a `WatchPlan`: the journey from now to arrival as worded frames, timeline segments and the alerts to come, which the watch walks through by its own clock since the phone may be suspended. A plan is re-sent only when the watch does not already hold it (`isCoveredBy`). While the watch app is open (from its "start" to its "bye", or 150 s without an "alive") alerts come from the watch alone: the phone shows and schedules none, except a faster route, whose "Switch" only the phone has. "Stop following" on the watch stops the journey. The message format both ends share is `WatchMessages` (strings, 32-bit numbers and lists only; times in seconds). On Android the link is `GarminWatchLink` (`app/.../journey/`, Garmin's Connect IQ companion SDK, which talks through the Garmin Connect app; without that app there is simply no watch and nothing is shown or asked), worded by `AndroidWatchWording` from the notifications' own `JourneyProgressContent` and `JourneyAlertContent`; `GarminWatchLink.APP_ID` must match the watch app's manifest. A watch without the watch app is told where to get it: Settings > Journey alerts says so, and a followed journey's details offer it until it is installed or turned down (`JourneyAlertsViewModel.watchAppOffered`). Both get a "Get the watch app" button, which opens the app's Connect IQ Store page in Garmin Connect, to `GarminWatchApp.STORE_ID`, the id the store gave the listing (empty, they would only name the store). On iOS it is `GarminWatch` (`iosApp/.../Platform/GarminWatch.swift`, the ConnectIQ Swift package, linked with `-ObjC`) behind the `WatchSource` port. There the SDK only learns of a watch through a round trip to Garmin Connect, started by "Connect Garmin watch" in Settings > Journey alerts and answered on the `pulsetransit-ciq` URL scheme; the chosen watch is saved, and the SDK, which asks for Bluetooth, is never started before one is chosen (nor in UI tests). Settings shows nothing about a Garmin watch on an iPhone without Garmin Connect (`canOpenURL("gcm-ciq://")`), unless one was chosen before.

**Handoff** (`data/journey/JourneyHandoff.kt`, tested). A followed journey can be continued on another of the user's devices through the system's own handoff: Continue On from Android 17 (`AppActivity` calls `setHandoffEnabled` only while a journey is followed and answers `onHandoffActivityDataRequested`; the other device starts `AppActivity` with the payload among the intent's extras) and Handoff on iOS (`Platform/JourneyHandoff.swift`, an `NSUserActivity` of the type in `NSUserActivityTypes`). Each works between devices of its own platform only. The payload is the `TrackedJourney` as JSON without its live stops (`JourneyHandoff.encode`, a few kB); the receiving platform gives it to `JourneyHandoff.receive`, and `JourneyAlertsViewModel.onHandoff` follows it on from where it was, with no rationale (the mode was chosen on the other device) but with the system prompts that device never showed: nothing is followed where notifications are denied, times only where location is. Neither system says that another device took over, so the first one keeps following until the journey ends or is stopped there. On iOS the board (`StopBoardView`) shows the prompts for every `permissionRequest`, the rationale's too.

**Apple Watch** (`iosApp/WatchApp`, target `PulseTransitWatch`, watchOS 10+, embedded in the iOS app; pure SwiftUI, no Kotlin). It is a `WatchMirror`, not a `WatchLink`: watchOS suspends the app when the wrist drops, so it cannot show alerts of its own, and iOS brings the phone's notifications to the wrist anyway. So it takes nothing over and is only kept up to date: `WatchJourneyNotifier` gives the mirror the plan (without alerts) whenever it changes and the journey's end, `AppleWatch` (`Platform/AppleWatch.swift`) sends it as the WatchConnectivity application context (latest wins, delivered to a watch app that is not running, kept between launches), and the watch app (`WatchJourney`, `JourneyPlan.swift`, the same message format as Garmin's) walks through it by its own clock. "Stop following" comes back as a message, which wakes the iPhone app; out of reach it is queued. Its few labels are in `WatchApp/Localizable.xcstrings`, outside `sync-ios-strings.py`. Debug launch arguments for the watch simulator: `-PTDemo YES` shows a made-up journey without an iPhone (the store screenshots), `-PTPage 1` or `2` opens on "Coming up" or "Stop following", `-PTStop YES` sends "Stop following" five seconds after a journey arrives. The last is for checking both directions between paired simulators (`xcrun simctl pair <watch> <phone>`, install each app on its own simulator, then shut both down and boot them again: until then the phone reports the watch app as not installed and sends nothing). The simulators do not deliver `transferUserInfo`, the out-of-reach fallback, so only the direct message can be checked there.

**Board route alternatives** (`data/BoardRouteAlternatives.kt`, board mode only). Each saved destination is fetched as `ROUTES_PER_DESTINATION` routes (the first and 3 alternatives), from the saved location (`getTripOptions`) or, without one, from the favourite stops (`getTripOptionsFromStops`, one request per origin as for one route, the same departure from two origins listed once by `tripKey`). Both repository calls always fetch and cache at least that many and return what was asked, since the cache keeps one list per route key: the widget asking for 1 must not cut the board's cached alternatives. Which cards are expanded is a setting (`getRouteAlternativesShownIds`, also a switch in Settings > Destinations), never collapsed by the app; the control hides while a card has no alternatives left (`UiState.showsRouteAlternatives`/`canToggleRouteAlternatives`). Both apps draw them as the route cards below describe.

**Board route cards** (Compose: `ui/.../screens/routecards/`; rules: `shared/.../ui/layout/RouteCardLayout.kt`, tested in `RouteCardLayoutTest`). The cards above the stop panels form a grid laid out from the space the body has, never the device: `RouteCardLayout` gives the columns, each card's size class from its own width (`COMPACT`: clock and title over a wrapping leg chain; `REGULAR`: leave block, title over a timeline, arrival block; `WIDE`/`WALL`: the same in larger type with the next departures as a block on the right), and equal heights per grid row (`stretch`), except that a collapsed card beside an expanded one keeps the row's collapsed height, at the top (`cardHeights`). `RouteCardBands` gives each card its band along the bottom: a toggle bar for a saved destination with alternatives (collapsed it names the next departures, "Then 19:27 [R14] …  3 more"; tap or drag down to open, up to close; open, the alternatives are rows above it, as many as `BoardRouteAlternatives.visibleRows` lets fit, ending with "+N in details"), "No later routes" beside a banded card, or the searched-for destination's buttons. All cards share one density, the richest whose collapsed cards fit above the panels' `MIN_PANEL_HEIGHT_DP` as measured: `FULL`, then `RAIL` (bands give way to a full-height "+3" rail that opens the route search on that destination), `SHORT` (no route line), `LINE` (one line each); only then does the cards' area scroll. `RouteCardFitting` decides what fits a width (timeline segments, captions shown whole or not at all, walk minutes dropped before the chain, the meta line, the next departures). Compose measures every card at each density in one layout pass (`SubcomposeLayout` in `BoardBody.kt`), so nothing shows before it is measured. iOS (`iosApp/iosApp/Board/BoardRouteCards.swift`, `RouteCardView.swift`, `RouteCardFooters.swift`, `RouteCardParts.swift`, `RouteCardStyle.swift`) follows the same rules without iOS 16's `Layout`: widths are measured before drawing (`CardMeasurer`, UIKit text metrics at the Dynamic Type size, whose body scale is the rules' font scale) and fed to `RouteCardFitting`; heights come from copies of every card at every density laid out out of sight (opacity 0, hidden from accessibility) that report through `CardProbeKey`, and no card shows until they all have. Rules both apps need live in the shared file, never in one app's views (e.g. `RouteCardBands.own`, `RouteCardFitting.flowRows`). The searched-for destination's card has no alternatives. Debug launch arguments for looking at them on iOS: `-PTUITestScenario three` adds Lillestrøm and Gardermoen (walk, bus, walk, metro, tram, walk, FLY1) to the `-PTUITest` board, `-PTUITestExpanded YES` opens every card.

**Map actions** (`data/MapLinks.kt`, tested). A walk in a route's details hands where it leads to the maps app as a split button: the button performs the `MapAction` chosen last (`SHOW_ON_MAP`, a named pin; `WALKING_ROUTE`, the route preview; `NAVIGATE`, turn-by-turn started at once), and its chevron's menu offers the other two, the one picked there becoming the button's from then on. Until the user picks, it shows on the map. The choice is one app-wide setting with no row in Settings (`SettingsRepository.getMapAction`), held in `StopBoardViewModel.UiState.mapAction` and changed through `chooseMapAction`, so the button updates at once; `MainScreen` provides it to every details sheet as `LocalMapActionChoice`. `MapLinks.uris` gives each platform's links in the order to try them, each list ending in a web link, and `walkDestination` names the pin. Android opens the first that resolves (`rememberOpenMap`), the desktop the web link. iOS (`Platform/MapsApp.swift`; the split button is `MapSplitButton` in `TripDetailsView.swift`, every details sheet given `state.mapAction` and `chooseMapAction`) opens a `comgooglemaps:` link only when `canOpenURL` allows it, then each web link until one opens. Neither Apple Maps nor Google Maps' documented iOS scheme has a link that starts navigation, so on iOS `NAVIGATE` gives the walking route's links and the app offers only the other two (`MapsApp.actions`), a saved `NAVIGATE` shown as the route (`MapsApp.offered`); `MapActionsUITests` checks the menu and the choice. Journey alerts keep their single "Open map", which starts navigation through the same links minus the web one.

**In-app maps** (Android: `ui/.../platform/WalkMap.android.kt`; iOS: `iosApp/iosApp/Board/WalkMapView.swift`; rules: `walkMap` in `data/TripDetails.kt` and `data/EncodedPolyline.kt`, tested). Each walk in a route's details shows a small map above its split button: the walk's way, its `WalkDestination` pin and, only where location access is already granted (never asked for from here), the user's position; tapping it performs the button's current `MapAction`. The way is Entur's `pointsOnLink` (a Google encoded polyline), kept encoded on `TripLeg.walkPath` for walks only (rides' ways are long and no map draws them), so it rides in the trip cache's legs JSON with no schema change and costs the widgets a few hundred bytes a walk; `walkMap` decodes it, joining the zero-minute transfers after the walk as `walkDestination` does. Handoff leaves it out (`JourneyHandoff.encode`), and the watch plan never carried legs. Android draws a Google map in lite mode (`WalkMapView`, maps-compose): a still image with no gestures, so several sit in the scrolling sheet cheaply, with polylines, markers, the my-location dot, map taps and JSON styling (the dark style follows the theme) as a full map has them. There is deliberately **no map ID**: that keeps the Maps SDK on its free, unlimited SKU, and rules out cloud styling and advanced markers. The key comes from `pulseMapsApiKey` (Gradle property, environment variable, or the git-ignored `local.properties`; CI's secret `MAPS_API_KEY` in the release build) into the manifest's `com.google.android.geo.API_KEY`; never commit it. A build without a key, a device without Google Play services, and the desktop show no map at all (not an empty box), and a walk with neither a way nor a destination has none either. Nor does a map that has not loaded: on both apps it is laid out at full size but takes no room, draws nothing and is neither heard nor tapped until the platform says it has drawn (Android's `onMapLoaded`; iOS's `mapViewDidFinishRenderingMap` with `fullyRendered`), then opens out (height and fade, the rows below gliding; instant with animations off or Reduce Motion). One that never loads simply stays hidden (no spinner, no message, no retry); reopening the sheet makes a new map, which tries again. Offline (tiles not cached), `onMapLoaded` does not fire, and with a key Google rejects it did not fire for a package that never had a valid one (tested on an emulator; "Authorization failure" is only logged), so neither shows a blank box. A package that had a valid key before kept drawing tiles with a bogus one, presumably on Play services' cached token. iOS draws it with MapKit (free, no key, no dependency) as an `MKMapView` in a `UIViewRepresentable`, not an `MKMapSnapshotter` image: the map view draws Apple's logo and "Legal" link, which MapKit's terms require and a snapshot leaves to the app, follows light and dark, and draws the user's dot (`showsUserLocation` only when location is already authorized). It is kept still (no scroll, zoom, rotation or POIs) so the sheet scrolls over it, its camera fits the way and pin, and the user once found within 1 km of them; a tap (not on "Legal") runs the split button's action, and VoiceOver reads it as one button named after the destination. The `-PTUITest` fixture's walks carry short ways, and `MapActionsUITests` checks the map scrolls with the sheet and opens the maps app (it waits for Apple's tiles, so it needs the network) and, with the debug launch argument `-PTWalkMapFails YES` (every map treated as failed), that a map that does not load is not there at all.

**State**: each ViewModel exposes a single `UiState` data class through one `MutableStateFlow`. Settings are not reactive — screens call `viewModel.loadSettings()` from a `LaunchedEffect` on navigation entry to re-read SharedPreferences, which is how changes made on the Settings screen reach the main board.

**Always-on display machinery** (mostly wired through `StopBoardViewModel`):

- Auto-refresh loop with a dynamic interval: base interval multiplied ×5 during 00–05h and ×2 while the screen is dimmed (`calculateNextRefreshInterval`). Weather refreshes on its own 30-minute cadence inside the same loop.
- Screen wake/dim driven by sensors: ambient light via `ui/sensors/SystemSensorManager` (which also drives the `AUTO` theme mode), camera-based motion detection via `ui/sensors/CameraMotionDetector` (CameraX on Android, AVFoundation in `iosApp/.../Platform/FrontCamera.swift`). Each platform only samples the camera's luminance; the motion decision and its thresholds are the shared `MotionFrameDiff`, so a `CameraSensitivity` level means the same on both. iOS has no public ambient light sensor: `EstimatedLightSource` derives lux from the camera's exposure while it runs, else from screen brightness, so `AUTO` on iOS is best-effort. `motionEvents()` is cold — the camera is open exactly while it is collected — and `MainScreen` drives it through `startCameraMotion()`/`stopCameraMotion()` from a `LifecycleStartEffect`. Both follow the same interface + `*Impl` convention as the repositories — the interfaces exist so `StopBoardViewModel` can be built on the JVM, since both implementations need a `Context`. The interfaces are in `commonMain`; register the `*Impl` in `androidPlatformModule` and depend on the interface.
- OLED burn-in protection via `ui/pixelshift/PixelShift.kt` (in `:ui`), configured by `BurnInProtectionLevel`. The offsets and timing come from the UI-free `PixelShiftSchedule`, so another platform can shift by the same rules.
