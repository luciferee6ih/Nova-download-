# Contributing to Nova

Thanks for helping! A few ground rules keep Nova predictable.

## Ground rules
- Keep the Volt identity stable: graphite `#0C0C0D`, lime `#D7FF3A`, paper `#F1EFE9`. New looks go behind the palette or an opt-in setting.
- Animations are springs only; respect "reduced motion" (`NovaMotion`).
- Colors come from `Nova.colors` / `Nova.type`, never raw hex in screens.
- Do not add site-specific extraction for YouTube or other services in the `play` flavor. YouTube lives behind the `foss` flavor only (NewPipeExtractor).
- Never commit `signing.properties`, keystores, `local.properties` or secrets.

## Before opening a PR
From the repository root:
```bash
cd android
./gradlew :app:testPlayDebugUnitTest :app:testFossDebugUnitTest
./gradlew :app:assemblePlayDebug :app:assembleFossDebug
```
- Describe the change and the screens affected.
- Include a screenshot/recording for visible changes (Roborazzi can be refreshed with `./gradlew :app:recordRoborazziPlayDebug`).

## Reporting bugs
Include device + Android version, app version (`1.2.0`), steps, and the link type involved (browser page, direct file, social post). Don't paste private links or files.

## License
By contributing you agree your work is licensed under GPL-3.0.
