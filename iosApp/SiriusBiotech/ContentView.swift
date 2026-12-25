import SwiftUI
import UIKit
import ComposeApp

private final class StatusBarContainerViewController: UIViewController {
    private let contentController: UIViewController
    private var statusBarObserver: NSObjectProtocol?
    private var useLightIcons: Bool = IosSystemBarStyle.shared.useLightIcons

    init(contentController: UIViewController) {
        self.contentController = contentController
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    override var preferredStatusBarStyle: UIStatusBarStyle {
        useLightIcons ? .lightContent : .darkContent
    }

    override var childForStatusBarStyle: UIViewController? {
        nil
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        addChild(contentController)
        contentController.view.frame = view.bounds
        contentController.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(contentController.view)
        contentController.didMove(toParent: self)

        statusBarObserver = NotificationCenter.default.addObserver(
            forName: Notification.Name(IosSystemBarStyle.shared.NOTIFICATION_NAME),
            object: nil,
            queue: .main
        ) { [weak self] _ in
            self?.syncStatusBarStyle(IosSystemBarStyle.shared.useLightIcons)
        }
        syncStatusBarStyle(IosSystemBarStyle.shared.useLightIcons)
    }

    deinit {
        if let observer = statusBarObserver {
            NotificationCenter.default.removeObserver(observer)
        }
    }

    func syncStatusBarStyle(_ lightIcons: Bool) {
        useLightIcons = lightIcons
        overrideUserInterfaceStyle = lightIcons ? .dark : .light
        setNeedsStatusBarAppearanceUpdate()
        parent?.setNeedsStatusBarAppearanceUpdate()
    }
}

struct ComposeView: UIViewControllerRepresentable {
    let useLightIcons: Bool

    func makeUIViewController(context: Context) -> UIViewController {
        StatusBarContainerViewController(
            contentController: MainViewControllerKt.MainViewController()
        )
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {
        if let container = uiViewController as? StatusBarContainerViewController {
            container.syncStatusBarStyle(useLightIcons)
        }
    }
}

struct ContentView: View {
    @State private var useLightIcons: Bool = IosSystemBarStyle.shared.useLightIcons

    private let statusBarStyleChanged = NotificationCenter.default.publisher(
        for: Notification.Name(IosSystemBarStyle.shared.NOTIFICATION_NAME)
    )

    var body: some View {
        ZStack {
            Color(red: 242.0 / 255.0, green: 243.0 / 255.0, blue: 247.0 / 255.0)
                .ignoresSafeArea(.all)
            ComposeView(useLightIcons: useLightIcons)
                .ignoresSafeArea(.all)
        }
        .preferredColorScheme(useLightIcons ? .dark : .light)
        .onReceive(statusBarStyleChanged) { _ in
            let latest = IosSystemBarStyle.shared.useLightIcons
            if useLightIcons != latest {
                useLightIcons = latest
            }
        }
        .onAppear {
            let latest = IosSystemBarStyle.shared.useLightIcons
            if useLightIcons != latest {
                useLightIcons = latest
            }
        }
    }
}
