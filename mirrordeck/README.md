# MirrorDeck

An Android app that shows the phone screen on the Android Auto display. It is written from
scratch on Google's public Car App Library and is not affiliated with ScreenOnAuto: it contains
none of that app's code, text or artwork, and the `LICENSE.md` one folder up does not cover it.

## What it does (0.3.0)

- **MirrorDeck:** full-screen mirror on the car display, started from the phone or the car
- **MirrorDeck Split:** mirror beside a panel of app shortcuts and media buttons (needs a recent
  Android Auto, Car API 7)
- **MirrorDeck Media:** whatever plays on the phone, in Android Auto's own media screen
- Tap, scroll, fling and pinch from the car, plus Back / Home / Recent apps
- Car picture: darken at night or always, crop each edge, stretch to fill
- Up to four app shortcuts on the car screen
- Keep the phone awake, dim it when idle, lock it in landscape
- Start when opened in the car, stop when the car disconnects, open a chosen app at start
- With [Shizuku](https://shizuku.rikka.app/) or root: skip the capture dialog, turn the phone's
  panel off, touch without the accessibility service, and while mirroring match the car's screen
  shape, day / night mode, font size, navigation mode and home app (put back afterwards)
- **Test mode:** a floating preview on the phone stands in for the car, picture and taps included
- **Share report:** shows a text report (phone, settings, recent events and errors), then lets you share it
- No sign-in, no ads, no internet permission; the accessibility service cannot read the screen

Limits: DRM-protected video shows as black (an Android restriction). Android Auto only passes on
taps, scrolls and pinches, so long-press and drag are not possible from the car. No instrument
cluster mirror or single-app mirror.

## Status

`src/test` covers the touch mapping, the car templates and the settings logic. `src/androidTest`
runs whole mirrors on Android with an image buffer in place of the car screen: picture, crop, dim,
split, touch, Test mode, and the privileged features as the shell user. Both pass (Android 14 emulator).
**Not tested yet: a real phone, a real car or Android Auto itself, the Shizuku app, and su.** Test it parked.

## Getting it into Android Auto

Android Auto only lists apps installed from Google Play. For your own build, either:

- upload it to **your own** Play Console account and install it from an internal testing track, or
- for development, use the [Desktop Head Unit](https://developer.android.com/training/cars/testing/dhu)
  with Android Auto's developer setting **Unknown sources** on.

## Build

Needs JDK 17+ and the Android SDK (platform 36), with `ANDROID_HOME` set.

    ./gradlew testReleaseUnitTest assembleRelease
    ./gradlew connectedDebugAndroidTest   # needs a device or emulator, Android 12+

The APK lands in `app/build/outputs/apk/release/`. Without a signing key it is signed with the
machine's debug key. Published builds use a private key that only the owner has: set `MIRRORDECK_KEYSTORE`, `MIRRORDECK_KEYSTORE_PASSWORD`,
`MIRRORDECK_KEY_ALIAS` and `MIRRORDECK_KEY_PASSWORD`. Never commit the key.

## Code map (`app/src/main/java/app/mirrordeck/`)

| File | Role |
|---|---|
| `Mirror` / `Renderer` | Joins the screen capture to the car's surface / draws it with OpenGL |
| `MirrorService` | Keeps the capture alive; notification; stop on disconnect |
| `MirrorCarAppService` | The car screens (full and split): buttons and touch events |
| `CarTouch` / `TouchService` / `MirrorGeometry` | Routes car gestures / replays them on the phone / maps coordinates |
| `MediaControl` / `MediaProxyService` | Follows the playing app / shows it in Android Auto's media screen |
| `Privileged` / `PrivilegedOps` / `PhoneTweaks` | Shizuku or root connection / what runs there / settings changed while mirroring |
| `PhoneOverlay` | Keep awake, dim, lock rotation |
| `ConsentActivity` / `MainActivity` / `SubPages` | Capture dialog / main screen / its settings pages, built from `SettingsPage` |
| `TestPreview` / `Diary` | Test mode window / event log behind Share report |
