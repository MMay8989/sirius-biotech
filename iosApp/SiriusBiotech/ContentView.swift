import SwiftUI
import UIKit
import ComposeApp

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

struct ContentView: View {
    var body: some View {
        ZStack {
            Color(red: 242.0 / 255.0, green: 243.0 / 255.0, blue: 247.0 / 255.0)
                .ignoresSafeArea(.all)
            ComposeView()
                .ignoresSafeArea(.all)
        }
    }
}
