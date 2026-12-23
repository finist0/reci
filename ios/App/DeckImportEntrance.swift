import SwiftUI
import ReciCore

extension Notification.Name {
    static let importedDecksChanged = Notification.Name("ReciImportedDecksChanged")
}

private struct ImportPresentation: Identifiable {
    let id = UUID()
    let job: DeckJob?
}

// «Мои колоды» opened: claims the import waiting in the inbox, if any. A request that comes
// while a claim found nothing checks again, since a file may have arrived meanwhile.
@MainActor
final class DeckInboxScan: ObservableObject {
    private var scanning = false
    private var requested = false

    func run(claim: () async throws -> DeckJob?, present: (DeckJob?) -> Void) async throws {
        requested = true
        guard !scanning else { return }
        scanning = true
        defer { scanning = false; requested = false }
        while true {
            requested = false
            let job = try await claim()
            if job != nil || !requested { present(job); return }
        }
    }
}

@MainActor
struct DeckImportEntrance: ViewModifier {
    let model: AppModel
    let router: Router
    @State private var showing: ImportPresentation?
    @StateObject private var scan = DeckInboxScan()
    // Files opened in the app while the sheet is up: each opens when the sheet before it closes.
    // An import left over from before waits for «Мои колоды».
    @State private var arrivals = [DeckJob]()
    @State private var error = ""
    // The deck to study in columns when the sheet closed for it: pushed once the sheet is gone,
    // as a push under a sheet going away may be lost.
    @State private var columns: String?
    @State private var mail: String?
    @Environment(\.openURL) private var openURL
    private static let requested = Notification.Name("ReciDeckImportRequested")

    static func show() { NotificationCenter.default.post(name:requested,object:nil) }

    func body(content: Content) -> some View {
        content
            .onReceive(NotificationCenter.default.publisher(for:Self.requested)) { _ in
                Task {
                    #if DEBUG
                    if ProcessInfo.processInfo.environment["RECI_IMPORT_HANDOFF"] == "late" {
                        do { try DeckImportUITest.seed(DeckImportSession.intakeDirectory) }
                        catch { fail(error); return }
                    }
                    #endif
                    await next()
                }
            }
            .task {
                #if DEBUG
                do {
                    let base = DeckImportSession.intakeDirectory
                    if let file = try await intakeWorker({ try DeckImportUITest.openIn(base) }) {
                        await receive(file)
                        try FileManager.default.removeItem(at:file)
                    } else if ProcessInfo.processInfo.environment["RECI_IMPORT_HANDOFF"] != "late" {
                        try await intakeWorker { try DeckImportUITest.seed(base) }
                    }
                } catch { fail(error) }
                #endif
            }
            .onOpenURL { url in
                guard url.isFileURL else { return }
                let access = url.startAccessingSecurityScopedResource()
                Task {
                    defer { if access { url.stopAccessingSecurityScopedResource() } }
                    await receive(url)
                }
            }
            .sheet(item:$showing,onDismiss:{
                if let id = columns { columns = nil; router.go(.columns(id)) }
                Task { presentArrival() }
            }) { item in
                DeckImportScreen(pending:item.job,model:model,router:router,columns:{ columns = $0 }).environment(\.locale,model.locale)
            }
            .alert(error,isPresented:Binding(get:{ !error.isEmpty },set:{ if !$0 { error = "" } })) {
                if let mail {
                    Button(t("Написать нам письмо")) { openURL(ImportMail.mailto(mail)) { if !$0 { error = ImportMail.noProgram } } }
                    Button(t("Скопировать текст письма")) { UIPasteboard.general.string = mail }
                }
                Button(t("Понятно")) {}
            } message: { if mail != nil { Text(ImportMail.invitation + "\n" + ImportMail.address) } }
    }

    @MainActor private func fail(_ failure: Error, mail draft: String? = nil) {
        mail = draft
        error = DeckImportSession.error(failure)
    }

    @MainActor private func receive(_ url: URL) async {
        do {
            let base = DeckImportSession.intakeDirectory
            let job = try await documentWorker { request in
                try DeckJob.stage(base:base) { try $0.stage(file:url,request:request) }
            }
            arrivals.append(job)
            presentArrival()
        } catch {
            fail(error,mail:DeckImportSession.draft(url.lastPathComponent,size:DeckImportSession.size(url),link:nil,step:"open",error:error))
        }
    }

    @MainActor private func presentArrival() {
        guard showing == nil, !arrivals.isEmpty else { return }
        showing = ImportPresentation(job:arrivals.removeFirst())
    }

    @MainActor private func next() async {
        guard showing == nil else { return }
        do {
            let base = DeckImportSession.intakeDirectory
            try await scan.run(claim:{ try await intakeWorker { try DeckJob.acquire(base:base,create:false) } }) { job in
                if showing == nil { showing = ImportPresentation(job:job) }
            }
        } catch { fail(error) }
    }
}
