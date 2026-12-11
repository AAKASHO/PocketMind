import SwiftUI
import BackgroundTasks
import PocketMindKit

// Thin Swift entry (design §5): everything else is Kotlin in shared-app/iosMain.
class AppDelegate: NSObject, UIApplicationDelegate {
    static let indexingTask = "com.akash.pocketmind.indexing"

    func application(_ application: UIApplication,
                     didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        IosEntryKt.startPocketMind(liveProgress: LiveActivityBridge.shared)
        // Finish document indexing when iOS gives the app background time.
        BGTaskScheduler.shared.register(forTaskWithIdentifier: AppDelegate.indexingTask, using: nil) { task in
            IosEntryKt.resumePendingIndexing()
            task.expirationHandler = { task.setTaskCompleted(success: false) }
            DispatchQueue.main.asyncAfter(deadline: .now() + 25) { task.setTaskCompleted(success: true) }
        }
        return true
    }

    // iOS relaunched the app to hand over a finished background model download.
    func application(_ application: UIApplication,
                     handleEventsForBackgroundURLSession identifier: String,
                     completionHandler: @escaping () -> Void) {
        IosEntryKt.handleBackgroundDownloadEvents(completion: completionHandler)
    }

    func applicationDidEnterBackground(_ application: UIApplication) {
        let request = BGProcessingTaskRequest(identifier: AppDelegate.indexingTask)
        request.requiresExternalPower = false
        request.requiresNetworkConnectivity = false
        try? BGTaskScheduler.shared.submit(request)
    }
}

@main
struct iOSApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) var delegate

    var body: some Scene {
        WindowGroup {
            ContentView().ignoresSafeArea()
        }
    }
}

struct ContentView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        IosEntryKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
