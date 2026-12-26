import SwiftUI
import UIKit
import UniformTypeIdentifiers
import ReciCore

struct DeckLanguage: Identifiable {
    let learned: Bool
    var id: Bool { learned }
}

// A language of a deck: its list opens as a page to search in, so no arrows of a menu.
struct DeckLanguageLabel: View {
    let model: AppModel
    let title: String
    let value: String
    var body: some View {
        LabeledContent(title) {
            HStack {
                Text(value.isEmpty ? "—" : (model.locale.localizedString(forIdentifier:value) ?? value))
                Image(systemName:"chevron.right").font(.ui(14)).foregroundStyle(model.palette.faint).accessibilityHidden(true)
            }
        }
    }
}

private struct ImportMailOffer: View {
    let text: String
    @State private var note = ""
    @Environment(\.openURL) private var openURL

    var body: some View {
        Section {
            Text(ImportMail.invitation)
            Button(t("Написать нам письмо")) {
                openURL(ImportMail.mailto(text)) { opened in note = opened ? "" : ImportMail.noProgram }
            }.accessibilityIdentifier("importMail").traceAddress(ImportMail.mailto(text))
            if !note.isEmpty { Text(note) }
            Text(ImportMail.address).textSelection(.enabled)
            Button(t("Скопировать текст письма")) {
                UIPasteboard.general.string = text
                note = t("Текст письма скопирован")
            }
        }
    }
}

extension ImportMail {
    static var invitation: String { t("Расскажите нам, что не получилось: откроется черновик письма с названием файла, диагностикой и ссылкой на колоду, если она известна. В ссылке может быть ключ доступа. Прочитайте черновик, поправьте и отправьте сами. Файл колоды к письму не прикладывается.") }
    static var noProgram: String { t("Нет почтовой программы. Скопируйте текст письма и отправьте его на адрес ниже.") }
}

extension View {
    // UI tests read the link in the accessibility value of its button: they never open a mail program
    // or a browser.
    func traceAddress(_ url: URL) -> some View {
        #if DEBUG
        let traced = ProcessInfo.processInfo.arguments.contains { $0.hasPrefix("-uitest") }
        return accessibilityValue(traced ? url.absoluteString : "")
        #else
        return self
        #endif
    }
}

// A form that stays in its place under another view: the list of UIKit that draws it is hidden from
// VoiceOver. XCTest still lists its rows, so DeckHostTests checks it.
@MainActor final class KeptForm {
    weak var list: UIView? { didSet { list?.accessibilityElementsHidden = covered } }
    var covered = false { didSet { list?.accessibilityElementsHidden = covered } }
}

// In a row the form begins with: tells the list the row is in.
struct FormFinder: UIViewRepresentable {
    let kept: KeptForm

    final class Finder: UIView {
        var kept: KeptForm?
        override func didMoveToWindow() {
            super.didMoveToWindow()
            guard window != nil else { return }
            var above = superview
            while let view = above, !(view is UICollectionView) { above = view.superview }
            if let above { kept?.list = above }
        }
    }

    func makeUIView(context: Context) -> Finder {
        let finder = Finder()
        finder.isUserInteractionEnabled = false
        finder.kept = kept
        return finder
    }
    func updateUIView(_ finder: Finder, context: Context) {}
}

private extension View {
    func covered(_ covered: Bool, _ kept: KeptForm) -> some View {
        opacity(covered ? 0 : 1).allowsHitTesting(!covered).onChange(of:covered,initial:true) { _,now in kept.covered = now }
    }
}

struct DeckImportScreen: View {
    @StateObject private var session: DeckImportSession
    @State private var studying = false
    @State private var savedStudy: DeckPublication?
    @State private var picker = false
    @State private var pickedDocument = false
    @State private var language: DeckLanguage?
    @State private var confirmWiktionary = false
    @State private var question: Question?
    @State private var asking = false
    // How many times the catalogue was shown with something told.
    @State private var told = 0
    @State private var deckForm = KeptForm()
    @State private var catalogueForm = KeptForm()
    let pending: DeckJob?
    @Environment(\.locale) private var locale
    let model: AppModel
    let router: Router
    // Told the deck to study in columns before the screen closes for it.
    let columns: (String) -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var phase

