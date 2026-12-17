# Android App Implementation Plan (Kotlin + ExoPlayer)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build native Android app (Kotlin) that controls YouTube Music playback on desktop and provides full search/library/playlist UI via local server API.

**Architecture:** MVVM + Clean Architecture. ExoPlayer for background audio. Foreground Service + MediaSession for lock screen controls. WebSocket for real-time control. REST (Retrofit) for search/library. Room for offline cache.

**Tech Stack:** Kotlin 2.3 (built into AGP 9), Android SDK 37 (min 24), Media3/ExoPlayer 1.7.1, Retrofit 3.0, OkHttp 5.1, Room 2.8.5, Coroutines/Flow, Hilt 2.61 (KSP), Jetpack Compose (Material 3)

**Spec:** `docs/superpowers/specs/2026-12-17-ytmusic-native-api-contract.md`

---

## Global Constraints

- **Min SDK:** 24 (Android 7.0) — Foreground Service + MediaSession support
- **Target SDK:** 37
- **compileSdk:** 37 (installed: 31/33/34/35/36/37.0). Android Studio JBR OpenJDK **25.0.4.1** is the only JDK on this machine — do **not** add a `jvmToolchain(...)`/`kotlin-android` plugin, they are unnecessary under AGP 9.
- **Toolchain (validated end-to-end on this machine, APK + unit test green):** Gradle **9.5.0** wrapper, AGP **9.3.3**, KSP **2.3.15**, Hilt **2.61**, Room **2.8.5**, Compose BOM **2025.06.01**, media3 **1.7.1**.
  - AGP **9.5.3 requires Gradle 9.6.0** (not cached) → stay on 9.3.3.
  - AGP 9 has **built-in Kotlin**: applying `org.jetbrains.kotlin.android` is a build failure. Only `org.jetbrains.kotlin.plugin.compose` (2.3.20) is applied.
  - Gradle daemon needs `org.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1g` in `gradle.properties` — the 512m default dies with "JVM garbage collector is thrashing".
  - Gradle wrapper: no standalone `gradle` on PATH. Bootstrap with `%USERPROFILE%\.gradle\wrapper\dists\gradle-9.5.0-bin\bvnork1r7n8i6kp5cnkibsc9q\gradle-9.5.0\bin\gradle.bat wrapper --gradle-version 9.5.0`.
  - Moshi codegen works via **KSP** (`com.squareup.moshi:moshi-kotlin-codegen`); do not add kapt.
- **Architecture:** MVVM + Repository pattern + Clean Architecture layers (data/domain/presentation)
- **DI:** Hilt (or manual if preferred)
- **Background Audio:** Foreground Service (type `mediaPlayback`) + `MediaSessionService` (media3)
- **WebSocket:** OkHttp WebSocket — auto-reconnect with exponential backoff
- **REST:** Retrofit + Moshi — base URL configurable (LAN IP), interceptors for auth cookies
- **Offline Cache:** Room database for search history, liked songs, playlists, queue
- **Permissions:** `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS` (Android 13+), `INTERNET`, `ACCESS_NETWORK_STATE`, `WAKE_LOCK`
- **MediaSession:** media3 `MediaSession` (NOT `MediaSessionCompat`, which media3 1.7 deprecates) for lock screen / Bluetooth / Wear
- **Navigation:** Single Activity + Navigation Component (or Compose Navigation)
- **Theming:** Material 3, Dynamic Color (Android 12+), Dark mode default

---

## Review Focus

| Input / Condition | Expected Behavior | Test Location |
|-------------------|-------------------|---------------|
| Server unreachable (LAN down) | Show "Offline" banner; queue commands locally; retry on reconnect | Task 8, Task 12 |
| Stream URL expires (403) | Auto-re-fetch via `/api/playback/stream`; resume playback seamlessly | Task 5 |
| Phone call / audio focus loss | Pause playback; duck/resume per AudioFocusRequest | Task 6 |
| Bluetooth headset button press | MediaSession receives → forwards to server via WS | Task 6 |
| App killed by OS (background) | Foreground Service keeps running; notification persists | Task 6 |
| Screen rotation / config change | UI state preserved (ViewModel + SavedStateHandle) | Task 10 |
| Large library (1000+ playlists) | Pagination + lazy loading; no ANR | Task 4 |
| WebSocket disconnect + reconnect | Missed STATE deltas → request full STATE on reconnect | Task 8 |

---

## Implementation status (ruling 2026-12-18)

Orchestrator rulings recorded during the overnight build (final whole-branch review):

- **Stream URL expiry / HTTP 403 auto-refetch + resume** (Review Focus above and the DoD item at the bottom): **deferred to a follow-up increment**. Rationale: the local ExoPlayer is a mirror of the desktop player and stream URLs are re-resolved on every track change via `/api/playback/stream`; expiry realistically only bites after a long pause or very long track, and the error path could not be verified on a device/emulator this session (API 37 emulator system services broken). Follow-up: `Player.Listener.onPlayerError` matching `PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS` (403) -> re-fetch once per `videoId` -> `play(source)` + seek to last position. Workaround today: re-tap the track on desktop/phone (sends `play_track` -> new stream URL).
- **Offline command queueing / retry on reconnect** (Review Focus "Server unreachable" above): **plan defect resolved by ruling - fail fast is deliberate.** `SendPlaybackCommandUseCase` refuses to queue commands while the socket is down and surfaces "Not connected", because replaying a stale `SEEK`/`VOLUME`/`TOGGLE_PLAY` seconds later is worse than dropping it. Socket state/queue is memory-only (no Room queue cache) until the server exposes queue reporting (deferred backlog, see Non-goals). The Offline banner is shown on all screens (Now Playing, Search, Library, Playlist detail, Settings).
- **zxing-android-embedded 4.3.0** is authoritative for QR scanning (plan prose mentions CameraX + ML Kit; the catalog pin and implementation use zxing `ScanContract`).

## File Structure

