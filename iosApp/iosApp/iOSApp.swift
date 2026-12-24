import SwiftUI
import PocketNoteKit

@main
struct PocketNoteApp: App {
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            ComposeView()
                .ignoresSafeArea(.keyboard)
                .ignoresSafeArea(.container, edges: .bottom)
        }
        .onChange(of: phase) { p in
            // Sync nur, solange die App sichtbar ist (wie auf Android)
            MainViewControllerKt.onAppActive(active: p == .active)
        }
    }
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController { MainViewControllerKt.MainViewController() }
    func updateUIViewController(_ vc: UIViewController, context: Context) {}
}