    init(session: DeckImportSession? = nil, pending: DeckJob?, model: AppModel, router: Router, columns: @escaping (String) -> Void) {
        _session = StateObject(wrappedValue:session ?? DeckImportSession())
        self.pending = pending
        self.model = model
        self.router = router
        self.columns = columns
    }

    var body: some View {
        page
        .background(model.palette.bg)
        .tint(model.palette.accent)
        .overlay(alignment:.bottom) { ImportToast(model:model) }
        .choiceHost()
        .environmentObject(model)
        .interactiveDismissDisabled(session.busy || session.draft.unsaved || session.unsaved || session.unsent || studying || picker || language != nil)
        .onDisappear {
            // Saving and studying an import closes the screen over an unsaved list too.
            session.keepTexts()
            if !session.busy && !studying && !picker && language == nil { session.close() }
        }
        .onChange(of:phase) { if phase != .active { session.keepTexts() } }
        // A field of the view left would keep the keyboard.
        .onChange(of:session.view) { UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder),to:nil,from:nil,for:nil) }
        .onChange(of:session.message) { if !session.message.isEmpty { UIAccessibility.post(notification:.announcement,argument:session.message) } }
        .task {
            session.course = first ? [] : [model.deck.target, model.deck.native]
            session.site = model.dict.get
            session.telemetry = model.telemetry
            session.changed = model.importedDecksChanged
            session.nameLanguages(model.locale)
            session.start(pending)
        }
        .modifier(ListAlerts(session:session,source:source,asking:$confirmWiktionary))
        .sheet(isPresented:$picker,onDismiss:{
            if !pickedDocument { session.cancelPicker() }
        }) {
            NavigationStack {
                DeckDocumentPicker(types:Self.types) { file in
                    if let file {
                        pickedDocument = true
                        session.receive(file,pending:pending)
                    }
                    picker = false
                }
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(t("Отмена")) { picker = false }
                            .accessibilityIdentifier("cancelDeckPicker")
                    }
                }
            }
        }
        .sheet(item:$language) { choice in
            DeckLanguagePicker(learned:choice.learned,preferred:choice.learned ? session.learned : session.translation) { tag in
                if choice.learned { session.learned = tag; session.learnedChosen = true }
                else { session.translation = tag; session.translationChosen = true }
                language = nil
            }
        }
        .alert(question?.text ?? "",isPresented:$asking,presenting:question) { q in
            Button(t("Отмена"),role:.cancel) {}
            Button(q.yes,role:.destructive) { q.act() }
        } message: { q in if !q.more.isEmpty { Text(q.more) } }
    }

    private var page: some View {
        let open = session.view == .deck && !studying
        let listed = session.view == .catalogue && !studying && !session.busy
        return VStack(spacing:0) {
            Header(title:t("Мои колоды"),back:goBack,id:"importBack").disabled(session.busy || studying).padding(.top,6)
                .overlay(alignment:.trailing) { if open && session.busy { ProgressView().padding(.trailing,20) } }
            // Over the words of a deck, which stay where they are scrolled to.
            if open {
                VStack(alignment:.leading,spacing:8) {
                    if !session.message.isEmpty { Text(session.message).accessibilityIdentifier("importMessage") }
                    if let savedStudy { Button(t("Продолжить")) { study(savedStudy) } }
                }.frame(maxWidth:.infinity,alignment:.leading).padding(.horizontal,20)
            }
            ZStack {
                // It stays under a view over it, or it would begin at its top again.
                if let deck = session.deck {
                    DeckView(model:model,session:session,deck:deck,first:first,kept:deckForm,ask:ask) { id in leave { columns(id) } }
                        .covered(!open,deckForm)
                }
                // The catalogue too, under a message, a file or a download begun from it.
                if let browsing = session.browsing {
                    catalogue(browsing,listed:listed).covered(!listed,catalogueForm)
                }
                if !open && !listed { form.id(session.view) }
            }
            .scrollContentBackground(.hidden)
        }
    }

    // What is told stands above the first deck, so the form then begins at its top again.
    private func catalogue(_ browsing: DeckImportSession.Browsing, listed: Bool) -> some View {
        Form {
            Group {
                if listed {
                    notes
                    if savedStudy != nil { again }
                    if session.unread { textOptions }
                }
                CatalogueView(model:model,session:session,browsing:browsing,kept:catalogueForm,pick:pick)
            }.listRowBackground(model.palette.panel)
        }
        .id(told)
        .onChange(of:listed ? session.message : "") { _,now in if !now.isEmpty { told += 1 } }
    }
    private var form: some View {
        let panel = model.palette.panel
        return ScrollViewReader { page in
            Form {
                Group { notes }.listRowBackground(panel)
                if studying { ProgressView() }
                else if session.busy && !session.asking { Group { working }.listRowBackground(panel) }
                else {
                    if savedStudy != nil && session.review == nil { again.listRowBackground(panel) }
                    if session.textFile && (session.view == .fields || session.unread) { textOptions.listRowBackground(panel) }
                    content
                }
            }
            // On a small screen the button that goes on is below the edge, which may fall right
            // between two rows: the indicator tells that there is more.
            .scrollIndicatorsFlash(trigger:step)
            // What a lookup found makes the list longer and pushes its message below the edge.
            .onChange(of:session.asking) { _,asking in
                guard !asking, !session.message.isEmpty else { return }
                DispatchQueue.main.async { withAnimation { page.scrollTo("told") } }
            }
        }
    }
    // What the last action told, with what is offered for it.
    @ViewBuilder private var notes: some View {
        if session.view != .list {
            if !session.message.isEmpty { Text(session.message).accessibilityIdentifier("importMessage") }
            if let mail = session.mail { ImportMailOffer(text:mail) }
        }
        if session.counted {
            Text(t("Мы узнаем об этом: номер колоды в каталоге и код ошибки уйдут с анонимной статистикой.")).accessibilityIdentifier("deadDeck")
        }
        if let page = session.changedPage {
            Link(t("Страница колоды"),destination:page).accessibilityIdentifier("changedPage")
        }
        if let flag = session.flag {
            Button(t("Сообщить о проблеме")) { session.openForm(flag) }.accessibilityIdentifier("flagFailed")
        }
    }
    @ViewBuilder private var working: some View {
        if let deck = session.loading {
            Text(deck.title).font(.headline)
            Text(t("Загрузка колоды…"))
        }
        ProgressView()
        if !session.previewCount.isEmpty { Text(t("Подготовка предпросмотра…") + " " + session.previewCount) }
        if !session.saving { Button(t("Отмена")) { session.cancel() } }
    }
    // A deck saved but not opened for study.
    @ViewBuilder private var again: some View {
        if let savedStudy { Button(t("Продолжить")) { study(savedStudy) } }
    }
    @ViewBuilder private var content: some View {
        let panel = model.palette.panel
        switch session.view {
        case .preview: if let review = session.review { confirmation(review).listRowBackground(panel) }
        case .fields:
            if let document = session.document {
                DeckMappingForm(document:document,session:session).listRowBackground(panel)
                Button(t("Предпросмотр")) { session.work { try await session.preview() } }
                    .disabled(session.selected.isEmpty || session.maps.isEmpty)
                    .accessibilityIdentifier("previewImport").listRowBackground(panel)
            }
        case .form: if let form = session.form { CatalogueFormView(model:model,session:session,form:form).listRowBackground(panel) }
        case .list: listDraft.listRowBackground(panel)
        case .file: FileView(model:model,session:session,pick:pick)
        case .decks: DecksView(model:model,session:session,first:first)
        case .deck, .catalogue: EmptyView()
        }
    }

    // What the form asks now; none while it works.
    private enum Step { case none, message, fields, review }
    private var step: Step {
        if studying || session.busy { return .none }
        return session.review != nil ? .review : session.document != nil ? .fields : session.form != nil ? .message : .none
    }
    private static let types: [UTType] = ["apkg","colpkg","csv","tsv","txt"].compactMap { UTType(filenameExtension:$0) } + [.plainText]
    // The first start still asks for the languages: no deck is learned yet, so nothing here goes by
    // its languages, and an import is studied at once.
    private var first: Bool { model.intro == .pair }
    private func ask(_ q: Question) {
        question = q
        asking = true
    }
    // One step, and out of the first view. What was typed into the open deck or a message is lost only
    // by a yes.
    private func goBack() {
        if session.view == .deck && session.unsaved {
            ask(Question(text:t("Исправление не сохранено. Закрыть без него?"),yes:t("Закрыть")) { session.endEdit() })
        } else if session.view == .form && session.unsent {
            ask(Question(text:t("Сообщение не отправлено. Закрыть без него?"),yes:t("Закрыть")) { _ = session.back() })
        } else if !session.back() { leave {} }
    }
    // Closes the screen, `then` told first. What waits in the open deck and in a list is lost only by a
    // yes, one for both: a question asked as another goes away may never be shown.
    private func leave(_ then: @escaping () -> Void) {
        let texts = [session.unsaved ? t("Исправление не сохранено. Закрыть без него?") : nil,
                     session.draft.unsaved ? t(session.draft.deck != nil ? "Слова не добавлены. Закрыть и потерять их?" : "Список не сохранён. Закрыть и потерять его?") : nil].compactMap { $0 }
        let go = {
            session.endEdit()
            session.dropDraft()
            then()
            dismiss()
        }
        if texts.isEmpty { go() } else { ask(Question(text:texts.joined(separator:"\n"),yes:t("Закрыть"),act:go)) }
    }
    private var titleField: some View {
        TextField(t("Название колоды"),text:$session.name).accessibilityIdentifier("deckName")
    }
    private func languageButton(_ learned: Bool) -> some View {
        let value = learned ? session.learned : session.translation
        return Button {
            language = DeckLanguage(learned:learned)
        } label: {
            DeckLanguageLabel(model:model,title:t(learned ? "Учу" : "Перевод на"),value:value)
        }.accessibilityIdentifier(learned ? "learnedLanguage" : "translationLanguage")
    }
    private var textOptions: some View {
        Section {
            let codes: [UInt8?] = [nil,9,44,59,124,32,58], html: [Bool?] = [nil,true,false]
            let signs = codes.map { code -> String in
                guard let code else { return t("Автоматически") }
                return code == 9 ? "⇥" : code == 32 ? "␣" : String(UnicodeScalar(code))
            }
            let answers = [t("Автоматически"),t("Да"),t("Нет")]
            MenuChoice(title:t("Разделитель"),options:signs,widths:signs + answers,selected:codes.firstIndex(of:session.separator) ?? 0,font:.body) {
                session.separator = codes[$0]
            }.onChange(of:session.separator) { session.work { try await session.parse() } }
            MenuChoice(title:"HTML",options:answers,widths:signs + answers,selected:html.firstIndex(of:session.html) ?? 0,font:.body) {
                session.html = html[$0]
            }.onChange(of:session.html) { session.work { try await session.parse() } }
            Toggle(t("Первая строка содержит названия полей"),isOn:$session.header)
                .onChange(of:session.header) { session.work { try await session.parse() } }
        }
    }

    private func pick(_ deck: CatalogueDeck?) {
        session.preparePicker(deck) {
            #if DEBUG
            do {
                if let file = try DeckImportUITest.pickerResult(in:session.job) { session.receive(file); return }
            } catch { session.message = DeckImportSession.error(error); return }
            #endif
            pickedDocument = false
            picker = true
        }
    }

    private static let origins: [SchoolList.Origin:String] = [.deck:"Из словаря",.own:"Свой перевод",.privateCard:"Из моей колоды",.wiki:"Викисловарь"]
    private var source: Wiktionary.Source? { session.draft.pair.flatMap { Wiktionary.source($0.learned,$0.translation) } }
    // Our dictionary and the favourites are of the pair learned; a deck may be in other languages.
    private var ownPair: Bool { !first && session.draft.pair == model.deck.pair }
    private var words: [Word] { ownPair ? model.repo.words : [] }
    @ViewBuilder private var listDraft: some View {
        Group { listWords }.disabled(session.asking)
        // The lookup, the message and the save button stand together, below a long list.
        if let source { wiktionary(source) }
        Section {
            if !session.message.isEmpty { Text(session.message).accessibilityIdentifier("importMessage").id("told") }
            Button(t(session.draft.deck != nil ? "Сохранить в колоду" : "Сохранить список")) { session.saveList(words) }.accessibilityIdentifier("saveList")
        }.disabled(session.asking)
    }
    @ViewBuilder private func wiktionary(_ source: Wiktionary.Source) -> some View {
        let missing = session.untranslated
        if session.asking {
            Section {
                ProgressView()
                Button(t("Отмена")) { session.cancel() }.accessibilityIdentifier("stopWiktionary")
            }
        } else if !missing.isEmpty {
            Section {
                Text(t("Слова без перевода можно поискать в Викисловаре: по кнопке они будут отправлены на %s.",source.host))
                Button(t("Найти в Викисловаре: %d",missing.count)) { confirmWiktionary = true }.accessibilityIdentifier("findInWiktionary")
            }
        }
    }
    @ViewBuilder private var listWords: some View {
        let deck = session.draft.deck != nil ? session.deck : nil
        Section(t(deck != nil ? "Добавить слова" : "Новый список")) {
            if let deck { Text(verbatim:deck.family.name).font(.headline).accessibilityIdentifier("listDeck") }
            if let pair = session.draft.pair { Text(verbatim:session.pairText(pair)) }
            if let section = deck?.lastSection { Text(t("Слова войдут в раздел «%s».",section)).accessibilityIdentifier("listSection") }
            if deck == nil { TextField(t("Название списка"),text:$session.draft.name).accessibilityIdentifier("listName") }
        }
        Section(t("Слова")) {
            Text(t("По слову в строке или через запятую. Перевод можно дать после тире."))
            TextEditor(text:$session.draft.text).frame(minHeight:110)
                .textInputAutocapitalization(.never).autocorrectionDisabled()
                .accessibilityLabel(t("Слова")).accessibilityIdentifier("listWords")
            Button(t("Добавить слова")) { session.addWords(words) }.accessibilityIdentifier("addListWords")
            if ownPair {
                Button(t("Добавить избранное")) {
                    let repo = model.repo
                    session.addFavourites(repo.words.filter { repo.inCategory($0,"M:fav") })
                }.accessibilityIdentifier("addListFavourites")
            }
        }
        if !session.draft.rows.isEmpty { Text(t("Слов: %d",session.draft.rows.count)).font(.headline) }
        ForEach(session.draft.rows) { item in
            Section {
                Text(verbatim:item.row.word)
                TextField(t("Нужен перевод"),text:Binding(get:{ session.text(of:item.id) },set:{ session.retype(item.id,$0) }))
                    .textInputAutocapitalization(.never).autocorrectionDisabled().accessibilityIdentifier("listMeaning-" + item.row.word)
                if let origin = Self.origins[item.row.origin] {
                    Text(t(origin)).font(.footnote).foregroundStyle(model.palette.secondary).accessibilityIdentifier("listOrigin-" + item.row.word)
                }
                Button(t("Убрать"),role:.destructive) { session.draft.rows.removeAll { $0.id == item.id } }.accessibilityIdentifier("listRemove-" + item.row.word)
            }
        }
    }

    private func detected(_ guess: (tag:String?,confidence:String)) -> String {
        let confidence = t(guess.confidence == "likely" ? "Вероятно" : guess.confidence == "possible" ? "Возможно" : "Не определено")
        return [t("Определено автоматически"), guess.tag.map { locale.localizedString(forIdentifier:$0) ?? $0 }, confidence].compactMap { $0 }.joined(separator:" · ")
    }
    @ViewBuilder private func confirmation(_ r: DeckReview) -> some View {
        Section(t("Предпросмотр")) {
            Text(t("Карточек: %d",r.count))
            if r.skipped[0] > 0 { Text(t("Пропущены задания с пропусками: %d",r.skipped[0])) }
            if r.skipped[1] > 0 { Text(t("Пропущены записи только с медиа: %d",r.skipped[1])) }
            if r.skipped[2] > 0 { Text(t("Пропущены записи с пустыми полями: %d",r.skipped[2])) }
            if r.oversized > 0 { Text(t("Пропущены записи с очень длинным полем: %d",r.oversized)) }
            Text(t("Аудио и изображения не импортируются."))
            ForEach(r.samples.keys.sorted(),id:\.self) { id in
                VStack(alignment:.leading) {
                    Text(session.document?.types[id] ?? id).font(.headline)
                    Text(t("Карточек: %d",r.counts[id] ?? 0))
                    Text((r.samples[id] ?? []).joined(separator:"\n"))
                }
            }
        }
        Section {
            titleField
            Text(detected(r.learned)); languageButton(true)
            Text(detected(r.translation)); languageButton(false)
            Group {
                if !first { Button(t("Сохранить колоду")) { save(study:false) }.accessibilityIdentifier("saveImport") }
                Button(t("Сохранить и учить")) { save(study:true) }.accessibilityIdentifier("studyImport")
            }.disabled(r.count == 0 || session.learned.isEmpty || session.translation.isEmpty || session.name.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty)
        }
    }
    private func save(study: Bool) {
        savedStudy = nil
        if study { session.save { self.study($0) } } else { session.save() }
    }
    private func study(_ publication: DeckPublication) {
        guard !studying else { return }
        savedStudy = nil
        studying = true
        model.refreshBeforeImportedStudy()
        model.studyImported(publication.pair.learned,publication.pair.translation,sections:publication.sections,failed:{
            studying = false
            savedStudy = publication
            session.message = t("Изменения сохранены") + ". " + t("Не удалось сохранить изменения в колоде")
        }) {
            studying = false
            savedStudy = nil
            router.path.removeAll()
            dismiss()
        }
    }
}

