# CarLink UI screenshots

Every CarLink screen state can be rendered by
`app/src/test/java/com/carlink/app/gallery/ScreenshotGallery.kt` (Robolectric, native graphics)
from each screen's stateless content (`HomeContent`, `SettingsContent`, `DiagnosticsContent`,
`AboutContent`, `SetupContent`) with fake state. Nothing here comes from a real phone or head unit. Files are named
`<area>/<area>_<state>_<config>_<theme>.webp`, about 1,300 in all.

Only the images the README shows are committed; git ignores the rest. To commit another one, use `git add -f`.

## Regenerate

```sh
echo "sdk.dir=$HOME/android-sdk" > local.properties   # once, if not already there
./gradlew --no-daemon :app:recordScreenshots
```

This runs only the gallery test (about 15 minutes), deletes the old images of every registered area
and writes new ones (half-size WebP). `-Pcarlink.only=<regex>` renders only the images whose file name matches
(for example `-Pcarlink.only='^home_.*_tablet_'`) and deletes nothing; `-Pcarlink.gallery.areas=home`
re-records whole areas. Ordinary `testDebugUnitTest` runs skip the gallery (it needs
`-Dcarlink.screenshots=true`, which the task sets; `-Pcarlink.screenshots=true` works too). No
device or emulator is involved. The gallery renders with system animations off, so CarLink's
"reduce motion" path is active: Home's link dial is drawn at rest (the step in progress shows
half charged; nothing animates).

## Configs

| Config | Profile | Panel | CarLink canvas | Themes |
|---|---|---|---|---|
| `tablet` | Phone/tablet | The user's Redmi Pad Pro: 2560×1600px at 280dpi (1463×914dp) | ≈1108×692dp (large-handheld scale 1.32×) | dark, light |
| `car-landscape` | Car | 2160×1215px (1440×810dp at 240dpi) | 1440×810dp | dark, light |
| `car-1080p` | Car | 1920×1080px reporting 240dpi | 1440×810dp | dark |
| `car-split-third` | Car | 640×1080px window on a 1920×1080px panel (BYD ⅓ split) | 480×810dp | dark |
| `phone-portrait` | Phone/tablet | 400×860dp at 420dpi | 400×860dp | dark, light |
| `phone-landscape` | Phone/tablet | 860×400dp at 420dpi | 860×400dp | dark |
| `tablet-portrait` | Phone/tablet | 800×1280dp at 240dpi | ≈690×1103dp (scale 1.16×) | dark |
| `tablet-landscape` | Phone/tablet | 1458×911dp at 240dpi; opt-in (switcher entries only) | ≈1104×690dp | dark, light |
| `headunit-1024x600` | Car | A cheap head unit: 1024×600px at 160dpi; low-end states only | ≈1382×810dp | dark |
| `headunit-1024x600-lite` | Car, lite rendering | The same, with lite rendering ([LOW_END_PERFORMANCE.md](../LOW_END_PERFORMANCE.md)) | ≈1382×810dp | dark, light |

Each image shows the first screenful only; content below the fold of a scrolling screen is not
captured. Sheets and dialogs (`sheet-*`) are not rendered in `car-split-third` (see Caveats).

## Add a screen or state

Append `GalleryEntry(area, name) { YourScreenContent(fakeState, ...) }` to
`app/src/test/java/com/carlink/app/gallery/GalleryEntries.kt`, using the same stateless
composable and fakes as the screen's `@Preview`s (Home's fakes live in `HomeFakes.kt`). Do not
wrap it in `CarLinkTheme`; the harness does that per config. Set `opensWindow = true` for states
that show a dialog or bottom sheet. Then regenerate.

## Caveats

- Robolectric always sizes the activity window to the panel, so `car-split-third` is emulated:
  the harness narrows `Configuration` and the layout to 640px and crops. Dialogs and bottom
  sheets are separate full-panel windows and cannot be placed in that strip, so entries with
  `opensWindow = true` are skipped there.
- Robolectric runs on SDK 35: its SDK 36+ sandbox does not start on the current JDK.
- Fonts are Robolectric's Roboto; a real head unit's system font may differ slightly.
- Times in the Diagnostics log and timers come from the test clock, not real sessions.
