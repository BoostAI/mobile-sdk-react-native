# RNBoostAIExample

Example and test-bench app for `@boostai/mobile-sdk-react-native`. It always uses the library code from
this repository (the parent folder), not the version published on npm, and talks to the demo bot at
`sdk.boost.ai`.

Tabs:
- **BENCH**: buttons for every API call, with a live log of results and events.
- **FULLSCREEN** / **AVATAR**: the embedded chat view and the floating avatar.
- **PARITY**: a scripted 44-step suite with PASS/FAIL per step, used to compare iOS and Android (see
  `docs/TESTING.md` in the repository root).
- **ANDROIDQA**: manual checks for the Android native layer.

## Prerequisites

- Node 22.13+ or 24.3+ (React Native 0.89)
- **iOS:** Xcode 26, CocoaPods (`brew install cocoapods`), an Apple ID added in Xcode (Settings → Accounts)
- **Android:** Android Studio / SDK 37 (platform + build-tools 37.0.0), JDK 17+

## Setup (from a fresh clone)

```sh
# 1. Library: installs its dev tools and builds lib/
npm ci

# 2. Example app: copies the library from the parent folder into node_modules
cd RNBoostAIExample
npm ci

# 3. iOS only
cd ios && pod install && cd ..
```

The app uses React Native 0.89.1 and keeps CocoaPods (the template's Swift Package Manager setup is not
used). `pod install` downloads React Native's prebuilt core and dependencies. If an iOS build fails after
a React Native version change, clear that cache with `npm run ios:clear-prebuild-caches` and run
`pod install` again.

`npm ci` installs exactly what the lockfiles say and leaves them untouched. Use `npm install` only when you
change dependencies.

The example depends on the library as `file:..` with `install-links=true` (see `.npmrc`), so npm copies
the package instead of symlinking it, the way an app would get it from npm. **After changing library code**,
run `npm ci` in `RNBoostAIExample` again (or `../setup-and-tools/install-local-boostai.sh`, below), then
rebuild the app.

## Run on an iPhone

1. Connect the iPhone (or pair it over Wi-Fi in Xcode) and enable Developer Mode on it
   (Settings → Privacy & Security → Developer Mode).
2. Open `ios/RNBoostAIExample.xcworkspace` in Xcode (the **workspace**, not the `.xcodeproj`).
3. Select the `RNBoostAIExample` target → **Signing & Capabilities** → choose your **Team**. If Xcode says
   the bundle identifier is unavailable, change it to something unique, e.g. `no.yourname.RNBoostAIExample`.
4. Pick the iPhone as the run destination.
5. Choose the build type:
   - **Standalone (easiest):** Product → Scheme → Edit Scheme → Run → Build Configuration: **Release**.
     The JavaScript is bundled into the app, so no Metro server is needed.
   - **Development (Debug):** start Metro first with `npm start` in `RNBoostAIExample`. The phone must be on
     the same Wi-Fi network as the Mac.
6. Press **Run** (⌘R). The first launch may ask you to trust the developer certificate on the phone
   (Settings → General → VPN & Device Management).

From the command line instead: `npx react-native run-ios --device "<iPhone name>" --mode Release`.

## Run on the iOS simulator

```sh
npm start            # Metro, in one terminal
npm run ios          # in another
```

Standalone, without Metro: `npx react-native run-ios --simulator "iPhone 17" --mode Release`.

## Run on Android

Enable **USB debugging** on the phone (Settings → System → Developer options) and connect it, or start an
emulator. Check that `adb devices` lists it.

```sh
npm start
npm run android
```

Standalone, without Metro: `npx react-native run-android --mode release` (signed with the debug keystore,
which is fine for testing).

The app needs Kotlin ≥ 2.3.0. React Native 0.89's Kotlin 2.3.21, which `android/build.gradle` uses, meets
that (see "Android requirements" in the library README).

## Library development loop (native tests)

`../setup-and-tools/install-local-boostai.sh [ios|android|both]` copies the **whole** library working tree,
including the native unit tests, regenerates codegen and runs `pod install`. When `ios-tests/` is present,
the Podfile also adds the `boostai-react-native-Unit-Tests` scheme. How to run all test layers is described in
`docs/TESTING.md`.
