# Minis for Windows

Windows desktop build of [OpenMinis](https://github.com/OpenMinis/OpenMinis), ported from the
official Android source at tag `0-beta-build48`.

The rule for this port: **the UI is not re-drawn.** Every screen, component, colour and
layout comes from the upstream Kotlin/Compose source, compiled as desktop code. What is
replaced is only the platform layer:

| Upstream (Android) | This build (Windows) |
|---|---|
| PRoot Linux sandbox | PowerShell |
| Room + Android SQLite | Room KMP + bundled SQLite |
| DataStore / SharedPreferences | JSON + files under `%LOCALAPPDATA%\Minis` |
| Services, notifications, accessibility | Windows equivalents, or omitted |
| iCloud sync | self-hosted sync (planned) |

## Layout

```
src/android/...        upstream Android source, untouched
src/shared/...         upstream shared specs and assets, untouched
src/desktop/
  port/upstream-files.txt   which upstream files are compiled as desktop code
  src/main/kotlin/com/openminis/desktop/   Windows platform layer
  src/main/kotlin/android/...              shims for Android framework APIs
```

`port/upstream-files.txt` is the contract: files listed there are copied verbatim from
`src/android/app/src/main/java` at build time and compiled. It grows package by package,
and a file in that list is never edited — differences live in the platform layer or shims.

## Build

Compiling needs JDK 17 and ~3 GB of RAM, which the iPad dev environment does not have:
GitHub Actions builds and packages on `windows-latest`
(`.github/workflows/desktop-windows.yml`).

```powershell
cd src/desktop
gradle packageMsi     # → build\compose\binaries\main\msi\*.msi
gradle run            # run without packaging
```

## Licensing

GPLv3, inherited from OpenMinis. Upstream attribution and the original notices are kept.