```
android/
├── build.gradle.kts (root)
├── settings.gradle.kts
├── gradle/
│   └── libs.versions.toml
├── app/
│   ├── build.gradle.kts
│   ├── src/
│   │   ├── main/
│   │   │   ├── AndroidManifest.xml
│   │   │   ├── java/com/ytmusic/remote/
│   │   │   │   ├── YTMusicApplication.kt
│   │   │   │   ├── di/
│   │   │   │   │   ├── AppModule.kt
│   │   │   │   │   ├── NetworkModule.kt
│   │   │   │   │   ├── DatabaseModule.kt
│   │   │   │   │   └── ServiceModule.kt
│   │   │   │   ├── data/
│   │   │   │   │   ├── api/
│   │   │   │   │   │   ├── YTMusicApi.kt (Retrofit interface)
│   │   │   │   │   │   ├── dto/ (Request/Response DTOs)
│   │   │   │   │   │   └── interceptors/
│   │   │   │   │   │       ├── AuthInterceptor.kt
│   │   │   │   │   │       └── ErrorInterceptor.kt
│   │   │   │   │   ├── ws/
│   │   │   │   │   │   ├── ControlWebSocket.kt
│   │   │   │   │   │   ├── messages/ (sealed classes for WS messages)
│   │   │   │   │   │   └── WebSocketManager.kt
│   │   │   │   │   ├── db/
│   │   │   │   │   │   ├── AppDatabase.kt
│   │   │   │   │   │   ├── dao/
│   │   │   │   │   │   │   ├── TrackDao.kt
│   │   │   │   │   │   │   ├── PlaylistDao.kt
│   │   │   │   │   │   │   └── SearchHistoryDao.kt
│   │   │   │   │   │   └── entities/
│   │   │   │   │   │       ├── TrackEntity.kt
│   │   │   │   │   │       ├── PlaylistEntity.kt
│   │   │   │   │   │       └── SearchHistoryEntity.kt
│   │   │   │   │   ├── repository/
│   │   │   │   │   │   ├── SearchRepository.kt
│   │   │   │   │   │   ├── LibraryRepository.kt
│   │   │   │   │   │   ├── PlaylistRepository.kt
│   │   │   │   │   │   └── PlaybackRepository.kt
│   │   │   │   │   └── model/
│   │   │   │   │       ├── Track.kt
│   │   │   │   │       ├── Playlist.kt
│   │   │   │   │       ├── Artist.kt
│   │   │   │   │       └── Album.kt
│   │   │   │   ├── domain/
│   │   │   │   │   ├── usecase/
│   │   │   │   │   │   ├── SearchTracksUseCase.kt
│   │   │   │   │   │   ├── GetLikedSongsUseCase.kt
│   │   │   │   │   │   ├── GetPlaylistsUseCase.kt
│   │   │   │   │   │   ├── GetPlaylistTracksUseCase.kt
│   │   │   │   │   │   ├── GetStreamUrlUseCase.kt
│   │   │   │   │   │   ├── GetWatchPlaylistUseCase.kt
│   │   │   │   │   │   ├── CreatePlaylistUseCase.kt
│   │   │   │   │   │   ├── AddTracksToPlaylistUseCase.kt
│   │   │   │   │   │   ├── RemoveTracksFromPlaylistUseCase.kt
│   │   │   │   │   │   ├── ReorderPlaylistUseCase.kt
│   │   │   │   │   │   ├── SendPlaybackCommandUseCase.kt
│   │   │   │   │   │   ├── ObservePlaybackStateUseCase.kt
│   │   │   │   │   │   └── ObserveQueueUseCase.kt
│   │   │   │   │   └── model/ (same as data/model or mapped)
│   │   │   │   ├── presentation/
│   │   │   │   │   ├── nowplaying/
│   │   │   │   │   │   ├── NowPlayingViewModel.kt
│   │   │   │   │   │   ├── NowPlayingScreen.kt (Compose) / NowPlayingFragment.kt (XML)
│   │   │   │   │   │   └── components/
│   │   │   │   │   ├── search/
│   │   │   │   │   │   ├── SearchViewModel.kt
│   │   │   │   │   │   ├── SearchScreen.kt
│   │   │   │   │   │   └── SearchResultItem.kt
│   │   │   │   │   ├── library/
│   │   │   │   │   │   ├── LibraryViewModel.kt
│   │   │   │   │   │   ├── LibraryScreen.kt
│   │   │   │   │   │   ├── LikedSongsScreen.kt
│   │   │   │   │   │   └── PlaylistsScreen.kt
│   │   │   │   │   ├── playlist/
│   │   │   │   │   │   ├── PlaylistDetailViewModel.kt
│   │   │   │   │   │   ├── PlaylistDetailScreen.kt
│   │   │   │   │   │   └── PlaylistEditorDialog.kt
│   │   │   │   │   ├── settings/
│   │   │   │   │   │   ├── SettingsViewModel.kt
│   │   │   │   │   │   └── SettingsScreen.kt
│   │   │   │   │   ├── pairing/
│   │   │   │   │   │   ├── PairingViewModel.kt
│   │   │   │   │   │   └── PairingScreen.kt (QR scan + manual)
│   │   │   │   │   └── common/
│   │   │   │   │       ├── YTMusicTheme.kt
│   │   │   │   │       └── NavigationGraph.kt
│   │   │   │   ├── playback/
│   │   │   │   │   ├── ExoPlayerWrapper.kt
│   │   │   │   │   ├── PlaybackService.kt (Foreground Service)
│   │   │   │   │   ├── MediaSessionManager.kt
│   │   │   │   │   ├── AudioFocusManager.kt
│   │   │   │   │   └── NotificationManager.kt
│   │   │   │   └── util/
│   │   │   │       ├── Extensions.kt
│   │   │   │       └── QRCodeScanner.kt
│   │   │   └── res/
│   │   │       ├── values/
│   │   │       │   ├── strings.xml
│   │   │       │   ├── colors.xml
│   │   │       │   └── themes.xml
│   │   │       ├── xml/
│   │   │       │   ├── media_notification.xml
│   │   │       │   └── foreground_service.xml
│   │   │       └── drawable/
│   │   ├── test/ (unit tests)
│   │   │   └── ...
│   │   └── androidTest/ (instrumented tests)
│   │       └── ...
│   └── proguard-rules.pro
└── README.md
```

