import AppIntents
import Shared

// Siri, the Shortcuts app, Spotlight and the Action button.

struct NewChatIntent: AppIntent {
    static var title: LocalizedStringResource = "New chat"
    static var openAppWhenRun = true

    @MainActor func perform() async throws -> some IntentResult {
        LaunchBridgeKt.openLaunchLink(link: "picochat://new")
        return .result()
    }
}

struct DictateIntent: AppIntent {
    static var title: LocalizedStringResource = "Voice dictation"
    static var openAppWhenRun = true

    @MainActor func perform() async throws -> some IntentResult {
        LaunchBridgeKt.openLaunchLink(link: "picochat://voice")
        return .result()
    }
}

struct AskIntent: AppIntent {
    static var title: LocalizedStringResource = "Ask PicoChat"
    static var description = IntentDescription("Writes your question in a new chat. You send it yourself.")
    static var openAppWhenRun = true

    @Parameter(title: "Question")
    var question: String

    @MainActor func perform() async throws -> some IntentResult {
        var allowed = CharacterSet.alphanumerics
        allowed.insert(charactersIn: "-._~")
        let encoded = question.addingPercentEncoding(withAllowedCharacters: allowed) ?? ""
        LaunchBridgeKt.openLaunchLink(link: "picochat://ask?q=\(encoded)")
        return .result()
    }
}

struct PicoShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: NewChatIntent(), phrases: ["New chat in \(.applicationName)"],
                    shortTitle: "New chat", systemImageName: "square.and.pencil")
        AppShortcut(intent: DictateIntent(), phrases: ["Dictate to \(.applicationName)"],
                    shortTitle: "Voice dictation", systemImageName: "mic")
        AppShortcut(intent: AskIntent(), phrases: ["Ask \(.applicationName)"],
                    shortTitle: "Ask PicoChat", systemImageName: "bubble.left.and.text.bubble.right")
    }
}
