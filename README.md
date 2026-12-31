# Simple GPS Recorder

An Android app that records where you go and saves it as a GPX track. Use the
track to geotag photos, map a trail, or load a run or ride into another app.
It needs Android 12 or later.

- It uses GPS first. When GPS has had no usable fix for 15 seconds or three
  intervals, whichever is longer, it saves the phone's blended position from
  Wi-Fi and cell towers instead. The app and the GPX file mark those points as
  approximate.
- It has no internet permission. Tracks leave the phone only when you share them.
- A fix is saved only if it is accurate to 50 m or better.
- GPS points use the satellites' time. Approximate points use the phone's clock,
  so they are saved only when the phone sets its clock automatically.
- Points are written as they arrive. If Android closes the app, recording
  resumes in a new segment of the same track, or a notification asks you to
  reopen the app when it can't.
- The recording screen reports fix age, satellite status and estimated horizontal
  accuracy. The reported radius is an Android 68% confidence estimate, not
  a guaranteed maximum error. The saved-track quality report summarizes median
  and 95th-percentile radii and shows the worst estimate in each time bin, with
  blanks for bins without an estimate.
- New GPX points preserve the reported radius in meters as
  `recorder:horizontalAccuracyMeters` in the GPX extensions namespace
  `https://github.com/jss367/simple-gps-recorder/gpx/1`. Older tracks have no
  estimate; the app never invents one.
- Height is included only when the phone reports it above sea level, which
  needs Android 14 or later.

To geotag photos in Vireo, open the location review page and choose the GPX
file there. The camera's clock has to be right. Vireo does not place photos
inside the gap between two segments.

## Install

Android can install the app from this repository's
[releases](https://github.com/jss367/simple-gps-recorder/releases). To be
offered updates as well, install
[Obtainium](https://github.com/ImranR98/Obtainium/releases/latest), tap Add App,
and paste `https://github.com/jss367/simple-gps-recorder`.

## Build

Needs JDK 17 and the Android SDK with platform 36. Put the SDK's path in
`local.properties` as `sdk.dir=...`.

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

To publish a release, raise `versionCode` and `versionName` in
`app/build.gradle.kts`, merge that to `main`, and run `scripts/release.sh`. It
needs the signing key in `~/.config/simple-gps-recorder/`. Android refuses an
update signed with a different key, so losing the key means everyone has to
uninstall the app, and lose their tracks, to get the next version.

`RecordingService` records and publishes its status, `TrackLog` holds the file
format and the GPX writer, and `MainScreen` draws the one screen.

## License

[MIT](LICENSE)
