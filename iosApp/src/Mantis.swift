// SPDX-License-Identifier: GPL-3.0-or-later
import KotlinModules
import UIKit
import UserNotifications
import VisionKit

@main
struct Mantis {
    static func main() {
        UIApplicationMain(CommandLine.argc, CommandLine.unsafeArgv, nil, NSStringFromClass(AppDelegate.self))
    }
}

final class AppDelegate: UIResponder, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        MainKt.startServices()
        return true
    }

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        let path = response.notification.request.content.userInfo["route"] as? String
        DispatchQueue.main.async {
            if let path { MainKt.openNotification(path: path) }
            completionHandler()
        }
    }

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter, willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        completionHandler([.banner, .sound, .badge])
    }
}

final class SceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?

    func scene(
        _ scene: UIScene, willConnectTo session: UISceneSession,
        options connectionOptions: UIScene.ConnectionOptions
    ) {
        guard let scene = scene as? UIWindowScene else { return }
        let window = UIWindow(windowScene: scene)
        let scanner = DataScannerViewController.isSupported ? CameraScanner(window: window) : nil
        #if DEBUG && targetEnvironment(simulator)
        let demo = ProcessInfo.processInfo.arguments.contains("-MANTISDemo")
        #else
        let demo = false
        #endif
        window.rootViewController = MainKt.mainViewController(scanner: scanner, demo: demo)
        self.window = window
        window.makeKeyAndVisible()
        if let path = connectionOptions.notificationResponse?.notification.request.content.userInfo["route"] as? String {
            MainKt.openNotification(path: path)
        }
    }
}
