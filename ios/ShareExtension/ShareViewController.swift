import UIKit
import UniformTypeIdentifiers
import ReciCore

final class ShareViewController: UIViewController {
    private struct Interface: Decodable {
        let uiLang: String
        let latinFirst: Bool?
    }
    private let status = UILabel()
    private let submit = UIButton(type:.system)
    private let cancel = UIButton(type:.system)
    private var staged = false
    private var request: DeckReadRequest?

    override func viewDidLoad() {
        super.viewDidLoad()
        if let url = Bundle.main.url(forResource:"ui",withExtension:"json"), let data = try? Data(contentsOf:url) { I18n.load(data) }
        let tag = Locale.preferredLanguages.first ?? "en"
        I18n.lang = Decks.guessUi(Locale(identifier:tag).language.languageCode?.identifier ?? "en")
        I18n.latin = Decks.guessLatin(tag)
        if let group = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier:"group.rs.finist.reci"),
           let data = try? Data(contentsOf:group.appendingPathComponent("reci/prefs.json")),
           let prefs = try? JSONDecoder().decode(Interface.self,from:data), Decks.uiLangs.contains(prefs.uiLang) {
            I18n.lang = prefs.uiLang
            I18n.latin = prefs.latinFirst ?? I18n.latin
        }
        view.backgroundColor = .systemBackground
        status.numberOfLines = 0
        status.textAlignment = .center
        status.text = t("Мои колоды")
        submit.setTitle(t("Импортировать"),for:.normal)
        cancel.setTitle(t("Отмена"),for:.normal)
        submit.addTarget(self,action:#selector(save),for:.touchUpInside)
        cancel.addTarget(self,action:#selector(close),for:.touchUpInside)
        let stack = UIStackView(arrangedSubviews:[status,submit,cancel])
        stack.axis = .vertical
        stack.spacing = 12
        stack.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(stack)
        NSLayoutConstraint.activate([
            stack.centerYAnchor.constraint(equalTo:view.safeAreaLayoutGuide.centerYAnchor),
            stack.leadingAnchor.constraint(equalTo:view.layoutMarginsGuide.leadingAnchor),
            stack.trailingAnchor.constraint(equalTo:view.layoutMarginsGuide.trailingAnchor)
        ])
    }

    @objc private func close() {
        request?.cancel(); request = nil
        extensionContext?.cancelRequest(withError:NSError(domain:NSCocoaErrorDomain,code:NSUserCancelledError))
    }

    @objc private func save() {
        if staged { extensionContext?.completeRequest(returningItems:nil); return }
        let attachments = (extensionContext?.inputItems as? [NSExtensionItem] ?? []).flatMap { $0.attachments ?? [] }
        guard attachments.count == 1, let provider = attachments.first,
              let container = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier:"group.rs.finist.reci") else {
            status.text = t("Выберите файл APKG, CSV, TSV или TXT"); return
        }
        submit.isEnabled = false
        let attempt = DeckReadRequest()
        request = attempt
        let deadline = attempt.timeout(on:.main) { [weak self] in
            guard let self, self.request === attempt else { return }
            self.request = nil
            self.status.text = t("Не удалось прочитать или сохранить колоду")
            self.submit.isEnabled = true
        }
        let base = container.appendingPathComponent("reci",isDirectory:true)
        let complete: (Result<DeckJob,Error>) -> Void = { [weak self] result in
            DispatchQueue.main.async {
                deadline.cancel()
                guard let self, self.request === attempt else {
                    if case .success(let job) = result { job.discard() }
                    return
                }
                self.request = nil
                self.submit.isEnabled = true
                switch result {
                case .success:
                    self.staged = true
                    self.status.text = t("Откройте приложение, чтобы проверить колоду.")
                    self.submit.setTitle(t("Понятно"),for:.normal)
                    self.cancel.isHidden = true
                case .failure(let error):
                    self.cancel.isEnabled = true
                    switch error as? IntakeFailure {
                    case .busy: self.status.text = t("Завершите или закройте другой импорт")
                    case .backup: self.status.text = t("Резервная копия Anki не поддерживается. Экспортируйте колоду.")
                    case .limit: self.status.text = t("Колода слишком велика. Экспортируйте меньший раздел без медиа.")
                    case .invalidURL: self.status.text = t("Введите прямую ссылку HTTPS без имени пользователя и пароля")
                    default: self.status.text = t("Не удалось прочитать или сохранить колоду")
                    }
                }
            }
        }
        Self.receive(provider,base:base,request:attempt,complete:complete)
    }

    nonisolated private static func receive(_ provider: NSItemProvider, base: URL, request: DeckReadRequest, complete: @escaping (Result<DeckJob,Error>) -> Void) {
        // A provider's temporary representation is valid only inside its callback.
        let stage: (@escaping (DeckJob) throws -> Void) -> Void = { write in
            complete(Result {
                try request.check()
                return try DeckJob.stage(base:base,request:request,write:write)
            })
        }
        let textLink = {
            provider.loadItem(forTypeIdentifier:UTType.plainText.identifier,options:nil) { value,_ in
                stage {
                    guard let text = value as? String else { throw IntakeFailure.invalidURL }
                    try $0.stage(link:text)
                }
            }
        }
        let suppliedName = provider.suggestedName
        if provider.hasItemConformingToTypeIdentifier(UTType.fileURL.identifier) {
            provider.loadItem(forTypeIdentifier:UTType.fileURL.identifier,options:nil) { value,_ in
                stage {
                    guard let url = Self.url(value), url.isFileURL else { throw IntakeFailure.read }
                    try $0.stage(file:url,name:suppliedName,request:request)
                }
            }
        } else if provider.hasItemConformingToTypeIdentifier(UTType.url.identifier) {
            provider.loadItem(forTypeIdentifier:UTType.url.identifier,options:nil) { value,_ in
                stage {
                    guard let url = Self.url(value) else { throw IntakeFailure.invalidURL }
                    if url.isFileURL { try $0.stage(file:url,name:suppliedName,request:request) } else { try $0.stage(link:url.absoluteString) }
                }
            }
        } else if let type = provider.registeredTypeIdentifiers.first(where:{ identifier in
            guard let u = UTType(identifier) else { return false }
            return ["apkg","colpkg","csv","tsv"].contains(u.preferredFilenameExtension ?? "") || u.conforms(to:.plainText)
        }) {
            let name = provider.suggestedName
            provider.loadFileRepresentation(forTypeIdentifier:type) { url,_ in
                if url == nil, UTType(type)?.conforms(to:.plainText) == true { textLink(); return }
                stage {
                    guard let url else { throw IntakeFailure.read }
                    try $0.stage(file:url,name:name,request:request)
                    // Some hosts share selected link text through a plain-text representation.
                    if UTType(type)?.conforms(to:.plainText) == true, name == nil, let file = $0.file,
                       let size = try file.resourceValues(forKeys:[.fileSizeKey]).fileSize, size <= 8192,
                       let value = try? String(contentsOf:file,encoding:.utf8), (try? DeckJob.address(value)) != nil {
                        try $0.stage(link:value)
                        try FileManager.default.removeItem(at:file)
                    }
                }
            }
        } else { textLink() }
    }

    nonisolated private static func url(_ item: NSSecureCoding?) -> URL? {
        if let url = item as? URL { return url }
        if let data = item as? Data { return URL(dataRepresentation:data,relativeTo:nil) }
        return (item as? String).flatMap { URL(string:$0) }
    }
}
