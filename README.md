# File Integrity Checker

A cross-platform Kotlin/Compose desktop application that proves whether logical **file collections** contain the same content. It hashes files with SHA-256, persists row-oriented snapshots in SQLite, and compares duplicate-aware multisets. Paths are deliberately irrelevant in the default mode.

## Build, test, and run

Requires JDK 21 or newer. The Gradle 9.7.1 launcher is tested on JDK 21 and JDK
25; Kotlin compilation targets Java 21 bytecode without requiring a separate
JDK 21 installation when the build itself runs on a newer JDK.

```bash
./gradlew build
./gradlew :app:desktopTest
./gradlew :app:run
```

On Windows, use `gradlew.bat` instead. These text-only bootstrap scripts download
the pinned Gradle 9.7.1 distribution into `GRADLE_USER_HOME`, verify its official
SHA-256 checksum, and reuse it on later runs. No Wrapper JAR is committed.

GitHub Actions exercises the bootstrap scripts and runs the complete build on
Linux, Windows, and macOS with Java 21, plus a Java 25 compatibility build on
Linux. Generated Gradle binaries are intentionally not stored in this repository.

## Installers

Package the installer for the current operating system with:

```bash
./gradlew :app:packageDistributionForCurrentOS -PpackageVersion=1.0.0
```

The `Package installers` GitHub Action can also be run manually. A tag such as
`v1.2.3` automatically builds `.deb`, `.msi`, and `.dmg` installers on their
native runners, uploads them as workflow artifacts, and publishes a GitHub
Release containing all three files.

The first release supports Windows, macOS, and Linux desktop JVMs. `DirectoryCollection` and nested `CompositeFileCollection` are implemented. A mounted optical volume is selected as a directory; native drive discovery/eject is an adapter extension point.

## Verification semantics

| Policy | Identity | Rename | Move |
|---|---|---:|---:|
| `CONTENT` (default) | size + SHA-256 | yes | yes |
| `CONTENT_AND_FILENAME` | filename + size + SHA-256 | no | yes |
| `CONTENT_AND_PATH` | normalized relative path + size + SHA-256 | no | no |

Duplicate counts matter. Empty directories do not participate in `CONTENT`: this verifies file-content completeness, not the directory tree. Read/hash uncertainty produces `INDETERMINATE`, distinct from a proven `MISMATCH`.

## Current scope

Implemented: two-phase directory discovery/hash progress, changed/deleted/unreadable modeling, fixed-buffer hashing, Flow snapshots, composites with duplicate-child protection, SQLite migrations/reload, resume from a completed persisted child snapshot, manifest import/export, CSV reports, streaming comparison, and the task/scan/result Compose workflow.

Reserved rather than faked: native optical discovery, mounting and eject; ISO parsing; NAS/WebDAV/object storage; pause/cancel of an in-flight stream; and fully streaming JSON manifest encoding. See [provider development](docs/PROVIDER_DEVELOPMENT.md).
