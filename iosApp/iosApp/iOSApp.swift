import SwiftUI
import Shared

@main
struct iOSApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate

    var body: some Scene {
        WindowGroup {
            ContentView()
                .ignoresSafeArea(.all)
                .onOpenURL(perform: open)
        }
    }

    /// A picochat:// link, or a document opened with PicoChat.
    private func open(_ url: URL) {
        guard url.isFileURL else { return LaunchBridgeKt.openLaunchLink(link: url.absoluteString) }
        let scoped = url.startAccessingSecurityScopedResource()
        LaunchBridgeKt.openLaunchFile(path: url.path)
        if scoped { url.stopAccessingSecurityScopedResource() }
        // The copy iOS made for the app has been read
        if url.path.contains("/Documents/Inbox/") { try? FileManager.default.removeItem(at: url) }
    }
}

/// Quick actions of the icon (press and hold). Their type, in Info.plist, is a picochat:// link.
final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication, configurationForConnecting connectingSceneSession: UISceneSession,
                     options: UIScene.ConnectionOptions) -> UISceneConfiguration {
        let configuration = UISceneConfiguration(name: nil, sessionRole: connectingSceneSession.role)
        configuration.delegateClass = SceneDelegate.self
        return configuration
    }
}

final class SceneDelegate: NSObject, UIWindowSceneDelegate {
    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options connectionOptions: UIScene.ConnectionOptions) {
        if let item = connectionOptions.shortcutItem { LaunchBridgeKt.openLaunchLink(link: item.type) }
    }

    func windowScene(_ windowScene: UIWindowScene, performActionFor shortcutItem: UIApplicationShortcutItem,
                     completionHandler: @escaping (Bool) -> Void) {
        LaunchBridgeKt.openLaunchLink(link: shortcutItem.type)
        completionHandler(true)
    }
}
