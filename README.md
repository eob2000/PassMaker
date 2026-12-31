# PassMaker

A small Android app for making wallet passes: loyalty cards, tickets, boarding passes, coupons and more. It writes
standard `.pkpass` files and hands them to [Tutu](https://tutu.is), or to any wallet that takes unsigned passes.

<img src="docs/screenshots.png" alt="The pass list, the editor and the Fields tab" width="720">

## Features

- Nine templates, including a blank one
- Every field, colour and image, with a live preview you can tap to edit
- Colours picked from your logo, and logo clean-up: remove the background, recolour, round the corners
- QR, Aztec, PDF417 and Code 128, typed in or copied from the camera or a screenshot
- Import a `.pkpass` to change it, and duplicate your own passes
- Export several passes at once as a `.pkpasses` file, and import one

No internet permission, no ads, no analytics. See [Privacy](#privacy).

## Install

Download the APK from the [Releases page](https://github.com/eob2000/PassMaker/releases) and open it on a phone running
Android 9 or later. Android may ask you to allow installs from your browser or file manager.

## Good to know

- **Passes are unsigned.** Only an issuer with an Apple certificate can sign one, so Apple Wallet rejects these.
- **Importing a signed pass removes its signature**, after a warning. The issuer's live updates stop, and only one language
  is kept. Anything else the editor doesn't show, such as locations, is kept.
- **Tutu replaces a pass** that has the same style, serial number and organisation, so sending an edited pass again
  updates it. A duplicate gets a new serial number.
- **A `.pkpasses` file is a zip of passes**, handy for moving passes to another copy of PassMaker. Press and hold a pass, or
  tap the checklist, to choose which to export. One file can hold 200 passes, the same as Tutu's reader. Apple's limit is
  10, so other wallets may refuse a bigger one. Passes that aren't finished can't be exported, and logo changes such as
  rounding become part of the image.
- Grey text in the preview is only an example, and isn't exported.

Only copy cards and tickets that are yours to use. Some codes change over time, so a copy may stop working.

## Privacy

PassMaker has no account, ads, analytics, crash reporting or server. It doesn't request Android's internet permission,
so it can't open a network connection itself.

**What it stores.** Your passes and their images, in the app's private storage, which other apps can't normally read.
They aren't separately encrypted; they rely on your phone's own encryption and screen lock.

**When a pass leaves the app**

- **You send it.** Add to Tutu, Share and Save to file write a `.pkpass` or `.pkpasses` file for the app or place you
  choose. If Tutu isn't installed, Add to Tutu offers the pass to another wallet app. The file isn't encrypted, and what
  happens to it next is up to whoever receives it.
- **You move to a new phone.** Some phones may still copy the app's data when you transfer directly from the old one.

Android's cloud backup is turned off for this app, so your passes aren't included in Google backups. If you lose or reset
your phone they're gone, unless you've saved copies.

The only web link, **View on GitHub** in About, opens in your browser when you tap it.

**What it reads**

- **Camera:** only while the code scanner is open. Frames are processed on the phone, in memory, and never saved.
- **Images and passes:** only the files you pick. Images added to a pass are saved again as PNG, without details such as
  where a photo was taken. A picture you only read a code from isn't kept.

**What's in an exported pass.** What you entered, your images and a random serial number. An imported pass also keeps the
issuer's original identifiers and any details the editor doesn't show, which can be personal. The issuer's update link
and its access token are removed.

**Deleting.** Deleting a pass removes it and its images from the app. A temporary copy made for Tutu or sharing can stay
in the app's cache until a later export or until Android clears it; **Clear cache** in Android's settings removes it
at once. Copies already sent or saved are not affected.

**Permissions**

- `CAMERA`: for the scanner. Optional; you can type a code or read it from an image instead.
- `ACCESS_NETWORK_STATE`: added by a library that CameraX includes, and not used by PassMaker's own code. It lets an app
  see whether the phone is online, not go online.

One indirect case: Google's emoji library may ask the phone's font provider (usually Google Play services) for an
up-to-date emoji font, which that service may download. The request contains none of your pass data.

## Libraries

| Library | Used for | Licence |
|---|---|---|
| [Jetpack Compose and Material 3](https://developer.android.com/compose) | The interface and icons | Apache 2.0 |
| [AndroidX Core, Activity and Lifecycle](https://developer.android.com/jetpack/androidx) | Android basics | Apache 2.0 |
| [CameraX](https://developer.android.com/media/camera/camerax) | The camera scanner | Apache 2.0, part BSD |
| [ZXing](https://github.com/zxing/zxing) | Drawing and reading codes, on the phone | Apache 2.0 |
| [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization) | Reading and writing JSON | Apache 2.0 |

These bring in supporting libraries, such as the Kotlin standard library, coroutines and Guava. There are no advertising,
analytics or Firebase libraries. JUnit is used for tests only and isn't in the app.

Versions are in [`gradle/libs.versions.toml`](gradle/libs.versions.toml). For the full list, run
`./gradlew :app:dependencies --configuration releaseRuntimeClasspath`.

## Build

Needs JDK 21 and Android SDK 36. The app runs on Android 9 and later.

    ./gradlew :app:assembleRelease
    adb install -r app/build/outputs/apk/release/app-release.apk

Without a release key, the build is signed with your local debug key. Android only installs an update signed with the same
key as the installed app, so a build of your own won't install over one from the Releases page, or the other way round.

`./gradlew :app:installDebug` installs a separate app called PassMaker Dev, with DEV on its icon, that sits beside a
release and keeps its own passes.

Run the tests with `./gradlew :app:testDebugUnitTest`.

### Releasing

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`, commit and push.
2. Tag it with the same version and push the tag: `git tag v1.5 && git push origin v1.5`.

GitHub then runs the tests, signs the APK and publishes it on the Releases page. The key is held in the repository secrets
`PASSMAKER_KEYSTORE_BASE64` and `PASSMAKER_KEYSTORE_PASSWORD`, under the alias `passmaker`. To check that signing works
without publishing, run the Release workflow by hand.

## Code

- `pkpass/`: reads and writes passes and barcodes. No Android code.
- `model/`: the editable pass and the templates.
- `data/`: storage, image processing, and sending the file to a wallet.
- `ui/`: the screens.

## Licence

Copyright 2026 eob. Licensed under [Apache 2.0](LICENSE).

The preview, `ui/PassCard.kt`, is modelled on the layout in Tutu's
[passes-android](https://github.com/tutu-wallet/passes-android), which is also Apache 2.0.

PassMaker is not affiliated with Tutu or Apple.
