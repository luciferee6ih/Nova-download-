<div align="center">

# nova.

**دانلود منیجر سریع اندروید با مرورگر داخلی، yt-dlp و پشتیبانی HLS/DASH**
**Fast Android download manager with a built-in browser, yt-dlp and HLS/DASH support**

[![License: AGPL-3.0](https://img.shields.io/badge/license-AGPL--3.0-D7FF3A?labelColor=0C0C0D)](LICENSE)
[![Release](https://img.shields.io/github/v/release/luciferee6ih/Nova-download-?include_prereleases&color=D7FF3A&labelColor=0C0C0D)](https://github.com/luciferee6ih/Nova-download-/releases)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-D7FF3A?labelColor=0C0C0D)

[فارسی](#فارسی) · [English](#english)

</div>

<p align="center">
  <img src="docs/screenshots/01-home.png" width="200">
  <img src="docs/screenshots/02-browser-media-detected.png" width="200">
  <img src="docs/screenshots/42-format-picker-ytdlp.png" width="200">
  <img src="docs/screenshots/05-downloads-active.png" width="200">
</p>
<p align="center">
  <img src="docs/screenshots/31-island-downloading.png" width="200">
  <img src="docs/screenshots/44-spotify-track-sheet.png" width="200">
  <img src="docs/screenshots/14-home-light.png" width="200">
  <img src="docs/screenshots/37-settings-personalization.png" width="200">
</p>
<p align="center">
  <img src="docs/screenshots/38-privacy-routing.png" width="200">
  <img src="docs/screenshots/36-onboarding-0-language.png" width="200">
  <img src="docs/screenshots/47-settings-about.png" width="200">
  <img src="docs/screenshots/48-onboarding-last-community.png" width="200">
</p>

---

<div dir="rtl">

## فارسی

**نوا** یک دانلود منیجر سبک و سریع برای اندروید است: مرورگر داخلی که ویدیو، صدا و عکس‌های صفحه را خودش پیدا می‌کند، دانلود چندبخشی با قابلیت توقف و ادامه، تبدیل HLS/DASH به یک فایل MP4 قابل‌پخش، و در نسخه‌ی کامل، yt-dlp و FFmpeg داخلی. رابط کاملاً فارسی و راست‌به‌چپ است (انگلیسی هم دارد).

### امکانات
- **مرورگر داخلی:** زبانه‌ها و حالت ناشناس، مسدودکننده‌ی تبلیغ و پاپ‌آپ، حالت دسکتاپ، جستجو در صفحه، پخش تمام‌صفحه، و تشخیص خودکار رسانه‌های صفحه (با انتخاب دسته‌ای عکس‌ها).
- **موتور دانلود:** چند اتصال هم‌زمان با تقسیم پویای بخش‌ها، توقف/ادامه حتی بعد از قطع شبکه یا بستن برنامه، ادامه‌ی دانلود در پس‌زمینه (صفحه‌ی خاموش، خروج از برنامه یا بستن از فهرست اخیر)، تلاش دوباره خودکار، صف، زمان‌بندی، فقط Wi‑Fi و محدودیت سرعت.
- **HLS و DASH:** همه‌ی تکه‌ها دانلود و در یک فایل MP4 ترکیب می‌شوند؛ پشتیبانی از AES-128 و انتخاب کیفیت.
- **yt-dlp + FFmpeg (نسخه‌ی full/foss):** انتخاب فرمت و کیفیت، به‌روزرسانی هفتگی خودکار yt-dlp، و تطبیق لینک‌های Spotify با صدای YouTube Music.
- **لینک شبکه‌های اجتماعی:** Instagram، X/Twitter، TikTok، Reddit، Pinterest، Facebook، Vimeo، SoundCloud و صفحه‌های Open Graph.
- **«جزیره‌ی مایع»:** نوار وضعیت زنده‌ی دانلود که از بریدگی دوربین بیرون می‌آید.
- **حریم خصوصی:** پراکسی SOCKS5/HTTP، DNS-over-HTTPS، و گاوصندوق خصوصی با اثر انگشت/پین.
- **شخصی‌سازی:** ۶ پالت رنگ، تم تاریک/روشن/AMOLED، رنگ پویا، اندازه‌ی متن، ارقام فارسی/لاتین، جستجو در تنظیمات.
- **پشتیبان‌گیری:** خروجی/ورودی JSON از تنظیمات، نشانک‌ها و تاریخچه.

### دانلود
آخرین نسخه را از [**Releases**](https://github.com/luciferee6ih/Nova-download-/releases) بگیرید. کدام فایل؟

| فایل | برای چه کسی |
|---|---|
| `Nova-Beta1-arm64-v8a.apk` | **پیشنهادی** برای بیشتر گوشی‌های امروزی (۶۴ بیتی). |
| `Nova-Beta1-armeabi-v7a.apk` | گوشی‌های قدیمی ۳۲ بیتی. |
| `Nova-Beta1-universal.apk` | اگر مطمئن نیستید؛ روی همه‌ی گوشی‌های ARM نصب می‌شود (حجم بیشتر). |

هر سه، نسخه‌ی کامل (yt-dlp + FFmpeg + YouTube) هستند. نیاز به اندروید ۸ به بالا.

### ساخت از سورس
پایین‌تر در بخش [Build](#build-from-source) آمده است. برای نسخه‌ی release باید **کلیداستور خودتان** را بسازید.

### ارتباط
- کانال تلگرام: [t.me/theacproject](https://t.me/theacproject)
- گروه تلگرام: [t.me/theacprojectgp](https://t.me/theacprojectgp)

### استفاده‌ی مسئولانه
نوا فقط ابزار است. فقط محتوایی را دانلود کنید که مالکش هستید یا اجازه‌ی ذخیره‌اش را دارید، و قوانین و شرایط استفاده‌ی هر سایت را رعایت کنید. مسئولیت استفاده با کاربر است.

### نام و آیکون
نام «Nova»، آیکون و هویت بصری آن نشان تجاری پروژه است و جزو مجوز AGPL نیست. اگر فورک می‌کنید و نسخه‌ی تغییریافته منتشر می‌کنید، نام، آیکون و شناسه‌ی برنامه را عوض کنید.

</div>

---

## English

**Nova** is a fast, lightweight Android download manager: a built-in browser that finds the video, audio and images on a page, multi-connection downloads with pause/resume, HLS/DASH streams merged into one playable MP4, and — in the full build — bundled yt-dlp and FFmpeg. The UI is Persian (RTL) and English.

### Features
- **Built-in browser:** tabs and incognito, ad & pop-up blocker, desktop mode, find-in-page, fullscreen video, automatic media detection (with batch image picking).
- **Download engine:** multiple connections with dynamic segment splitting, pause/resume that survives network changes and app kills, keeps downloading in the background (screen off, app closed or swiped away), auto-retry with backoff, queue, scheduling, Wi‑Fi only, speed limit.
- **HLS & DASH:** every segment is fetched and muxed into a single MP4; AES-128 keys and quality selection.
- **yt-dlp + FFmpeg (full/foss build):** format & quality picker, weekly yt-dlp self-update, Spotify links matched to YouTube Music audio.
- **Social links:** Instagram, X/Twitter, TikTok, Reddit, Pinterest, Facebook, Vimeo, SoundCloud and Open Graph pages.
- **Liquid island:** a live download indicator that grows out of the camera cutout.
- **Privacy:** SOCKS5/HTTP proxy, DNS-over-HTTPS, and a private Vault behind biometrics/PIN.
- **Personalization:** 6 palettes, dark/light/AMOLED, dynamic color, text size, Persian/Latin digits, searchable settings.
- **Backup:** JSON export/import of settings, bookmarks and history.

### Download
Get the latest build from [**Releases**](https://github.com/luciferee6ih/Nova-download-/releases). Which file?

| File | Pick it if |
|---|---|
| `Nova-Beta1-arm64-v8a.apk` | **Recommended** for most modern (64-bit) phones. |
| `Nova-Beta1-armeabi-v7a.apk` | Older 32-bit phones. |
| `Nova-Beta1-universal.apk` | Not sure? Installs on every ARM phone (bigger download). |

All three are the full build (yt-dlp + FFmpeg + YouTube). Requires Android 8.0+.

Release APKs are signed with the official key (certificate `CN=Nova`) and obfuscated with R8; the readable source of every release is the tagged commit here.

### Build from source
Requirements: JDK 17, Android SDK (compileSdk 36), Gradle wrapper included.

```bash
git clone https://github.com/luciferee6ih/Nova-download-.git
cd Nova-download-/android
./gradlew :app:testPlayDebugUnitTest :app:testFossDebugUnitTest   # unit + screenshot tests
./gradlew :app:assembleFossDebug     # full build (yt-dlp, FFmpeg, YouTube)
./gradlew :app:assemblePlayDebug     # Play-policy build
```

**Release builds need your own signing key** — the official keystore is not part of this repo:

```bash
cd android
mkdir -p keystore
keytool -genkeypair -v -keystore keystore/your-release.jks -alias yourkey \
  -keyalg RSA -keysize 4096 -validity 10000
cp ../signing.properties.example signing.properties   # then fill in your values
./gradlew :app:assembleFossRelease :app:assemblePlayRelease
```

`signing.properties`, keystores, `local.properties`, R8 `mapping.txt` and build outputs are git-ignored — never commit them.
Note: release builds include an anti-tamper check that compares the signing certificate with the official one
(`security/Integrity.kt`). A build signed with your own key still runs, but disables the third-party extraction
endpoints; replace `RELEASE_SHA256` with your certificate's SHA-256 for a fully working self-signed build.
See [docs/HARDENING.md](docs/HARDENING.md) and [docs/EXTRACTORS.md](docs/EXTRACTORS.md).

### Credits
Nova stands on great open-source work — thank you:
[yt-dlp](https://github.com/yt-dlp/yt-dlp) ·
[youtubedl-android](https://github.com/JunkFood02/youtubedl-android) ·
[NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) ·
[FFmpeg](https://ffmpeg.org) ·
[Mozilla Rhino](https://github.com/mozilla/rhino) ·
[QuickJS](https://bellard.org/quickjs/) ·
[OkHttp](https://square.github.io/okhttp/) ·
[AndroidX Media3 / ExoPlayer](https://github.com/androidx/media) ·
[Jetpack Compose](https://developer.android.com/jetpack/compose) ·
[Coil](https://coil-kt.github.io/coil/) ·
[Estedad](https://github.com/aminabedi68/Estedad) & [Space Grotesk](https://github.com/floriankarsten/space-grotesk) fonts ·
[Roborazzi](https://github.com/takahirom/roborazzi).
Full list with licenses: [NOTICE.md](NOTICE.md).

### Community
- Telegram channel: [t.me/theacproject](https://t.me/theacproject)
- Telegram group: [t.me/theacprojectgp](https://t.me/theacprojectgp)

### Responsible use
Nova is a tool. Download only content you own or have the right to save, and respect each website's Terms of Service. You are responsible for how you use it.

### Name & icon
"Nova", its icon and visual identity are the project's trademarks and are not covered by the AGPL. Forks that distribute modified builds must use a different name, icon and application ID.

### License
Nova is free software under the [GNU Affero General Public License v3.0 or later](LICENSE). Third-party components keep their own licenses — see [NOTICE.md](NOTICE.md).
