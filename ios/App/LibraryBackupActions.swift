import ReciCore
import SwiftUI
import UniformTypeIdentifiers

private let backupType = UTType(exportedAs:"rs.finist.reci.library-backup",conformingTo:.zip)

struct LibraryBackupActions: View {
    @EnvironmentObject var model: AppModel
    @State private var selected: String?
    @State private var full = false
    @State private var pending: LibraryBackup.Image?
    @State private var confirming = false
    @State private var status = ""
    @State private var working = false
    @State private var saving: Task<Void,Never>?
    private var tags: [String] { Decks.all.map(\.target).reduce(into:[]) { if !$0.contains($1) { $0.append($1) } } }
    private var tag: String { selected ?? (tags.contains(model.repo.store.deck.target) ? model.repo.store.deck.target : tags.first ?? "sr") }
    private func save(_ all: Bool) {
        let dir = model.repo.store.dir, language = tag
        full = all
        working = true
        saving = Task { @MainActor in
            defer { working = false }
            let temporary = FileManager.default.temporaryDirectory
            let place = temporary.appendingPathComponent("backup-\(UUID().uuidString)")
            let file = place.appendingPathComponent(all ? "reci.recibackup" : "reci-progress-\(language).json")
            let remove = { _ = try? FileManager.default.removeItem(at:place) }
            do {
                try await intakeWorker {
                    let files = FileManager.default
                    // The app may have ended with a picker open, and its file stayed.
                    for old in (try? files.contentsOfDirectory(at:temporary,includingPropertiesForKeys:nil)) ?? [] where old.lastPathComponent.hasPrefix("backup-") {
                        try? files.removeItem(at:old)
                    }
                    let bytes = try all ? LibraryBackup.export(dir) : LibraryBackup.projection(dir,tag:language)
                    try files.createDirectory(at:place,withIntermediateDirectories:true)
                    try bytes.write(to:file)
                }
                // The page was left meanwhile.
                if Task.isCancelled { return remove() }
                // The picker moves the file away; what is left when it closes goes.
                FilePicker.show(UIDocumentPickerViewController(forExporting:[file])) { _ in remove() }
            } catch {
                remove()
                status = t("Не удалось сохранить файл.")
            }
        }
    }
    private func pick(_ all: Bool) {
        full = all
        FilePicker.show(UIDocumentPickerViewController(forOpeningContentTypes:all ? [backupType] : [.json])) { url in
            if let url { open(url,all) }
        }
    }
    private func open(_ url: URL, _ all: Bool) {
        let language = tag
        let access = url.startAccessingSecurityScopedResource()
        working = true
        Task { @MainActor in
            defer { working = false; if access { url.stopAccessingSecurityScopedResource() } }
            do {
                pending = try await intakeWorker {
                    let size = try url.resourceValues(forKeys:[.fileSizeKey]).fileSize
                    guard let size, size <= LibraryBackup.limit else { throw Backup.Failure.notAProgressFile }
                    let data = try Data(contentsOf:url,options:.mappedIfSafe)
                    return try all ? LibraryBackup.read(data) : LibraryBackup.compatible(data,tag:language)
                }
                confirming = true
            } catch { status = t("Это не файл с прогрессом.") }
        }
    }
    var body: some View {
        VStack(alignment:.leading,spacing:12) {
            Button(t("Сохранить всю библиотеку")) { save(true) }.layoutRow(t("Сохранить всю библиотеку"))
            Text(t("Файл содержит текст ваших колод. Для восстановления нужна версия с импортом колод.")).font(.footnote)
            Button(t("Восстановить всю библиотеку")) { pick(true) }.layoutRow(t("Восстановить всю библиотеку"))
            MenuChoice(title:t("Язык совместимого файла"),options:tags.map(Decks.name),selected:tags.firstIndex(of:tag) ?? 0) { selected = tags[$0] }
                .layoutRow(t("Язык совместимого файла"))
            Text(t("Только встроенные слова выбранного языка")).font(.footnote)
            Button(t("Сохранить прогресс в файл")) { save(false) }.layoutRow(t("Сохранить прогресс в файл"))
            Button(t("Загрузить прогресс из файла")) { pick(false) }.layoutRow(t("Загрузить прогресс из файла"))
            if working { ProgressView() }
            if !status.isEmpty { Text(status) }
        }
        .padding()
        .disabled(working)
        .onDisappear { saving?.cancel() }
        .alert(full ? t("Заменить всю библиотеку?") : t("Заменит прогресс на этом устройстве"),isPresented:$confirming) {
            Button(t("Отмена"),role:.cancel) { pending = nil }
            Button(t("Заменить"),role:.destructive) {
                guard let image = pending else { return }
                let dir = model.repo.store.dir
                pending = nil
                working = true
                Task { @MainActor in
                    defer { working = false }
                    do {
                        try await intakeWorker { try LibraryBackup.restore(image,into:dir) }
                        model.libraryRestored()
                        status = t("Прогресс сохранён.")
                    } catch { status = t("Не удалось сохранить файл.") }
                }
            }
        } message: { Text((full ? "" : Decks.name(tag) + " · ") + t("Карточек: %d",pending?.count ?? 0)) }
    }
}
