import UIKit

// The file a document picker of the system gives, or nil if it was closed without one.
final class PickedFile: NSObject, UIDocumentPickerDelegate {
    private let finish: (URL?) -> Void
    init(_ finish: @escaping (URL?) -> Void) { self.finish = finish }
    func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) { finish(nil) }
    func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) { finish(urls.first) }
}

extension UIDocumentPickerViewController {
    // A process of the system draws the picker and goes on sending to it while it loads. A message
    // that comes as the picker is let go aborts the app: one closed early outlives its sheet.
    func outliveItsSheet() {
        Task { @MainActor in
            try? await Task.sleep(for:.seconds(30))
            withExtendedLifetime(self) {}
        }
    }
}

// Shows a picker over the screen as the system does it, with its own buttons and no sheet of ours.
@MainActor
enum FilePicker {
    // Held until the picker tells it is closed, or the next one comes.
    private static var shown: (picker: UIDocumentPickerViewController, file: PickedFile)?

    // finish: told once the picker is off the screen, for an alert cannot come up while it leaves.
    static func show(_ picker: UIDocumentPickerViewController, _ finish: @escaping (URL?) -> Void) {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        guard var top = scenes.compactMap({ $0.keyWindow?.rootViewController }).first else { return finish(nil) }
        while let over = top.presentedViewController { top = over }
        let file = PickedFile { url in
            if shown?.picker === picker { letGo() }
            Task { @MainActor in
                for _ in 0..<100 where picker.presentingViewController != nil { try? await Task.sleep(for:.milliseconds(50)) }
                finish(url)
            }
        }
        letGo()
        shown = (picker, file)
        picker.delegate = file
        top.present(picker,animated:true)
    }

    private static func letGo() {
        shown?.picker.outliveItsSheet()
        shown = nil
    }
}