// What a word list asks before it sends words away.
private struct ListAlerts: ViewModifier {
    @ObservedObject var session: DeckImportSession
    let source: Wiktionary.Source?
    @Binding var asking: Bool

    func body(content: Content) -> some View {
        let missing = session.untranslated
        content
            .alert(source.map { t("Отправить эти слова на %s?",$0.host) } ?? "",isPresented:$asking,presenting:source) { source in
                Button(t("Отмена"),role:.cancel) {}
                Button(t("Отправить")) { session.findMissing(missing,in:source) }
            } message: { _ in Text(verbatim:missing.map(\.row.word).joined(separator:"\n")) }
    }
}

struct DeckLanguagePicker: View {
    let learned: Bool
    let preferred: String
    let choose: (String) -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(\.locale) private var locale
    @State private var query = ""
    private struct Choice: Identifiable {
        let id, name: String
    }
    @State private var choices: [Choice] = []
    var body: some View {
        NavigationStack {
            List {
                let code = query.trimmingCharacters(in:.whitespacesAndNewlines)
                if let tag = try? DeckImporter.inputLanguageTag(code) {
                    Button(tag) { choose(tag) }.accessibilityIdentifier("languageCode")
                }
                ForEach(choices.filter { query.isEmpty || $0.id.localizedCaseInsensitiveContains(query) || $0.name.localizedCaseInsensitiveContains(query) }) { item in
                    Button(item.name + " · " + item.id) { choose(item.id) }
                }
            }
            .searchable(text:$query,placement:.navigationBarDrawer(displayMode:.always),prompt:t("Язык или код BCP 47"))
            .navigationTitle(t(learned ? "Учу" : "Перевод на"))
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button { dismiss() } label: { Image(systemName:"chevron.backward") }
                        .accessibilityLabel(t("Назад"))
                }
            }
            .task {
                let language = locale
                let priority = [preferred,"sr","ru","en","es","zh","de","fr","it","ja"].filter { !$0.isEmpty }
                choices = await Task.detached {
                    let tags = Set(priority + Locale.isoLanguageCodes + Locale.availableIdentifiers.map { Locale(identifier:$0).identifier(.bcp47) })
                    return tags.map { Choice(id:$0,name:language.localizedString(forIdentifier:$0) ?? $0) }
                        .filter { $0.id != "und" && (priority.contains($0.id) || $0.name.lowercased() != $0.id.lowercased()) }
                        .sorted { a,b in
                            let x = priority.firstIndex(of:a.id) ?? Int.max, y = priority.firstIndex(of:b.id) ?? Int.max
                            return x == y ? a.name.localizedStandardCompare(b.name) == .orderedAscending : x < y
                        }
                }.value
            }
        }
    }
}

