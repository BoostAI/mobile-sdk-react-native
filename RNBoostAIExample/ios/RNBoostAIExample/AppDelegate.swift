import UIKit

/// The app uses the UIScene life cycle: apps built with the iOS SDKs after iOS 26 must adopt it or they
/// fail to launch ("UIScene life cycle is required for apps built with this SDK"). The scene is declared
/// in Info.plist (`UIApplicationSceneManifest`); `SceneDelegate` owns the window and React Native.
@main
class AppDelegate: UIResponder, UIApplicationDelegate {
  func application(
    _ application: UIApplication,
    didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
  ) -> Bool {
    true
  }
}
