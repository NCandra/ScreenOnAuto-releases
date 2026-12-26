# MirrorDeck

An Android app that shows the phone screen on the Android Auto display. It is written from
scratch on Google's public Car App Library and is not affiliated with ScreenOnAuto: it contains
none of that app's code, text or artwork, and the `LICENSE.md` one folder up does not cover it.

## What it does (0.1.0)

- Full-screen mirror on the car display, started from the phone or the car
- Tap, scroll, fling and pinch from the car screen, plus Back / Home / Recent apps
- Keep the phone awake, dim it when idle, lock it in landscape
- Start when opened in the car, stop when the car disconnects, open a chosen app at start
- No internet permission; the accessibility service cannot read the screen

Not there yet: split-screen mirror, media controls, night dim, cropping, launch shortcuts,
Shizuku / root features. DRM-protected video shows as black (an Android restriction).

## Status

Unit tests cover the touch mapping, the car templates and the start flow. **It has not run on a
phone, an emulator or a car yet.** Test it parked.

## Getting it into Android Auto

Android Auto only lists apps installed from Google Play. For your own build, either:

- upload it to **your own** Play Console account and install it from an internal testing track, or
- for development, use the [Desktop Head Unit](https://developer.android.com/training/cars/testing/dhu)
  with Android Auto's developer setting **Unknown sources** on.

## Build

Needs JDK 17+ and the Android SDK (platform 36), with `ANDROID_HOME` set.

    ./gradlew testReleaseUnitTest assembleRelease

The APK lands in `app/build/outputs/apk/release/`. Without a signing key it is signed with the
machine's debug key. For a real one, set `MIRRORDECK_KEYSTORE`, `MIRRORDECK_KEYSTORE_PASSWORD`,
`MIRRORDECK_KEY_ALIAS` and `MIRRORDECK_KEY_PASSWORD`. Never commit the key.

## Code map (`app/src/main/java/app/mirrordeck/`)

| File | Role |
|---|---|
| `Mirror` | Joins the screen capture to the car's surface |
| `MirrorService` | Keeps the capture alive; notification; stop on disconnect |
| `MirrorCarAppService` | The car screen: buttons and touch events |
| `TouchService` / `MirrorGeometry` | Replays car gestures on the phone / maps coordinates |
| `PhoneOverlay` | Keep awake, dim, lock rotation |
| `ConsentActivity` / `MainActivity` | Capture dialog / phone settings screen |
