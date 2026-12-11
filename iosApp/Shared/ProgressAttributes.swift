import ActivityKit
import Foundation

/// Shared by the app (starts/updates the activity) and the widget extension (draws it).
struct PocketMindProgressAttributes: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        /// "Downloading", "Reading page 3 of 12", "Paused", "Ready to chat with" ...
        var detail: String
        /// 0...1. Ignored while `indeterminate`.
        var fraction: Double
        var indeterminate: Bool
        /// The job has ended; `failed` says how.
        var finished: Bool
        var failed: Bool
        /// Held back until Wi-Fi returns ("Wi-Fi only" downloads).
        var waiting: Bool = false
    }

    /// "model:<id>" or "doc:<id>", the same ids the Kotlin tracker uses.
    var taskId: String
    /// "download" or "import"
    var kind: String
    var title: String
}
