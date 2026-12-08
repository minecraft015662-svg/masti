# NOVA MUSIC — Build Error Fix Report

## Source errors from the supplied Gradle screenshot

The screenshot reported four Kotlin compiler diagnostics:

1. `AudiusApi.kt:518:91` — unresolved reference `Locale`.
2. `NovaApp.kt:16:32` — missing `context` argument for `MemoryCache.Builder`.
3. `NovaApp.kt:16:50` — the `Application` instance was passed where a `Double` was expected by `maxSizePercent`.
4. `NovaApp.kt:16:64` — too many arguments passed to `maxSizePercent`.

## Changes applied

### `AudiusApi.kt`

Added `import java.util.Locale`. The existing `uppercase(Locale.ROOT)` call is retained, making version-label normalization locale-independent and resolving the missing symbol.

### `NovaApp.kt`

Changed the Coil memory cache builder to the API shape indicated by the project's resolved dependency/compiler diagnostics:

```kotlin
MemoryCache.Builder(this@NovaApp).maxSizePercent(0.20).build()
```

The context is now supplied to `MemoryCache.Builder`, and `maxSizePercent` receives only its expected `Double` percentage. The disk-cache directory, disk-cache size, GIF decoder selection, and crossfade remain unchanged.

## Verification

- All prior source regression suites pass: streaming repair 29/29, search fix 27/27, SongMatcher fixtures 23/23, massive-overhaul source checks 52/52.
- New screenshot-specific checks: 6/6 pass.
- `NovaApp` is still registered in `AndroidManifest.xml`.
- The project archive was integrity-checked after packaging.

## Build limitation

A full Gradle build was not run in this environment: the project has no Gradle wrapper, no system Gradle executable, and no Android SDK is installed or configured (`ANDROID_HOME` and `ANDROID_SDK_ROOT` are unset). Therefore these source corrections address the four reported compiler errors, but they do not establish that the entire Android project now compiles or that an APK has been produced. Run `assembleDebug` in Android Studio or in the configured CI runner to reveal any additional compiler or resource errors.