private struct DeckMappingForm: View {
    let document: ImportDocument
    @ObservedObject var session: DeckImportSession

    var body: some View {
        let tree = document.branches
        if tree.count > 1 {
            Section(t("Разделы")) {
                ForEach(tree.keys.sorted(),id:\.self) { key in
                    let ids = tree[key] ?? []
                    Toggle(key,isOn:Binding(get:{ ids.isSubset(of:session.selected) },set:{ on in
                        if on { session.selected.formUnion(ids) } else { session.selected.subtract(ids) }
                    }))
                }
            }
        }
        ForEach(document.types.keys.sorted(),id:\.self) { type in
            Section(document.types[type] ?? type) {
                Toggle(t("Импортировать"),isOn:Binding(get:{ session.maps[type] != nil },set:{ session.maps[type] = $0 ? document.defaults[type] : nil }))
                if let m = session.maps[type] {
                    let sample = document.samples[type] ?? []
                    Text(t("Карточек: %d",document.counts[type] ?? 0))
                    Text([m.word,m.meaning].compactMap { sample.indices.contains($0) ? sample[$0] : nil }.joined(separator:" — "))
                    Button(t("Поменять поля местами")) {
                        var changed = m; changed.word = m.meaning; changed.meaning = m.word; session.maps[type] = changed
                    }
                    field("Слово",type,m.word,excluded:m.meaning) { value, map in
                        map.word = value
                    }
                    field("Перевод",type,m.meaning,excluded:m.word) { value, map in
                        map.meaning = value
                    }
                    field("Пример",type,m.example,optional:true) { $1.example = $0 < 0 ? nil : $0 }
                    field("Перевод примера",type,m.exampleTranslation,optional:true) { $1.exampleTranslation = $0 < 0 ? nil : $0 }
                    field("Примечание",type,m.note,optional:true) { $1.note = $0 < 0 ? nil : $0 }
                }
            }
        }
    }
    private func field(_ title: String, _ type: String, _ index: Int?, optional: Bool = false, excluded: Int? = nil,
                       change: @escaping (Int,inout AnkiMapping) -> Void) -> some View {
        let fields = document.fields[type] ?? []
        let choices = (optional ? [-1] : []) + fields.indices.filter { $0 != excluded }
        return MenuChoice(title:t(title),options:choices.map { fields.indices.contains($0) ? fields[$0] : "—" },widths:fields,
                          selected:choices.firstIndex(of:index ?? -1),font:.body) { i in
            guard var map = session.maps[type] else { return }
            change(choices[i],&map); session.maps[type] = map
        }
    }
}

private struct DeckDocumentPicker: UIViewControllerRepresentable {
    let types: [UTType]
    let finish: (URL?) -> Void

    func makeCoordinator() -> PickedFile { PickedFile(finish) }
    func makeUIViewController(context: Context) -> UIDocumentPickerViewController {
        let picker = UIDocumentPickerViewController(forOpeningContentTypes:types)
        picker.delegate = context.coordinator
        picker.view.accessibilityIdentifier = "deckFilesPicker"
        return picker
    }
    func updateUIViewController(_ picker: UIDocumentPickerViewController, context: Context) {}
    static func dismantleUIViewController(_ picker: UIDocumentPickerViewController, coordinator: PickedFile) { picker.outliveItsSheet() }
}
