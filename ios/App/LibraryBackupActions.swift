import ReciCore
import SwiftUI
import UniformTypeIdentifiers

private let backupType = UTType(exportedAs:"rs.finist.reci.library-backup",conformingTo:.zip)

private struct BackupDocument: FileDocument {
    static var readableContentTypes: [UTType] { [.json,backupType] }
    let bytes: Data
    init(_ bytes: Data) { self.bytes = bytes }
    init(configuration: ReadConfiguration) throws {
        guard let bytes = configuration.file.regularFileContents else { throw Backup.Failure.notAProgressFile }
        self.bytes = bytes
    }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper { FileWrapper(regularFileWithContents:bytes) }
}

struct LibraryBackupActions: View {
    @EnvironmentObject var model: AppModel
    @State private var selected: String?
    @State private var full = false
    @State private var importing = false
    @State private var exporting = false
    @State private var document: BackupDocument?
    @State private var pending: LibraryBackup.Image?
    @State private var confirming = false
    @State private var status = ""
    @State private var working = false
    private var tags: [String] { Decks.all.map(\.target).reduce(into:[]) { if !$0.contains($1) { $0.append($1) } } }
    private var tag: String { selected ?? (tags.contains(model.repo.store.deck.target) ? model.repo.store.deck.target : tags.first ?? "sr") }
    private func save(_ all: Bool) {
        let dir = model.repo.store.dir, language = tag
        full = all
        working = true
        Task { @MainActor in
            defer { working = false }
            do {
                let bytes = try await intakeWorker {
                    try all ? LibraryBackup.export(dir) : LibraryBackup.projection(dir,tag:language)
                }
                document = BackupDocument(bytes)
                exporting = true
            } catch { status = t("Не удалось сохранить файл.") }
        }
    }
    private func pick(_ all: Bool) { full = all; importing = true }
    var body: some View {
        VStack(alignment:.leading,spacing:12) {
            Button(t("Сохранить всю библиотеку")) { save(true) }.layoutRow(t("Сохранить всю библиотеку"))
            Text(t("Файл содержит текст ваших колод. Для восстановления нужна версия с импортом колод.")).font(.footnote)
            Button(t("Восстановить всю библиотеку")) { pick(true) }.layoutRow(t("Восстановить всю библиотеку"))
            Picker(t("Язык совместимого файла"),selection:Binding(get:{ tag },set:{ selected = $0 })) {
                ForEach(tags,id:\.self) { tag in Text(Decks.name(tag)).tag(tag) }
            }
            .layoutRow(t("Язык совместимого файла"))
            Text(t("Только встроенные слова выбранного языка")).font(.footnote)
            Button(t("Сохранить прогресс в файл")) { save(false) }.layoutRow(t("Сохранить прогресс в файл"))
            Button(t("Загрузить прогресс из файла")) { pick(false) }.layoutRow(t("Загрузить прогресс из файла"))
            if working { ProgressView() }
            if !status.isEmpty { Text(status) }
        }
        .padding()
        .disabled(working)
        .fileExporter(isPresented:$exporting,document:document,contentType:full ? backupType : .json,
                      defaultFilename:full ? "reci.recibackup" : "reci-progress-\(tag).json") { result in
            if case .failure = result { status = t("Не удалось сохранить файл.") }
        }
        .fileImporter(isPresented:$importing,allowedContentTypes:full ? [backupType] : [.json]) { result in
            guard case .success(let url) = result else { return }
            let all = full, language = tag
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
