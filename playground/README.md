# Liminal UI Playground (development only)

A Windows/desktop window that runs the **same Compose UI** as the iOS app (`common/src`), inside an
iPhone 14 frame (390×844 pt, safe areas 47/34). It uses offline mock data. It is **never** part of the
IPA: `:ios` doesn't depend on it, and `verify/StaticChecksTest` enforces that.

## Provenance

- The JVM platform layer is `common/jvm` from upstream branch `android-app`, commit
  `5931b63562f75e6c4445a73859b26610ea8272bd` (GPL-3.0, same author). Only the playground uses it.
- At build time, `Net.kt` is copied, and an `Offline` OkHttp interceptor is inserted, so every request
  is answered locally (`Offline.kt`, which returns 503 for anything not mocked). A blocking
  `ProxySelector` is also set. The playground has no network access.
- Mock data (`Mock.kt`) is made up: 12 videos and 6 channels with generated thumbnails. No real
  user data is involved.
- Extra dev dependencies: OkHttp 5.4.0, quickjs-kt 1.0.5, Compose Hot Reload 1.0.0. OSV reports no
  known vulnerabilities in these versions (2026-12-13).

## Use

Needs JDK 21. Use JetBrains Runtime for Hot Reload.

```
gradlew :playground:run          # window with page / theme controls
gradlew :playground:shots        # renders Home, Search, Watch, Mini player, Settings × light/dark to build/shots (3x PNG)
gradlew :playground:hotRun --autoReload   # Compose Hot Reload: edit, save, see (manual: gradlew :playground:reload)
```

## Measured (Windows 11, JBR 21.0.11)

Auto-reload first failed on Windows: the recompiler runs `cmd /c gradlew.bat`, and with
`NoDefaultCurrentDirectoryInExePath` set in the environment, cmd doesn't search the project folder. The
playground's run tasks now clear that variable (`playground/build.gradle.kts`). This is development only.


| Path | Edit → visible |
|---|---|
| `hotRun --autoReload`, save in the editor (Phase 3.2) | **3.8–5.0 s**, state kept. Measured from the file write to the change on screen, two runs |
| `:playground:reload` (manual, state kept) | ~20 s on the first reload, ~15 s after that |
| Restart `:playground:run` (incremental build) | Fallback, ~10 s compile plus start-up |
| `:playground:shots` | 5–21 s per screen once dependencies are cached |