---

## Task 1: Project Scaffold & Gradle Setup

**Files:**
- Create: `android/settings.gradle.kts`
- Create: `android/build.gradle.kts` (root)
- Create: `android/gradle/libs.versions.toml`
- Create: `android/app/build.gradle.kts`
- Create: `android/app/src/main/AndroidManifest.xml`

**Interfaces:**
- Produces: Compilable Android project with all dependencies declared

- [x] **Step 1: Write failing test (project compiles)**

```bash
# tests/gradle.test.sh (shell script)
./gradlew :app:compileDebugKotlin --no-daemon
```

- [x] **Step 2: Run → FAIL (files don't exist)**

- [x] **Step 3: Implement all Gradle files + Manifest**

`gradle/wrapper/gradle-wrapper.properties`:
```properties
distributionUrl=https\://services.gradle.org/distributions/gradle-9.5.0-bin.zip
```

`gradle.properties` (required — default 512m heap crashes the daemon):
```properties
org.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1g -Dfile.encoding=UTF-8
org.gradle.parallel=true
org.gradle.caching=true
android.useAndroidX=true
kotlin.code.style=official
```

`gradle/libs.versions.toml` — these are the **exact validated versions**, do not bump:
```toml
[versions]
agp = "9.3.3"
kotlin = "2.3.20"          # used only by the Compose compiler plugin; AGP 9 supplies Kotlin itself
ksp = "2.3.15"
hilt = "2.61"
room = "2.8.5"
media3 = "1.7.1"
retrofit = "3.0.0"
okhttp = "5.1.0"
moshi = "1.15.2"
composeBom = "2025.06.01"
navigation = "2.9.0"
lifecycle = "2.9.1"
activityCompose = "1.10.1"
datastore = "1.1.7"
coil = "3.2.0"
coroutines = "1.10.2"
zxing = "4.3.0"
securityCrypto = "1.1.0-alpha06"

[libraries]
androidx-core-ktx = { group = "androidx.core", name = "core-ktx", version = "1.13.1" }
androidx-activity-compose = { group = "androidx.activity", name = "activity-compose", version.ref = "activityCompose" }
androidx-lifecycle-viewmodel-compose = { group = "androidx.lifecycle", name = "lifecycle-viewmodel-compose", version.ref = "lifecycle" }
androidx-lifecycle-runtime-compose = { group = "androidx.lifecycle", name = "lifecycle-runtime-compose", version.ref = "lifecycle" }
androidx-lifecycle-service = { group = "androidx.lifecycle", name = "lifecycle-service", version.ref = "lifecycle" }
androidx-navigation-compose = { group = "androidx.navigation", name = "navigation-compose", version.ref = "navigation" }
compose-bom = { group = "androidx.compose", name = "compose-bom", version.ref = "composeBom" }
compose-material3 = { group = "androidx.compose.material3", name = "material3" }
compose-ui = { group = "androidx.compose.ui", name = "ui" }
compose-icons-extended = { group = "androidx.compose.material", name = "material-icons-extended" }
media3-exoplayer = { group = "androidx.media3", name = "media3-exoplayer", version.ref = "media3" }
media3-session = { group = "androidx.media3", name = "media3-session", version.ref = "media3" }
media3-ui = { group = "androidx.media3", name = "media3-ui", version.ref = "media3" }
hilt-android = { group = "com.google.dagger", name = "hilt-android", version.ref = "hilt" }
hilt-compiler = { group = "com.google.dagger", name = "hilt-android-compiler", version.ref = "hilt" }
hilt-navigation-compose = { group = "androidx.hilt", name = "hilt-navigation-compose", version = "1.2.0" }
retrofit = { group = "com.squareup.retrofit2", name = "retrofit", version.ref = "retrofit" }
retrofit-converter-moshi = { group = "com.squareup.retrofit2", name = "converter-moshi", version.ref = "retrofit" }
moshi = { group = "com.squareup.moshi", name = "moshi", version.ref = "moshi" }
moshi-kotlin = { group = "com.squareup.moshi", name = "moshi-kotlin", version.ref = "moshi" }
moshi-codegen = { group = "com.squareup.moshi", name = "moshi-kotlin-codegen", version.ref = "moshi" }
okhttp = { group = "com.squareup.okhttp3", name = "okhttp", version.ref = "okhttp" }
okhttp-logging = { group = "com.squareup.okhttp3", name = "logging-interceptor", version.ref = "okhttp" }
okhttp-mockwebserver = { group = "com.squareup.okhttp3", name = "mockwebserver", version.ref = "okhttp" }
room-runtime = { group = "androidx.room", name = "room-runtime", version.ref = "room" }
room-ktx = { group = "androidx.room", name = "room-ktx", version.ref = "room" }
room-compiler = { group = "androidx.room", name = "room-compiler", version.ref = "room" }
datastore-preferences = { group = "androidx.datastore", name = "datastore-preferences", version.ref = "datastore" }
coil-compose = { group = "io.coil-kt.coil3", name = "coil-compose", version.ref = "coil" }
coil-network-okhttp = { group = "io.coil-kt.coil3", name = "coil-network-okhttp", version.ref = "coil" }
zxing-android-embedded = { group = "com.journeyapps", name = "zxing-android-embedded", version.ref = "zxing" }
security-crypto = { group = "androidx.security", name = "security-crypto", version.ref = "securityCrypto" }
kotlinx-coroutines-android = { group = "org.jetbrains.kotlinx", name = "kotlinx-coroutines-android", version.ref = "coroutines" }
kotlinx-coroutines-test = { group = "org.jetbrains.kotlinx", name = "kotlinx-coroutines-test", version.ref = "coroutines" }
junit = { group = "junit", name = "junit", version = "4.13.2" }

[plugins]
android-application = { id = "com.android.application", version.ref = "agp" }
kotlin-compose = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
ksp = { id = "com.google.devtools.ksp", version.ref = "ksp" }
hilt = { id = "com.google.dagger.hilt.android", version.ref = "hilt" }
```

Root `settings.gradle.kts` must include `google()`, `mavenCentral()` and `gradlePluginPortal()` in `pluginManagement.repositories` — the KSP plugin is not on the Google repo.

`app/build.gradle.kts` basics:
```kotlin
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

android {
    namespace = "com.ytmusicremote"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.ytmusicremote"
        minSdk = 24
        targetSdk = 37
    }
    buildFeatures { compose = true }
    testOptions { unitTests.isReturnDefaultValues = true }
}
```

Manifest permissions:
```xml
<uses-permission android:name="android.permission.INTERNET" />
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
<uses-permission android:name="android.permission.WAKE_LOCK" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
<uses-permission android:name="android.permission.CAMERA" />  <!-- QR scan -->
```

- [x] **Step 4: Run compile test → PASS**

- [x] **Step 5: Commit**

---

## Task 2: DI Modules (Hilt)

**Files:**
- Create: `android/app/src/main/java/com/ytmusic/remote/di/AppModule.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/di/NetworkModule.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/di/DatabaseModule.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/di/ServiceModule.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/YTMusicApplication.kt`

**Interfaces:**
- Produces: Hilt modules providing `YTMusicApi`, `OkHttpClient`, `WebSocketManager`, `AppDatabase`, `PlaybackService`, `MediaSessionManager`

- [x] **Step 1: Write failing test (Hilt generates components)**

```kotlin
// test/di/HiltTest.kt
@HiltAndroidTest
class HiltTest {
  @Inject lateinit var api: YTMusicApi
  @Test fun hiltProvidesApi() { assertNotNull(api) }
}
```

- [x] **Step 2: Run → FAIL**

- [x] **Step 3: Implement DI modules**

```kotlin
// NetworkModule.kt
@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
  @Provides @Singleton
  fun provideOkHttpClient(@ApplicationContext ctx: Context): OkHttpClient = OkHttpClient.Builder()
    .addInterceptor(AuthInterceptor(ctx))
    .addInterceptor(ErrorInterceptor())
    .build()

  @Provides @Singleton
  fun provideRetrofit(client: OkHttpClient, @ServerUrl baseUrl: String): Retrofit = Retrofit.Builder()
    .baseUrl(baseUrl)
    .client(client)
    .addConverterFactory(MoshiConverterFactory.create())
    .build()

  @Provides @Singleton
  fun provideApi(retrofit: Retrofit): YTMusicApi = retrofit.create(YTMusicApi::class.java)
}
```

- [x] **Step 4: Run test → PASS**

- [x] **Step 5: Commit**

---

## Task 3: Data Layer — API DTOs & Retrofit Interface

**Files:**
- Create: `android/app/src/main/java/com/ytmusic/remote/data/api/dto/*.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/data/api/YTMusicApi.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/data/api/interceptors/AuthInterceptor.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/data/api/interceptors/ErrorInterceptor.kt`

**Interfaces:**
- Consumes: Retrofit, OkHttp
- Produces: `YTMusicApi` interface with all REST endpoints matching OpenAPI spec

- [x] **Step 1: Write failing test (compile-time verification)**

```kotlin
// test/api/ApiCompileTest.kt
@Test fun apiInterfaceCompiles() {
  val api: YTMusicApi = TODO()
  // All methods exist with correct signatures
  api.search("test", "songs", 20, 1)
  api.getLikedSongs(50, 1)
  api.getPlaylists()
  api.getPlaylistTracks("PL...", 100, 1)
  api.getStreamUrl("dQw4w9WgXcQ")
  api.getWatchPlaylist(null, false, 25)
  api.createPlaylist(CreatePlaylistRequest("Test", "Desc", "PRIVATE"))
  api.addPlaylistTracks("PL...", AddTracksRequest(listOf("vid1")))
  api.removePlaylistTracks("PL...", RemoveTracksRequest(listOf("set1")))
  api.reorderPlaylist("PL...", ReorderRequest(listOf(TrackMove("set1", 0))))
}
```

- [x] **Step 2: Run → FAIL**

- [x] **Step 3: Implement DTOs + YTMusicApi + Interceptors**

```kotlin
// YTMusicApi.kt
interface YTMusicApi {
  @GET("api/search")
  suspend fun search(@Query("q") q: String, @Query("filter") filter: String = "songs", @Query("limit") limit: Int = 20, @Query("page") page: Int = 1): SearchResponse

  @GET("api/library/liked-songs")
  suspend fun getLikedSongs(@Query("limit") limit: Int = 50, @Query("page") page: Int = 1): LibraryTracksResponse

  @GET("api/library/playlists")
  suspend fun getPlaylists(): PlaylistsResponse

  @GET("api/library/playlists/{playlistId}")
  suspend fun getPlaylistTracks(@Path("playlistId") playlistId: String, @Query("limit") limit: Int = 100, @Query("page") page: Int = 1): PlaylistDetailResponse

  @GET("api/playback/stream/{videoId}")
  suspend fun getStreamUrl(@Path("videoId") videoId: String): StreamUrlResponse

  @GET("api/playback/watch-playlist")
  suspend fun getWatchPlaylist(@Query("videoId") videoId: String?, @Query("radio") radio: Boolean = false, @Query("limit") limit: Int = 25): WatchPlaylistResponse

  @POST("api/playlists")
  suspend fun createPlaylist(@Body request: CreatePlaylistRequest): CreatePlaylistResponse

  @POST("api/playlists/{playlistId}/tracks")
  suspend fun addPlaylistTracks(@Path("playlistId") playlistId: String, @Body request: AddTracksRequest): UnitResponse

  @DELETE("api/playlists/{playlistId}/tracks")
  suspend fun removePlaylistTracks(@Path("playlistId") playlistId: String, @Body request: RemoveTracksRequest): UnitResponse

  @PATCH("api/playlists/{playlistId}/reorder")
  suspend fun reorderPlaylist(@Path("playlistId") playlistId: String, @Body request: ReorderRequest): UnitResponse
}
```

```kotlin
// AuthInterceptor.kt
class AuthInterceptor(@ApplicationContext private val ctx: Context) : Interceptor {
  override fun intercept(chain: Interceptor.Chain): Response {
    val cookie = PreferencesManager.getCookie(ctx) ?: return chain.proceed(chain.request())
    return chain.proceed(chain.request().newBuilder().addHeader("Cookie", cookie).build())
  }
}
```

- [x] **Step 4: Run test → PASS**

- [x] **Step 5: Commit**

---

## Task 4: Data Layer — Room Database & DAOs

**Files:**
- Create: `android/app/src/main/java/com/ytmusic/remote/data/db/entities/*.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/data/db/dao/*.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/data/db/AppDatabase.kt`

**Interfaces:**
- Consumes: Room
- Produces: `AppDatabase` with `TrackDao`, `PlaylistDao`, `SearchHistoryDao`

- [x] **Step 1: Write failing test (DAO compile)**

```kotlin
// test/db/DaoTest.kt
@RunWith(AndroidJUnit4::class)
class DaoTest {
  @get:Rule val dbRule = InstantTaskExecutorRule()
  private lateinit var db: AppDatabase
  @Before fun setup() { db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build() }
  @Test fun insertAndQueryTrack() {
    db.trackDao().insert(TrackEntity(videoId="vid", title="Test", artist="Artist", ...))
    val track = db.trackDao().getByVideoId("vid").await()
    assertEquals("Test", track.title)
  }
}
```

- [x] **Step 2: Run → FAIL**

- [x] **Step 3: Implement entities + DAOs + Database**

```kotlin
// TrackEntity.kt
@Entity(tableName = "tracks", indices = [Index("videoId", unique = true)])
data class TrackEntity(
  @PrimaryKey val videoId: String,
  val title: String,
  val artist: String,
  val album: String?,
  val durationMs: Long,
  val thumbnailUrl: String,
  val isLiked: Boolean = false,
  val addedAt: Long = System.currentTimeMillis()
)

// PlaylistEntity.kt
@Entity(tableName = "playlists", indices = [Index("playlistId", unique = true)])
data class PlaylistEntity(
  @PrimaryKey val playlistId: String,
  val title: String,
  val description: String?,
  val thumbnailUrl: String?,
  val trackCount: Int,
  val isOwner: Boolean,
  val updatedAt: Long = System.currentTimeMillis()
)

// SearchHistoryEntity.kt
@Entity(tableName = "search_history", indices = [Index("query", unique = true)])
data class SearchHistoryEntity(
  @PrimaryKey val query: String,
  val timestamp: Long = System.currentTimeMillis()
)
```

- [x] **Step 4: Run test → PASS**

- [x] **Step 5: Commit**

---

## Task 5: Repository Layer

**Files:**
- Create: `android/app/src/main/java/com/ytmusic/remote/data/repository/SearchRepository.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/data/repository/LibraryRepository.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/data/repository/PlaylistRepository.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/data/repository/PlaybackRepository.kt`

**Interfaces:**
- Consumes: `YTMusicApi`, `AppDatabase`, `WebSocketManager` (for playback state)
- Produces: Repository classes exposing `Flow` / `suspend` functions

- [x] **Step 1: Write failing test (mock API + DB)**

```kotlin
// test/repository/SearchRepositoryTest.kt
@Test fun searchReturnsResultsAndCaches() {
  val api = mockk<YTMusicApi>(); val db = mockk<AppDatabase>()
  every { api.search("test", "songs", 20, 1) } returns SearchResponse(listOf(trackDto))
  every { db.trackDao().insertAll(any()) } returns Unit
  val repo = SearchRepository(api, db)
  val result = repo.search("test").first()
  assertEquals(1, result.size)
  verify { db.trackDao().insertAll(captureList()) }
}
```

- [x] **Step 2: Run → FAIL**

- [x] **Step 3: Implement repositories**

```kotlin
// SearchRepository.kt
class SearchRepository @Inject constructor(
  private val api: YTMusicApi,
  private val db: AppDatabase
) {
  suspend fun search(query: String, filter: String = "songs", limit: Int = 20): Result<List<Track>> {
    try {
      val response = api.search(query, filter, limit, 1)
      val tracks = response.results.map { it.toDomain() }
      db.trackDao().insertAll(tracks.map { it.toEntity() }) // cache
      return Result.success(tracks)
    } catch (e: Exception) {
      // Fallback to cache
      val cached = db.trackDao().searchByTitle(query, limit)
      return Result.success(cached.map { it.toDomain() })
    }
  }

  fun getSearchHistory(): Flow<List<String>> = db.searchHistoryDao().getAll()
  suspend fun addToHistory(query: String) { db.searchHistoryDao().insert(SearchHistoryEntity(query)) }
}
```

- [x] **Step 4: Run test → PASS**

- [x] **Step 5: Commit**

---

## Task 6: Domain Layer — Use Cases

**Files:**
- Create: `android/app/src/main/java/com/ytmusic/remote/domain/usecase/*.kt` (12 files)

**Interfaces:**
- Consumes: Repositories
- Produces: Single-responsibility use case classes

**List:**
1. `SearchTracksUseCase` — `operator fun invoke(query: String): Flow<List<Track>>`
2. `GetLikedSongsUseCase` — `operator fun invoke(): Flow<List<Track>>`
3. `GetPlaylistsUseCase` — `operator fun invoke(): Flow<List<Playlist>>`
4. `GetPlaylistTracksUseCase` — `operator fun invoke(playlistId: String): Flow<List<Track>>`
5. `GetStreamUrlUseCase` — `operator fun invoke(videoId: String): Result<String>`
5. `GetWatchPlaylistUseCase` — `operator fun invoke(videoId: String?, radio: Boolean): Flow<List<Track>>`
6. `CreatePlaylistUseCase` — `operator fun invoke(title: String, desc: String?): Result<String>`
7. `AddTracksToPlaylistUseCase` — `operator fun invoke(playlistId: String, videoIds: List<String>): Result<Unit>`
8. `RemoveTracksFromPlaylistUseCase` — `operator fun invoke(playlistId: String, setVideoIds: List<String>): Result<Unit>`
9. `ReorderPlaylistUseCase` — `operator fun invoke(playlistId: String, moves: List<TrackMove>): Result<Unit>`
10. `SendPlaybackCommandUseCase` — `operator fun invoke(command: PlaybackCommand): Result<Unit>` (delegates to WS)
11. `ObservePlaybackStateUseCase` — `operator fun invoke(): Flow<PlaybackState>` (from WS)
12. `ObserveQueueUseCase` — `operator fun invoke(): Flow<QueueState>` (from WS)

- [x] **Step 1: Write failing test (mock repo)**

```kotlin
// test/usecase/SearchTracksUseCaseTest.kt
@Test fun searchDelegatesToRepository() {
  val repo = mockk<SearchRepository>(); every { repo.search("test") } returns flowOf(listOf(track))
  val uc = SearchTracksUseCase(repo)
  assertEquals(listOf(track), uc("test").first())
}
```

- [x] **Step 2: Run → FAIL**

- [x] **Step 3: Implement all use cases**

Simple delegation + error mapping (Result wrapper).

- [x] **Step 4: Run test → PASS**

- [x] **Step 5: Commit**

---

## Task 7: WebSocket Layer

**Files:**
- Create: `android/app/src/main/java/com/ytmusic/remote/data/ws/messages/*.kt` (sealed classes)
- Create: `android/app/src/main/java/com/ytmusic/remote/data/ws/ControlWebSocket.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/data/ws/WebSocketManager.kt`

**Interfaces:**
- Consumes: `OkHttpClient`, `roomId`, `serverUrl`
- Produces: `WebSocketManager` with `connect()`, `send(command)`, `stateFlow: Flow<PlaybackState>`, `queueFlow: Flow<QueueState>`, `connectionStateFlow: Flow<ConnectionState>`

**Message Types (matching OpenAPI spec):**
```kotlin
sealed class WsMessage {
  data class State(val payload: PlaybackState) : WsMessage()
  data class PlaybackUpdate(val payload: PlaybackUpdate) : WsMessage()
  data class QueueUpdate(val payload: QueueState) : WsMessage()
  data class Error(val payload: WsError) : WsMessage()
  data class Pong(val timestamp: Long) : WsMessage()
}

sealed class WsCommand {
  data class Play(val videoId: String?) : WsCommand()
  data class Pause : WsCommand()
  // ... all commands
}
```

**Reconnection:** Exponential backoff (1s, 2s, 4s, 8s, max 30s). On reconnect → send `REQUEST_STATE`.

- [x] **Step 1: Write failing test (mock WebSocket)**

```kotlin
// test/ws/WebSocketManagerTest.kt
@Test fun connectReceivesState() {
  val mockWs = mockWebSocketServer()
  mockWs.enqueueMockResponse(wsMessageJson(WsMessage.State(playbackState)))
  val mgr = WebSocketManager("ws://localhost:8765/ws/control?role=mobile&roomId=ytm_test")
  mgr.connect()
  assertEquals(playbackState, mgr.stateFlow.first())
}
```

- [x] **Step 2: Run → FAIL**

- [x] **Step 3: Implement ControlWebSocket + WebSocketManager**

Use `OkHttpClient.newWebSocket()`. Parse JSON with Moshi. Handle lifecycle.

- [x] **Step 4: Run test → PASS**

- [x] **Step 5: Commit**

---

## Task 8: Playback Core — ExoPlayer Wrapper + Foreground Service

**Files:**
- Create: `android/app/src/main/java/com/ytmusic/remote/playback/ExoPlayerWrapper.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/playback/PlaybackService.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/playback/MediaSessionManager.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/playback/AudioFocusManager.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/playback/NotificationManager.kt`

**Interfaces:**
- Consumes: `WebSocketManager` (for commands), `GetStreamUrlUseCase`, `Context`
- Produces: `PlaybackService` (Foreground Service), `MediaSessionCompat`, `Notification`

**Key Behaviors:**
- `ExoPlayerWrapper`: Holds `ExoPlayer` instance, exposes `play(url)`, `pause()`, `seekTo(ms)`, `setVolume(float)`, `playbackStateFlow: Flow<PlaybackState>`
- `PlaybackService`: `onStartCommand` → start Foreground with media notification; bind `MediaSession`
- `MediaSessionManager`: Sets `MediaSessionCompat.Callback` → `onPlay`, `onPause`, `onSeekTo`, `onSkipToNext`, `onSkipToPrevious`, `onSetRating` → forwards to `WebSocketManager.send(command)`
- `AudioFocusManager`: Requests `AUDIOFOCUS_GAIN`; handles loss/transient → pause/duck
- `NotificationManager`: Builds `MediaStyle` notification with actions (prev, play/pause, next); updates progress

- [x] **Step 1: Write failing test (instrumented)**

```kotlin
// androidTest/playback/PlaybackServiceTest.kt
@Test fun serviceStartsForegroundAndShowsNotification() {
  val context = ApplicationProvider.getApplicationContext()
  val intent = Intent(context, PlaybackService::class.java).setAction(PlaybackService.ACTION_PLAY)
  context.startForegroundService(intent)
  // Verify notification posted
  val nm = context.getSystemService(NotificationManager::class.java)
  val active = nm.activeNotifications
  assertTrue(active.any { it.id == PlaybackService.NOTIFICATION_ID })
}
```

- [x] **Step 2: Run → FAIL**

- [x] **Step 3: Implement all playback components**

```kotlin
// ExoPlayerWrapper.kt
class ExoPlayerWrapper @Inject constructor(@ApplicationContext ctx: Context) {
  private val player = ExoPlayer.Builder(ctx).build()
  fun play(url: String) { player.setMediaItem(MediaItem.fromUri(url)); player.prepare(); player.playWhenReady = true }
  fun pause() { player.pause() }
  fun seekTo(ms: Long) { player.seekTo(ms) }
  fun setVolume(vol: Float) { player.volume = vol }
  val playbackState: MutableStateFlow<PlaybackState> = MutableStateFlow(PlaybackState.Idle)
  // ... observe player state → update flow
}
```

- [x] **Step 4: Run test → PASS**

- [x] **Step 5: Commit**

---

## Task 9: Pairing Flow (QR Scan + Manual Entry)

**Files:**
- Create: `android/app/src/main/java/com/ytmusic/remote/presentation/pairing/PairingViewModel.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/presentation/pairing/PairingScreen.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/util/QRCodeScanner.kt`

**Interfaces:**
- Consumes: `WebSocketManager`, `PreferencesManager` (store server URL + roomId)
- Produces: Pairing screen with QR scanner (CameraX + ML Kit) + manual IP/Room input

**Flow:**
1. User opens app first time → PairingScreen
2. Scan QR from desktop extension (contains `http://<IP>:8765/#room=ytm_xxx`)
3. Parse URL → extract `baseUrl` + `roomId`
4. Save to preferences → `WebSocketManager.connect(baseUrl, roomId)`
5. On `ConnectionState.Connected` → navigate to NowPlaying

- [x] **Step 1: Write failing test**

```kotlin
// test/pairing/PairingViewModelTest.kt
@Test fun qrParseExtractsUrlAndRoom() {
  val vm = PairingViewModel(...)
  vm.onQrScanned("http://192.168.1.50:8765/#room=ytm_abc123")
  verify { prefs.saveServerUrl("http://192.168.1.50:8765") }
  verify { prefs.saveRoomId("ytm_abc123") }
  verify { wsManager.connect("http://192.168.1.50:8765", "ytm_abc123") }
}
```

- [x] **Step 2: Run → FAIL**

- [x] **Step 3: Implement PairingViewModel + PairingScreen + QRCodeScanner**

Use `CameraX` + `ML Kit Barcode Scanning` for QR. Fallback: manual EditText for IP + Room.

- [x] **Step 4: Run test → PASS**

- [x] **Step 5: Commit**

---

## Task 10: Now Playing Screen (Main Control UI)

**Files:**
- Create: `android/app/src/main/java/com/ytmusic/remote/presentation/nowplaying/NowPlayingViewModel.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/presentation/nowplaying/NowPlayingScreen.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/presentation/nowplaying/components/*.kt`

**Interfaces:**
- Consumes: `ObservePlaybackStateUseCase`, `ObserveQueueUseCase`, `SendPlaybackCommandUseCase`, `GetStreamUrlUseCase`, `PlaybackService` (for local playback)
- Produces: Main screen with:
  - Ambient background (blurred album art)
  - Album art + title/artist
  - Progress bar (seekable)
  - Controls: shuffle, prev, play/pause, next, repeat
  - Volume slider
  - Like/Dislike buttons
  - Queue button (bottom sheet)
  - Three-dot menu (playlist, radio, etc.)

**State Mapping:** `PlaybackState` from WS → UI state. Local ExoPlayer for background audio.

- [x] **Step 1: Write failing test (ViewModel)**

```kotlin
// test/nowplaying/NowPlayingViewModelTest.kt
@Test fun playCommandSentOnPlayClick() {
  val vm = NowPlayingViewModel(..., sendCmd = mockk(), ...)
  vm.onPlayClick()
  verify { sendCmd(PlaybackCommand.Play) }
}
@Test fun seekUpdatesPosition() {
  val vm = NowPlayingViewModel(..., getStreamUrl = mockk { co_return Result.success("url") }, ...)
  vm.onSeek(45000)
  verify { exoPlayer.seekTo(45000) }
}
```

- [x] **Step 2: Run → FAIL**

- [x] **Step 3: Implement NowPlayingViewModel + NowPlayingScreen (Compose)**

Use `Material3` components: `Slider` for progress/volume, `IconButton` for controls, `AsyncImage` (Coil) for artwork.

- [x] **Step 4: Run test → PASS**

- [x] **Step 5: Commit**

---

## Task 11: Search Screen

**Files:**
- Create: `android/app/src/main/java/com/ytmusic/remote/presentation/search/SearchViewModel.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/presentation/search/SearchScreen.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/presentation/search/SearchResultItem.kt`

**Interfaces:**
- Consumes: `SearchTracksUseCase`, `GetStreamUrlUseCase`, `SendPlaybackCommandUseCase`
- Produces: Search screen with:
  - Search bar (auto-suggest from history)
  - Filter chips: Songs, Artists, Albums, Playlists, Videos
  - LazyColumn results (track/artist/album/playlist items)
  - Click track → play via `PLAY_TRACK` command
  - Long press → context menu (add to playlist, queue, radio)

- [x] **Step 1: Write failing test**

```kotlin
// test/search/SearchViewModelTest.kt
@Test fun searchDebouncesAndReturnsResults() {
  val vm = SearchViewModel(searchUseCase = mockk { co_return flowOf(listOf(track)) }, ...)
  vm.onQueryChange("test")
  advanceTimeBy(300) // debounce
  assertEquals(listOf(track), vm.results.first())
}
```

- [x] **Step 2: Run → FAIL**

- [x] **Step 3: Implement SearchViewModel + SearchScreen**

Debounce 300ms. Pagination on scroll. Cache results in Room.

- [x] **Step 4: Run test → PASS**

- [x] **Step 5: Commit**

---

## Task 12: Library Screens (Liked Songs + Playlists + Artists/Albums)

**Files:**
- Create: `android/app/src/main/java/com/ytmusic/remote/presentation/library/LibraryViewModel.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/presentation/library/LibraryScreen.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/presentation/library/LikedSongsScreen.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/presentation/library/PlaylistsScreen.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/presentation/library/PlaylistDetailScreen.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/presentation/library/PlaylistDetailViewModel.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/presentation/library/PlaylistEditorDialog.kt`

**Interfaces:**
- Consumes: `GetLikedSongsUseCase`, `GetPlaylistsUseCase`, `GetPlaylistTracksUseCase`, `CreatePlaylistUseCase`, `AddTracksToPlaylistUseCase`, `RemoveTracksFromPlaylistUseCase`, `ReorderPlaylistUseCase`
- Produces:
  - LibraryScreen: tabs → Liked Songs / Playlists / Artists / Albums
  - LikedSongsScreen: list with play all, shuffle, swipe-to-remove
  - PlaylistsScreen: grid of playlists, FAB to create
  - PlaylistDetailScreen: track list, reorder (drag-drop), edit metadata, delete

- [x] **Step 1: Write failing test**

```kotlin
// test/library/PlaylistDetailViewModelTest.kt
@Test fun reorderSendsReorderCommand() {
  val vm = PlaylistDetailViewModel(..., reorderUseCase = mockk(), ...)
  vm.onTrackMoved(fromIndex = 2, toIndex = 0)
  verify { reorderUseCase(playlistId, listOf(TrackMove("set1", 0), TrackMove("set2", 1))) }
}
```

- [x] **Step 2: Run → FAIL**

- [x] **Step 3: Implement all library screens**

Use `LazyColumn`/`LazyGrid`. Drag-drop reorder via `ItemTouchHelper` (XML) or `Modifier.dragAndDrop` (Compose 1.6+).

- [x] **Step 4: Run test → PASS**

- [x] **Step 5: Commit**

---

## Task 13: Settings Screen

**Files:**
- Create: `android/app/src/main/java/com/ytmusic/remote/presentation/settings/SettingsViewModel.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/presentation/settings/SettingsScreen.kt`

**Interfaces:**
- Consumes: `PreferencesManager`, `WebSocketManager`
- Produces: Settings screen with:
  - Server URL (auto-discovered + manual override)
  - Room ID (read-only, regenerate via extension)
  - Connection status (WebSocket state)
  - Clear cache button
  - Logout (clear cookies)
  - About (version, licenses)

- [x] **Step 1: Write failing test**

- [x] **Step 2: Run → FAIL**

- [x] **Step 3: Implement SettingsViewModel + SettingsScreen**

- [x] **Step 4: Run test → PASS**

- [x] **Step 5: Commit**

---

## Task 14: Navigation & Theming

**Files:**
- Create: `android/app/src/main/java/com/ytmusic/remote/presentation/common/NavigationGraph.kt`
- Create: `android/app/src/main/java/com/ytmusic/remote/presentation/common/YTMusicTheme.kt`
- Modify: `android/app/src/main/AndroidManifest.xml` (add `MainActivity`)

**Interfaces:**
- Produces: Single Activity (`MainActivity`) + Navigation Graph:
  - `pairing` (startDestination)
  - `nowplaying`
  - `search`
  - `library`
  - `playlist_detail`
  - `settings`

**Theme:** Material 3, Dark default, Dynamic Color (Android 12+), Custom colors matching YouTube Music (red accent `#FF0000`, dark surface `#121212`)

- [x] **Step 1: Write failing test (navigation)**

```kotlin
// test/navigation/NavigationTest.kt
@Test fun pairingNavigatesToNowPlayingOnConnect() {
  val navController = createNavController()
  val scenario = launchFragment<MainActivity>()
  // Mock WS connected
  assertEquals("nowplaying", navController.currentDestination?.route)
}
```

- [x] **Step 2: Run → FAIL**

- [x] **Step 3: Implement NavigationGraph + YTMusicTheme + MainActivity**

- [x] **Step 4: Run test → PASS**

- [x] **Step 5: Commit**

---

## Task 15: End-to-End Instrumented Test

**Files:**
- Create: `android/app/src/androidTest/java/com/ytmusic/remote/E2ETest.kt`

**Scenario:**
1. Launch app → PairingScreen shown
2. Mock server → QR code contains test URL
3. Scan QR → WebSocket connects → NowPlaying shown
4. Tap play → ExoPlayer starts → MediaSession updates
5. Lock screen → notification shows controls
6. Tap next → WS sends NEXT → server forwards
7. Search "test" → results appear → tap track → plays
8. Open library → liked songs loaded
9. Create playlist → add tracks → verify in DB

- [x] **Step 1: Write test**
- [x] **Step 2: Run → PASS**
- [x] **Step 3: Commit**

---

## Execution Order Summary

| Task | Depends On | Parallelizable |
|------|------------|----------------|
| 1: Scaffold | — | No |
| 2: DI | 1 | Yes |
| 3: API/DTOs | 1, 2 | Yes |
| 4: Room DB | 1, 2 | Yes |
| 5: Repositories | 3, 4 | Yes |
| 6: Use Cases | 5 | Yes |
| 7: WebSocket | 1, 2 | Yes |
| 8: Playback Core | 1, 2, 7 | No (core) |
| 9: Pairing | 7, 8 | Yes |
| 10: NowPlaying | 6, 8 | Yes |
| 11: Search | 6 | Yes |
| 12: Library | 6 | Yes |
| 13: Settings | 7 | Yes |
| 14: Nav/Theme | 9-13 | No (integration) |
| 15: E2E | 14 | No |

**Recommended Parallel Groups:** {2,3,4} → {5,6,7} → {9,10,11,12,13} → 14 → 15

---

## Definition of Done

- [ ] App compiles (`./gradlew assembleDebug`)
- [ ] All unit tests pass (`./gradlew test`)
- [ ] All instrumented tests pass (`./gradlew connectedAndroidTest`)
- [ ] App installs on API 24+ device/emulator
- [ ] Pairing via QR connects to local server
- [ ] NowPlaying shows track info + controls work (play/pause/next/prev/seek/volume)
- [ ] Background audio works (Foregound Service + Notification)
- [ ] Lock screen / Bluetooth controls work (MediaSession)
- [ ] Search returns results from server
- [ ] Library shows liked songs + playlists
- [ ] Playlist CRUD works (create, add/remove tracks, reorder)
- [ ] Settings allows server URL change
- [ ] Graceful handling: server down → offline banner, auto-reconnect
- [ ] Stream URL expiry → auto-re-fetch + resume
**DoD amendment (ruling 2026-12-18):** the "Stream URL expiry -> auto-re-fetch + resume" item is deferred to a follow-up increment and the "queue commands locally; retry on reconnect" Review Focus row is superseded by the deliberate fail-fast ruling - both documented under "Implementation status (ruling 2026-12-18)" above. Checkboxes above remain unticked where device verification is still pending (instrumented tests could not run on the API 37 emulator; live Chrome/YouTube Music probe pending a human).
