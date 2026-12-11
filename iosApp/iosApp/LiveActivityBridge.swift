import ActivityKit
import Foundation
import PocketMindKit

/// Swift side of the Kotlin `LiveProgress` interface (shared-app tracker -> ActivityKit).
/// Every call is hopped onto the main queue; per-activity work is chained so updates stay in order.
final class LiveActivityBridge: NSObject, LiveProgress {
    static let shared = LiveActivityBridge()

    private var activities: [String: Activity<PocketMindProgressAttributes>] = [:]
    private var chains: [String: Task<Void, Never>] = [:]
    private var touched = Set<String>()

    private override init() {
        super.init()
        // After a relaunch, adopt activities that are still on screen; drop the ones nothing updates.
        for activity in Activity<PocketMindProgressAttributes>.activities {
            activities[activity.attributes.taskId] = activity
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + 5) { [weak self] in
            guard let self else { return }
            for (id, activity) in self.activities where !self.touched.contains(id) {
                self.activities[id] = nil
                Task { await activity.end(nil, dismissalPolicy: .immediate) }
            }
        }
    }

    private static func state(_ task: LiveTask, finished: Bool = false, failed: Bool = false) -> PocketMindProgressAttributes.ContentState {
        .init(detail: task.detail,
              fraction: Double(task.fraction?.floatValue ?? 0),
              indeterminate: task.fraction == nil,
              finished: finished, failed: failed, waiting: task.waiting)
    }

    func start(task: LiveTask) {
        DispatchQueue.main.async { [self] in
            touched.insert(task.id)
            if activities[task.id] != nil { return apply(task) }
            guard ActivityAuthorizationInfo().areActivitiesEnabled else { return }
            let attributes = PocketMindProgressAttributes(
                taskId: task.id,
                kind: task.kind == .modelDownload ? "download" : "import",
                title: task.title)
            let content = ActivityContent(state: Self.state(task), staleDate: nil)
            // Throws if the app is not in the foreground; later updates retry.
            activities[task.id] = try? Activity.request(attributes: attributes, content: content, pushType: nil)
        }
    }

    func update(task: LiveTask) {
        DispatchQueue.main.async { [self] in
            touched.insert(task.id)
            if activities[task.id] == nil { return start(task: task) }
            apply(task)
        }
    }

    private func apply(_ task: LiveTask) {
        guard let activity = activities[task.id] else { return }
        let content = ActivityContent(state: Self.state(task), staleDate: nil)
        chain(task.id) { await activity.update(content) }
    }

    func finish(id: String, outcome: LiveOutcome, message: String) {
        DispatchQueue.main.async { [self] in
            touched.insert(id)
            guard let activity = activities.removeValue(forKey: id) else { return }
            let old = activity.content.state
            let final = PocketMindProgressAttributes.ContentState(
                detail: message,
                fraction: outcome == .done ? 1 : old.fraction,
                indeterminate: false,
                finished: true,
                failed: outcome == .failed,
                waiting: false)
            let policy: ActivityUIDismissalPolicy = .after(Date().addingTimeInterval(outcome == .done ? 8 : 30))
            chain(id) { await activity.end(ActivityContent(state: final, staleDate: nil), dismissalPolicy: policy) }
        }
    }

    private func chain(_ id: String, _ work: @escaping () async -> Void) {
        let previous = chains[id]
        chains[id] = Task {
            await previous?.value
            await work()
        }
    }
}
