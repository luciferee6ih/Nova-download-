# Release hardening (v1.3)

The source is public (AGPL-3.0). The hardening below applies only to the shipped APK/AAB, so a copy that
leaks (or is pulled off a device) is expensive to read and awkward to repackage.

## What is applied

| Measure | Where | Effect |
|---|---|---|
| R8 **full mode** | `gradle.properties` (`android.enableR8.fullMode=true`) | Aggressive whole-program optimisation, class merging, inlining, unreachable-code removal |
| Resource shrinking | `isShrinkResources = true` + precise shrinker | Unused drawables/strings/layouts dropped from the binary |
| `-repackageclasses ''` | `proguard-rules.pro` | The whole package tree collapses into one unnamed package |
| `-allowaccessmodification`, `-overloadaggressively` | same | Lets R8 rename harder and reuse one name for many members |
| Obfuscation dictionaries | `app/obfuscation-dictionary.txt` | Classes, packages and members are renamed to `lIl`, `IOl0`… lookalikes |
| `-renamesourcefileattribute SourceFile` | same | Original file names disappear from stack traces |
| Line numbers kept, mapping kept private | same | Crash reports stay decodable **only** with `mapping.txt`, which is never committed or published |
| `Log.v/d/i/w/e` stripped (`-assumenosideeffects`) | same | No developer logging in the release binary |
| String packing (`security/Obf.kt`) | extractor endpoints, API hosts | Those URLs are not greppable in the APK's string pool; decoded lazily at first use |
| Anti-tamper (`security/Integrity.kt`) | runtime | SHA-256 of the signing certificate is compared with the official one; also checks the debuggable flag. A re-signed build degrades (third-party extraction endpoints are not used) instead of crashing |
| No native debug symbols | `ndk { debugSymbolLevel = "none" }` | Nothing extra to read in the bundle |
| Uncompressed, 16 KB-aligned libs | `jniLibs.useLegacyPackaging = false` | Android 15/16 requirement, and keeps the APK layout standard |

`mapping.txt` is produced at `app/build/outputs/mapping/<flavor>Release/mapping.txt`. **Keep it
private and keep a copy per release** — without it a crash report from the field is unreadable; with
it, anyone can de-obfuscate the binary.

## Honest limits

* Obfuscation is **not** encryption. A determined person with jadx/frida recovers the logic; the
  packed strings are decoded in memory at runtime by design.
* The signature check lives in the same binary it protects, so a patient repackager can remove it.
  It stops casual clones, not a motivated attacker.
* Dex/string *encryption* with a native unpacker (the commercial "app shielding" approach) is not
  used: it needs a packer Nova does not ship, often breaks Play's integrity checks, and would make
  crash triage impossible.
* R8 cannot rename anything the framework resolves by name: the `Application`, `Activity`,
  `Service`, `TileService`, `@JavascriptInterface` methods, Room entities and kotlinx-serialization
  serializers keep readable names on purpose — renaming them would break the app.
* Resource *names* are shrunk but not scrambled; AGP has no supported resource-name obfuscation.
* If AGPL-licensed binaries are ever distributed to someone else, that person is entitled to the
  corresponding source under the licence — obfuscating the binary does not change that. Keeping the
  repo private is fine as long as builds are not handed out, or are handed out with a source offer.
