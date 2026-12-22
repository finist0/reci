import SwiftUI
import ReciCore

extension Notification.Name {
    static let importedDecksChanged = Notification.Name("ReciImportedDecksChanged")
}

private struct ImportPresentation: Identifiable {
    let id = UUID()
    let job: DeckJob?
}

@MainActor
final class DeckInboxScan: ObservableObject {
    private var scanning = false
    private var manualRequested = false

    func run(manual: Bool, claim: () async throws -> DeckJob?, present: (DeckJob?) -> Void) async throws {
        if manual { manualRequested = true }
        guard !scanning else { return }
        scanning = true
        defer { scanning = false; manualRequested = false }
        while true {
            let opening = manualRequested
            manualRequested = false
            let job = try await claim()
            if job != nil || opening && !manualRequested { present(job); return }
            if !manualRequested { return }
        }
    }
}

@MainActor
struct DeckImportEntrance: ViewModifier {
    let model: AppModel
    let router: Router
    @Environment(\.scenePhase) private var phase
    @State private var showing: ImportPresentation?
    @StateObject private var scan = DeckInboxScan()
    @State private var error = ""
    private static let requested = Notification.Name("ReciDeckImportRequested")

    static func show() { NotificationCenter.default.post(name:requested,object:nil) }

    func body(content: Content) -> some View {
        content
            .onReceive(NotificationCenter.default.publisher(for:Self.requested)) { _ in
                Task {
                    #if DEBUG
                    if ProcessInfo.processInfo.environment["RECI_IMPORT_HANDOFF"] == "late" {
                        do { try DeckImportUITest.seed(DeckImportSession.intakeDirectory) }
                        catch { self.error = DeckImportSession.error(error); return }
                    }
                    #endif
                    await next(manual:true)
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
                } catch { self.error = DeckImportSession.error(error) }
                #endif
                await next()
            }
            .onChange(of:phase) { if phase == .active { Task { await next() } } }
            .onOpenURL { url in
                guard url.isFileURL else { return }
                let access = url.startAccessingSecurityScopedResource()
                Task {
                    defer { if access { url.stopAccessingSecurityScopedResource() } }
                    await receive(url)
                }
            }
            .sheet(item:$showing,onDismiss:{ Task { await next() } }) { item in
                DeckImportScreen(pending:item.job,model:model,router:router).environment(\.locale,model.locale)
            }
            .alert(error,isPresented:Binding(get:{ !error.isEmpty },set:{ if !$0 { error = "" } })) { Button(t("Понятно")) {} }
    }

    @MainActor private func receive(_ url: URL) async {
        do {
            let base = DeckImportSession.intakeDirectory
            let job = try await documentWorker { request in
                try DeckJob.stage(base:base) { try $0.stage(file:url,request:request) }
            }
            if showing == nil { showing = ImportPresentation(job:job) }
        } catch { self.error = DeckImportSession.error(error) }
    }

    @MainActor private func next(manual: Bool = false) async {
        guard showing == nil else { return }
        do {
            let base = DeckImportSession.intakeDirectory
            try await scan.run(manual:manual,claim:{ try await intakeWorker { try DeckJob.acquire(base:base,create:false) } }) { job in
                if showing == nil { showing = ImportPresentation(job:job) }
            }
        } catch { self.error = DeckImportSession.error(error) }
    }
}
