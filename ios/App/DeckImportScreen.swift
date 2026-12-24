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
            }.accessibilityIdentifier("importMail").traceDraft(text)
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

private extension View {
    // UI tests read the link in the accessibility value of its button: they never open a mail program.
    func traceDraft(_ text: String) -> some View {
        #if DEBUG
        let traced = ProcessInfo.processInfo.arguments.contains { $0.hasPrefix("-uitest") }
        return accessibilityValue(traced ? ImportMail.mailto(text).absoluteString : "")
        #else
        return self
        #endif
    }
}

struct DeckImportScreen: View {
    @StateObject private var session = DeckImportSession()
    @State private var studying = false
    @State private var savedStudy: DeckPublication?
    @State private var picker = false
    @State private var pickedDocument = false
    @State private var language: DeckLanguage?
    @State private var confirmWiktionary = false
    @State private var confirmLeaving = false
    @State private var leavingFor: String?
    let pending: DeckJob?
    @Environment(\.locale) private var locale
    let model: AppModel
    let router: Router
    // Told the deck to study in columns before the screen closes for it.
    let columns: (String) -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var phase

    var body: some View {
        NavigationStack {
            Form {
                if !session.message.isEmpty && !session.listing { Text(session.message).accessibilityIdentifier("importMessage") }
                if let mail = session.mail, !session.listing { ImportMailOffer(text:mail) }
                if session.counted {
                    Text(t("Мы узнаем об этом: номер колоды в каталоге и код ошибки уйдут с анонимной статистикой.")).accessibilityIdentifier("deadDeck")
                }
                if let page = session.changedPage {
                    Link(t("Страница колоды"),destination:page).accessibilityIdentifier("changedPage")
                }
                if let flag = session.flag {
                    Button(t("Сообщить о проблеме")) { session.openForm(flag) }.accessibilityIdentifier("flagFailed")
                }
                if studying { ProgressView() }
                else if session.busy && !session.asking {
                    if let deck = session.loading {
                        Text(deck.title).font(.headline)
                        Text(t("Загрузка колоды…"))
                    }
                    ProgressView()
                    if !session.previewCount.isEmpty { Text(t("Подготовка предпросмотра…") + " " + session.previewCount) }
                    if !session.saving { Button(t("Отмена")) { session.cancel() } }
                } else if session.awaitingRecovery {
                    Text(t("Незавершённый импорт"))
                    Button(t("Продолжить")) { session.recover() }.accessibilityIdentifier("resumeImport")
                    Button(t("Отмена")) { session.discard() }.accessibilityIdentifier("dropImport")
                } else if let review = session.review {
                    confirmation(review)
                } else {
                    if let id = session.savedList { columnsButton(id) }
                    if let savedStudy { Button(t("Продолжить")) { study(savedStudy) } }
                    if session.textFile { textOptions }
                    if let document = session.document {
                        DeckMappingForm(document:document, session:session).listRowBackground(model.palette.panel)
                        Button(t("Предпросмотр")) { session.work { try await session.preview() } }
                            .disabled(session.selected.isEmpty || session.maps.isEmpty)
                            .accessibilityIdentifier("previewImport")
                        Button(t("Отмена")) { session.discard() }
                    } else if session.listing {
                        listDraft
                    } else if let form = session.form {
                        CatalogueFormView(model:model,session:session,form:form)
                    } else if let browsing = session.browsing {
                        CatalogueView(model:model,session:session,browsing:browsing,pick:pick)
                    } else {
                        library
                    }
                }
            }
            .scrollContentBackground(.hidden)
            // On a small screen the button that goes on is below the edge, which may fall right
            // between two rows: the indicator tells that there is more.
            .scrollIndicatorsFlash(trigger:step)
            .background(model.palette.bg)
            .tint(model.palette.accent)
            .overlay(alignment:.bottom) { ImportToast(model:model) }
            .navigationTitle(t("Мои колоды"))
            .toolbar {
                ToolbarItem(placement:.cancellationAction) {
                    Button { if !session.back() { leave() } } label: { Image(systemName:"chevron.backward") }.accessibilityLabel(t("Назад")).accessibilityIdentifier("importBack").disabled(session.busy || studying)
                }
            }
        }
        .choiceHost()
        .environmentObject(model)
        .interactiveDismissDisabled(session.busy || session.draft.unsaved || studying || picker || language != nil)
        .onDisappear {
            // Saving and studying an import closes the screen over an unsaved list too.
            session.keepDraft()
            if !session.busy && !studying && !picker && language == nil { session.discard() }
        }
        .onChange(of:phase) { if phase != .active { session.keepDraft() } }
        .task {
            session.course = first ? [] : [model.deck.target, model.deck.native]
            session.site = model.dict.get
            session.telemetry = model.telemetry
            session.start(pending)
        }
        .modifier(ListAlerts(session:session,source:source,lang:model.deck.target,asking:$confirmWiktionary,leaving:$confirmLeaving,leave:close))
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
        .alert(t("Удалить колоду вместе с её прогрессом и избранным?"),isPresented:$session.confirmDelete) {
            Button(t("Отмена"),role:.cancel) {}
            Button(t("Удалить колоду"),role:.destructive) { session.edit(.delete,done:model.importedDecksChanged) }
        } message: { Text(impact) }
        .alert(t("Изменить языки"),isPresented:$session.confirmCorrection) {
            Button(t("Отмена"),role:.cancel) {}
            Button(t("Изменить")) { session.edit(.correct,done:model.importedDecksChanged) }
        } message: { Text(impact) }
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
    private var impact: String {
        guard let n = session.impact else { return "" }
        return t("Карточек: %d, звёзд: %d, с прогрессом: %d",n.cards,n.stars,n.studied)
    }
    private func leave(for family: String? = nil) {
        leavingFor = family
        if session.draft.unsaved { confirmLeaving = true } else { close() }
    }
    // Nothing to lose, or its loss is confirmed.
    private func close() {
        session.dropDraft()
        if let leavingFor { columns(leavingFor) }
        dismiss()
    }
    private func columnsButton(_ family: String) -> some View {
        Button(t("Учить столбиком")) { leave(for:family) }.accessibilityIdentifier("studyColumns")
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

    @ViewBuilder private var library: some View {
        if let family = session.editing {
            Section(family.name) {
                Text(impact)
                // The columns read the cards of the pair being learned.
                if !first && family.learned == model.deck.target && family.translation == model.deck.native { columnsButton(family.id) }
                titleField
                Button(t("Переименовать")) { session.edit(.rename,done:model.importedDecksChanged) }
                    .disabled(session.name.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty)
                languageButton(true)
                languageButton(false)
                Button(t("Изменить языки")) { session.confirm(.correct) }
                Button(t("Удалить колоду"),role:.destructive) { session.confirm(.delete) }
                Button(t("Назад")) { session.discard(); session.open(nil) }
            }
        }
        if let offer = session.offer {
            Button(t("Предложить эту колоду в каталог")) { session.openForm(offer) }.accessibilityIdentifier("offerThis")
        }
        if session.editing == nil && session.families.isEmpty { Section { Label(t("Выберите файл Anki (.apkg), CSV, TSV или TXT либо вставьте прямую HTTPS-ссылку на файл колоды."),systemImage:"rectangle.stack").accessibilityIdentifier("importIntroduction") } }
        Section(t(session.editing == nil ? "Импортировать" : "Обновить эту колоду")) {
            Button(t("Выбрать файл")) { pick(nil) }.accessibilityIdentifier("importFile")
            TextField(t("Ссылка HTTPS"),text:$session.link).keyboardType(.URL)
                .textInputAutocapitalization(.never).autocorrectionDisabled().accessibilityIdentifier("importURL")
            Button(t("Скачать и проверить")) { session.acquire(file:nil) }
                .disabled(session.link.isEmpty).accessibilityIdentifier("downloadImport")
        }
        if session.editing == nil {
            ForEach(session.families) { family in
                Button { session.discard(); session.open(family) } label: {
                    LabeledContent(family.name,value:family.learned + " → " + family.translation)
                }.accessibilityLabel(family.name + " · " + family.learned + " → " + family.translation)
                .accessibilityIdentifier("importFamily")
            }
            if session.job == nil && !first { Button(t("Создать список")) { session.openList(model.deck.pair) }.accessibilityIdentifier("makeList") }
            if session.job == nil {
                Section(t("Каталог колод")) {
                    Text(t("Готовые колоды Anki, которые сделали другие люди."))
                    Button(t("Открыть каталог")) { session.openCatalogue(model.deck.pair) }.accessibilityIdentifier("openCatalogue")
                }
            }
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
    private var source: Wiktionary.Source? { Wiktionary.source(model.deck.target,model.deck.native) }
    @ViewBuilder private var listDraft: some View {
        Group { listWords }.disabled(session.asking)
        // The lookup, the message and the save button stand together, below a long list.
        if let source { wiktionary(source) }
        Section {
            if !session.message.isEmpty { Text(session.message).accessibilityIdentifier("importMessage") }
            Button(t("Сохранить список")) { session.saveList(model.repo.words,deck:model.deck,done:model.importedDecksChanged) }.accessibilityIdentifier("saveList")
            Button(t("Мои колоды")) { session.listing = false }.accessibilityIdentifier("listBack")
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
        let deck = model.deck
        Section(t("Новый список")) {
            Text(verbatim:deck.target + " → " + deck.native)
            TextField(t("Название списка"),text:$session.draft.name).accessibilityIdentifier("listName")
        }
        Section(t("Слова")) {
            Text(t("По слову в строке или через запятую. Перевод можно дать после тире."))
            TextEditor(text:$session.draft.text).frame(minHeight:110)
                .textInputAutocapitalization(.never).autocorrectionDisabled()
                .accessibilityLabel(t("Слова")).accessibilityIdentifier("listWords")
            Button(t("Добавить слова")) { session.addWords(model.repo.words,lang:deck.target) }.accessibilityIdentifier("addListWords")
            Button(t("Добавить избранное")) {
                let repo = model.repo
                session.addFavourites(repo.words.filter { repo.inCategory($0,"M:fav") },lang:deck.target)
            }.accessibilityIdentifier("addListFavourites")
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
        let counts = session.previewCounts(r)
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
            Text(t("Новых: %d, изменено: %d, сохранено прежних: %d",counts.added,counts.changed,counts.retained))
            Text(t("Без изменений: %d",counts.unchanged))
            if r.comparison.direction == .reversed { Text(t("Обратное направление будет сохранено в новой колоде без прогресса.")) }
            if r.comparison.direction == .uncertain { Text(t("Поля изменились. Карточки будут сохранены в новой колоде без прогресса.")) }
        }
        Section {
            if session.needsSeparateFamily && r.comparison.direction == .same { Text(t("Выбранные разделы будут сохранены в новой колоде без прогресса.")) }
            titleField
            Text(detected(r.learned)); languageButton(true)
            Text(detected(r.translation)); languageButton(false)
            if let f = session.editing, !session.needsSeparateFamily,
               session.learned != f.learned || session.translation != f.translation { Text(impact) }
            Group {
                if !first { Button(t("Сохранить колоду")) { save(study:false) }.accessibilityIdentifier("saveImport") }
                Button(t("Сохранить и учить")) { save(study:true) }.accessibilityIdentifier("studyImport")
            }.disabled(r.count == 0 || session.learned.isEmpty || session.translation.isEmpty || session.name.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty)
            Button(t("Выбор полей")) { session.review = nil }
        }
    }
    private func save(study: Bool) {
        session.save { publication in
            savedStudy = nil
            if study {
                self.study(publication)
            } else { model.importedDecksChanged() }
        }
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

// What a word list asks before it sends words away and before it is lost.
private struct ListAlerts: ViewModifier {
    @ObservedObject var session: DeckImportSession
    let source: Wiktionary.Source?
    let lang: String
    @Binding var asking: Bool
    @Binding var leaving: Bool
    let leave: () -> Void

    func body(content: Content) -> some View {
        let missing = session.untranslated
        content
            .alert(source.map { t("Отправить эти слова на %s?",$0.host) } ?? "",isPresented:$asking,presenting:source) { source in
                Button(t("Отмена"),role:.cancel) {}
                Button(t("Отправить")) { session.findMissing(missing,lang:lang,in:source) }
            } message: { _ in Text(verbatim:missing.map(\.row.word).joined(separator:"\n")) }
            .alert(t("Список не сохранён. Закрыть и потерять его?"),isPresented:$leaving) {
                Button(t("Отмена"),role:.cancel) {}
                Button(t("Закрыть"),role:.destructive) { leave() }
            }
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

    final class Coordinator: NSObject, UIDocumentPickerDelegate {
        let finish: (URL?) -> Void
        init(_ finish: @escaping (URL?) -> Void) { self.finish = finish }
        func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) { finish(nil) }
        func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) { finish(urls.first) }
    }
    func makeCoordinator() -> Coordinator { Coordinator(finish) }
    func makeUIViewController(context: Context) -> UIDocumentPickerViewController {
        let picker = UIDocumentPickerViewController(forOpeningContentTypes:types)
        picker.delegate = context.coordinator
        picker.view.accessibilityIdentifier = "deckFilesPicker"
        return picker
    }
    func updateUIViewController(_ picker: UIDocumentPickerViewController, context: Context) {}
    // A process of the system draws the picker and goes on sending to it while it loads. A message
    // that comes as the picker is let go aborts the app: one closed early outlives its sheet.
    static func dismantleUIViewController(_ picker: UIDocumentPickerViewController, coordinator: Coordinator) {
        Task { @MainActor in
            try? await Task.sleep(for:.seconds(30))
            withExtendedLifetime(picker) {}
        }
    }
}
