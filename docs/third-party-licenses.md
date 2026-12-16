# Third-party licenses — AEmulator-PlusMarket

This file lists the licences that apply to this application: the licence of the
application itself, the licences of the projects it is derived from, and the
licences of every library that is compiled into the APK or shipped inside it.

It is an inventory of what the build links and ships. It is not a legal
compliance certification; see [license-audit.md](license-audit.md) for the
known gaps in the bundled prebuilt engine binaries.

## 1. This application

| Item | Licence |
| --- | --- |
| AEmulator-PlusMarket (this fork) | GNU General Public License v3.0 — see [LICENSE](../LICENSE) |
| Modification and attribution notices | [NOTICE.md](../NOTICE.md) |

The application code, including the ROM market, the in-app browser page and the
downloader, is released under GPL-3.0.

## 2. Projects this application is derived from

These are not libraries: their code is part of this application's source tree,
and their licences apply to that code.

| Project | Role | Licence |
| --- | --- | --- |
| [uxazu/AEmulator](https://github.com/uxazu/AEmulator) | Upstream emulator this fork descends from | GPL-3.0 |
| [drel4/AEmulator-Sunset](https://github.com/drel4/AEmulator-Sunset) | Fork of the above that this fork descends from | GPL-3.0 |
| [somerandomusernam2/AEmulator-Plus](https://github.com/somerandomusernam2/AEmulator-Plus) | Fork of the above that this fork descends from | GPL-3.0 |
| HTC Desire HD / One M7 emulators by [the original engine author](https://t.me/istratiit_ech) | The engine the whole project grew from | As published by the author |
| [QEMU](https://www.qemu.org/) 8.2.4 | The ARM/x86 translator (`libqemu_aemuplus_arm.so`, `libqemu_aemuplus_x86.so`), patched by this project | GPL-2.0-or-later |
| Android Open Source Project | Guest-side components, `libc`, `libandroidx.graphics.path.so` and other system-derived code | Apache-2.0 |

## 3. Gradle dependencies compiled into the APK

| Library | Version | Licence |
| --- | --- | --- |
| `androidx.core:core-ktx` | 1.17.0 | Apache-2.0 |
| `androidx.activity:activity-compose` | 1.11.0 | Apache-2.0 |
| `androidx.lifecycle:lifecycle-runtime-compose` | 2.9.4 | Apache-2.0 |
| `androidx.lifecycle:lifecycle-viewmodel-compose` | 2.9.4 | Apache-2.0 |
| `androidx.compose:compose-bom` | 2025.11.00 | Apache-2.0 |
| `androidx.compose.ui:ui` | (from the BOM) | Apache-2.0 |
| `androidx.compose.ui:ui-tooling-preview` | (from the BOM) | Apache-2.0 |
| `androidx.compose.material3:material3` | 1.5.0-alpha16 | Apache-2.0 |
| `androidx.compose.material:material-icons-extended` | (from the BOM) | Apache-2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | 1.10.2 | Apache-2.0 |
| `org.jetbrains.kotlin:kotlin-stdlib` | 2.2.21 | Apache-2.0 |
| `org.tukaani:xz` | 1.10 | 0BSD (BSD Zero Clause) |
| `org.apache.commons:commons-compress` | 1.28.0 | Apache-2.0 |
| `com.github.junrar:junrar` | 8.1.1 | UnRAR licence — free to use and distribute unmodified; the RAR compression algorithm may not be reimplemented from it |
| `org.brotli:dec` | 0.1.2 | MIT |
| `net.lingala.zip4j:zip4j` | 2.11.6 | Apache-2.0 |
| `com.github.luben:zstd-jni` | 1.5.7-4 | BSD-2-Clause (the bundled Zstandard library is BSD-3-Clause / GPL-2.0 dual-licensed) |
| `org.anarres.lzo:lzo-commons` | 1.0.6 | GPL-3.0 |

## 4. Test-only dependencies (not shipped in the APK)

| Library | Version | Licence |
| --- | --- | --- |
| `junit:junit` | 4.13.2 | Eclipse Public License 1.0 |
| `org.jetbrains.kotlin:kotlin-test` | 2.2.21 | Apache-2.0 |
| `org.json:json` | 20240303 | Public domain |

## 5. Build tooling (not shipped in the APK)

| Tool | Version | Licence |
| --- | --- | --- |
| Android Gradle Plugin | 8.13.2 | Apache-2.0 |
| Kotlin Gradle Plugin | 2.2.21 | Apache-2.0 |
| Gradle | 8.14.2 | Apache-2.0 |
| Android SDK build-tools and platform | 36 | Android SDK licence |
| Android NDK | (per `docs/build-source.md`) | Apache-2.0 / LLVM licence |

## 6. What this application does not bundle

- **Gopeed.** The downloader in this application is the project's own
  (`app/src/main/java/app/aemu/catalog/RomDownloader.kt`, 32 parallel ranged
  connections). No Gopeed code, binary or library is linked or shipped, so the
  Gopeed GPL-3.0 licence does not apply to this APK.
- **Firmware images and vendor ROMs.** ROM packages are downloaded by the user
  at run time and belong to their respective owners.
- **Market sources.** The ROM market reads public web pages (LineageOS mirrors,
  SourceForge, customrombay.org, blissroms.org). It ships none of their content.

## 7. Where the full licence texts are

- GPL-3.0 (this application and its forks): [LICENSE](../LICENSE)
- Apache-2.0, MIT, BSD, 0BSD, EPL: the licence texts ship inside the respective
  JAR/AAR files in the Gradle cache and in the APK's `META-INF/` entries; the
  canonical texts are at <https://opensource.org/licenses>.
- UnRAR licence (junrar): <https://github.com/junrar/junrar/blob/master/LICENSE>
