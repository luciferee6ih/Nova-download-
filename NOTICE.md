# NOTICE — Nova and third-party software

**Nova** — Copyright © 2026 Nova contributors.
Licensed under the GNU Affero General Public License v3.0 or later (see [LICENSE](LICENSE)).

"Nova", the Nova logo/icon and the "liquid island" brand identity are the project's trademarks and
are **not** licensed under the AGPL. Forks and redistributed modified builds must use a different
name, icon and application ID (`app.nova.downloader`).

Nova's release APKs bundle or link the following third-party software. Each component keeps its own
license; the full license texts are available at the linked projects and inside the app
(Settings → About → Open-source licenses).

| Component | Used in | License | Project |
|---|---|---|---|
| yt-dlp | foss | Unlicense | https://github.com/yt-dlp/yt-dlp |
| youtubedl-android (library, ffmpeg, common) 0.18.1 | foss | GPL-3.0 | https://github.com/JunkFood02/youtubedl-android |
| FFmpeg 7.1 (built with `--enable-gpl --enable-version3`) | foss | GPL-3.0-or-later | https://ffmpeg.org/legal.html |
| CPython runtime (bundled by youtubedl-android) | foss | PSF-2.0 | https://docs.python.org/3/license.html |
| mutagen, pycryptodomex, certifi, brotli, websockets (yt-dlp deps) | foss | GPL-2.0-or-later / BSD / MPL-2.0 / MIT | https://github.com/yt-dlp/yt-dlp#dependencies |
| QuickJS (yt-dlp JS runtime) | foss | MIT | https://bellard.org/quickjs/ |
| NewPipeExtractor v0.24.8 | foss | GPL-3.0 | https://github.com/TeamNewPipe/NewPipeExtractor |
| Mozilla Rhino (JS engine used by NewPipeExtractor) | foss | MPL-2.0 | https://github.com/mozilla/rhino |
| Jackson databind/annotations | foss | Apache-2.0 | https://github.com/FasterXML/jackson |
| Apache Commons IO / Compress | foss | Apache-2.0 | https://commons.apache.org/ |
| AndroidX (core, activity, lifecycle, fragment, datastore, work, webkit, biometric, profileinstaller, splashscreen) | all | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| Jetpack Compose (ui, foundation, material3, animation, material-icons) | all | Apache-2.0 | https://developer.android.com/jetpack/compose |
| AndroidX Room | all | Apache-2.0 | https://developer.android.com/training/data-storage/room |
| AndroidX Media3 / ExoPlayer | all | Apache-2.0 | https://github.com/androidx/media |
| Kotlin stdlib, kotlinx.coroutines, kotlinx.serialization | all | Apache-2.0 | https://github.com/JetBrains/kotlin |
| OkHttp + Okio (incl. okhttp-dnsoverhttps) | all | Apache-2.0 | https://square.github.io/okhttp/ |
| Coil (compose, video) | all | Apache-2.0 | https://coil-kt.github.io/coil/ |
| Estedad font | all | SIL OFL 1.1 | https://github.com/aminabedi68/Estedad |
| Space Grotesk font | all | SIL OFL 1.1 | https://github.com/floriankarsten/space-grotesk |
| Roborazzi, Robolectric, JUnit, MockWebServer | tests only | Apache-2.0 / EPL-1.0 | https://github.com/takahirom/roborazzi |

Compatibility: Apache-2.0, MIT, BSD, MPL-2.0 and OFL are compatible with (A)GPL-3.0, and GPL-3.0
code may be combined with AGPL-3.0 work (GPLv3 §13 / AGPLv3 §13).

**Corresponding source** for every published binary is the tagged commit of this repository
(GitHub's "Source code" archive on each release) together with the upstream sources above.
