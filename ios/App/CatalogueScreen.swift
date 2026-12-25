import SwiftUI
import ReciCore

// Tells over the sheet that a message went: the toast of the screens behind it is covered.
struct ImportToast: View {
    @ObservedObject var model: AppModel
    var body: some View {
        if let text = model.sentToast { SentToast(text:text).environmentObject(model).padding(.bottom,24) }
    }
}

// The catalogue of decks in «Мои колоды», rows of its form.
struct CatalogueView: View {
    let model: AppModel
    @ObservedObject var session: DeckImportSession
    let browsing: DeckImportSession.Browsing
    let pick: (CatalogueDeck?) -> Void
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        let listed = Catalogue.listed(browsing.decks,browsing.filter,names:byName)
        Section(t("Каталог колод")) {
            Text(t("Ещё больше колод есть на сайте AnkiWeb. Выберите там нужную, скачайте файл и откройте его здесь."))
            Link(t("Открыть AnkiWeb"),destination:Catalogue.ankiWeb).accessibilityIdentifier("ankiWeb").traceAddress(Catalogue.ankiWeb)
            Button(t("Выбрать скачанный файл")) { pick(nil) }.accessibilityIdentifier("ankiWebFile")
        }
        if !browsing.failed {
            Section {
                // Side by side, one under the other with the largest texts.
                let layout = textSize.isAccessibilitySize ? AnyLayout(VStackLayout(spacing:10)) : AnyLayout(HStackLayout(alignment:.top,spacing:8))
                layout {
                    filter(.learn,"Учу","filter:learn")
                    filter(.from,"Перевод на","filter:from")
                }
                .listRowInsets(EdgeInsets(top:10,leading:10,bottom:10,trailing:10))
                if listed.isEmpty { Text(t("Ничего не найдено")) }
            }
        }
        ForEach(listed) { deck in row(deck) }
        Section {
            Text(t("Знаете хорошую колоду или сделали свою? Расскажите нам."))
            Button(t("Предложить колоду")) { session.openForm(.offer(link:"",LanguagePair(learned:"",translation:""))) }.accessibilityIdentifier("offerDeck")
        }
    }

    private func filter(_ side: DeckSide, _ title: String, _ id: String) -> some View {
        let entries = Catalogue.languages(browsing.decks,side,browsing.filter,names:byName)
        return MenuColumn(title:t(title),options:entries.map { ($0.tag == Catalogue.anyLanguage ? t("любой") : name($0.tag)) + " (\($0.count))" },
                          selected:entries.firstIndex { $0.tag == side.of(browsing.filter) },font:.body,id:id) {
            session.browsing?.filter = side.put(browsing.filter,entries[$0].tag)
        }
    }

    private func name(_ tag: String) -> String { model.locale.localizedString(forIdentifier:tag) ?? tag }
    private func byName(_ a: String, _ b: String) -> ComparisonResult { name(a).compare(name(b),locale:model.locale) }

    private func row(_ deck: CatalogueDeck) -> some View {
        let about = deck.about[I18n.lang] ?? ""
        let size = deck.size.map { t("%s МБ",String(format:"%.1f",locale:model.locale,max(0.1,Double($0) / 1_048_576))) }
        let facts = [deck.kind.flatMap { Catalogue.kinds[$0] }.map { t($0) },deck.level,deck.cards.map { t("Карточек: %d",$0) },size].compactMap { $0 }
        return Section {
            VStack(alignment:.leading,spacing:4) {
                HStack(spacing:8) {
                    Text(deck.title).font(.headline).accessibilityIdentifier("deck:" + deck.id).frame(maxWidth:.infinity,alignment:.leading)
                    if let url = URL(string:deck.page) {
                        Link(destination:url) { icon("arrow.up.right.square") }.buttonStyle(.borderless)
                            .accessibilityLabel(t("Страница колоды")).accessibilityIdentifier("deckPage:" + deck.id).traceAddress(url)
                    }
                }
                Text(name(deck.learn) + " → " + name(deck.from)).font(.footnote)
                Text(I18n.lang == "sr" && I18n.latin ? Translit.textToLatin(about) : about)
                if !facts.isEmpty { Text(facts.joined(separator:" · ")).font(.footnote) }
                Text(t("Автор: %s",deck.author) + " · " + t("Лицензия: %s",deck.licence ?? t("не указана"))).font(.footnote)
                if browsing.origins.contains(deck.source) {
                    Text(t("Эта колода уже есть в «Моих колодах»")).font(.footnote).accessibilityIdentifier("deckAdded:" + deck.id)
                }
            }
            if deck.file == nil {
                Text(t("Откройте страницу колоды, скачайте с неё файл и выберите его здесь."))
                if let url = URL(string:deck.page) { Link(t("Открыть страницу колоды"),destination:url) }
            }
            HStack(spacing:8) {
                if deck.file != nil { main("Скачать и добавить","deckGet:" + deck.id) { session.acquire(file:nil,deck:deck) } }
                else { main("Выбрать скачанный файл","deckFile:" + deck.id) { pick(deck) } }
                Button { session.openForm(.flag(deck,problem:nil)) } label: { icon("flag") }.buttonStyle(.borderless)
                    .accessibilityLabel(t("Сообщить о проблеме")).accessibilityIdentifier("deckFlag:" + deck.id)
            }
        }
    }
    // Two buttons of one row of a form: borderless, or a tap anywhere in the row would press both.
    private func main(_ title: String, _ id: String, _ action: @escaping () -> Void) -> some View {
        Button(action:action) {
            Text(t(title)).multilineTextAlignment(.leading).frame(maxWidth:.infinity,minHeight:44,alignment:.leading).contentShape(Rectangle())
        }.buttonStyle(.borderless).accessibilityIdentifier(id)
    }
    private func icon(_ name: String) -> some View {
        Image(systemName:name).font(.ui(18)).foregroundStyle(model.palette.faint).frame(width:44,height:44).contentShape(Rectangle())
    }
}

// The forms of the two messages: a problem with a deck and a deck for the catalogue.
struct CatalogueFormView: View {
    let model: AppModel
    @ObservedObject var session: DeckImportSession
    let form: CatalogueForm
    @State private var problem: String?
    @State private var link: String
    @State private var learned: String
    @State private var translation: String
    @State private var comment = ""
    @State private var email: String
    @State private var error = ""
    // What a language is called that the list lacks.
    @State private var otherLearned = ""
    @State private var otherTranslation = ""

    init(model: AppModel, session: DeckImportSession, form: CatalogueForm) {
        self.model = model
        self.session = session
        self.form = form
        _email = State(initialValue:model.telemetry.state.email)
        var pair = LanguagePair(learned:"",translation:""), address = "", chosen: String?
        switch form {
        case .flag(_,let problem): chosen = problem
        case .offer(let from,let languages): address = from; pair = languages
        }
        _problem = State(initialValue:chosen)
        _link = State(initialValue:MessageLimit.fit(old:"",new:address,limit:Catalogue.longest))
        _learned = State(initialValue:pair.learned)
        _translation = State(initialValue:pair.translation)
    }

    var body: some View {
        switch form {
        case .flag(let deck,_):
            Section(t("Проблема с колодой")) { Text(deck.title) }
            Section(t("Что не так?")) {
                ForEach(Catalogue.problems,id:\.0) { item in
                    Button { problem = item.0 } label: {
                        HStack {
                            Text(t(item.1))
                            Spacer()
                            if problem == item.0 { Image(systemName:"checkmark") }
                        }.contentShape(Rectangle())
                    }
                    .accessibilityLabel(t(item.1))
                    .accessibilityIdentifier("problem:" + item.0)
                    .accessibilityAddTraits(problem == item.0 ? .isSelected : [])
                }
            }
            rest("Подробнее, если нужно",goes:"название и ссылка колоды, версия приложения, устройство и настройки")
        case .offer:
            Section(t("Предложить колоду")) {
                Text(t("Предложить можно колоду для любого языка, даже если его нет в приложении."))
                Text(t("Нужна ссылка на страницу или файл колоды в интернете. Перед тем как добавить её в каталог, мы проверим колоду и лицензию."))
                TextField(t("Ссылка HTTPS"),text:$link).keyboardType(.URL)
                    .textInputAutocapitalization(.never).autocorrectionDisabled().accessibilityIdentifier("offerLink")
                    .onChange(of:link) { old,now in link = MessageLimit.fit(old:old,new:now,limit:Catalogue.longest) }
                LanguageRow(languages:session.languages,pair:LanguagePair(learned:learned,translation:translation),other:true,ids:("offerLearned","offerTranslation")) { side,tag in
                    error = ""
                    if side == .learn { learned = tag } else { translation = tag }
                }
                .listRowInsets(EdgeInsets(top:10,leading:10,bottom:10,trailing:10))
                if learned == DeckLanguages.other { otherField("Учу",$otherLearned,"offerOtherLearned") }
                if translation == DeckLanguages.other { otherField("Перевод на",$otherTranslation,"offerOtherTranslation") }
            }
            rest("Коротко о колоде",goes:"ссылка и языки колоды, версия приложения, устройство и настройки")
        }
    }

    private func otherField(_ title: String, _ text: Binding<String>, _ id: String) -> some View {
        TextField(t("%s: какой язык?",t(title)),text:text).accessibilityIdentifier(id)
            .onChange(of:text.wrappedValue) { old,now in text.wrappedValue = MessageLimit.fit(old:old,new:now,limit:Catalogue.longestLanguage) }
    }

    @ViewBuilder private func rest(_ label: String, goes: String) -> some View {
        Section {
            TextField(t(label),text:$comment,axis:.vertical).lineLimit(3...8).accessibilityIdentifier("catalogueComment")
                .onChange(of:comment) { old,now in comment = MessageLimit.fit(old:old,new:now,limit:Catalogue.longest) }
            TextField(t("Почта для ответа, если нужен ответ"),text:$email).keyboardType(.emailAddress)
                .textInputAutocapitalization(.never).autocorrectionDisabled().accessibilityIdentifier("catalogueEmail")
            Text(t("Вместе с сообщением уйдёт: %s.",t(goes))).font(.footnote)
        }
        Section {
            if !error.isEmpty { Text(error).foregroundStyle(markDontKnow).accessibilityIdentifier("catalogueError") }
            Button(t("Отправить")) { send() }.accessibilityIdentifier("catalogueSend")
        }
    }

    private func send() {
        let text: String, mail = email.trimmingCharacters(in:.whitespacesAndNewlines)
        switch form {
        case .flag(let deck,_):
            guard let problem else { error = t("Выберите, что не так"); return }
            text = Catalogue.flagText(deck,problem,comment)
        case .offer:
            guard let address = try? DeckJob.address(link).absoluteString else { error = DeckImportSession.error(IntakeFailure.invalidURL); return }
            func named(_ tag: String, _ typed: String) -> String { tag == DeckLanguages.other ? Catalogue.languageText(typed) : tag }
            let learn = named(learned,otherLearned), from = named(translation,otherTranslation)
            let missing = [learn.isEmpty ? t("Учу") : nil,from.isEmpty ? t("Перевод на") : nil].compactMap { $0 }
            guard missing.isEmpty else { error = t("Не указан язык: %s",missing.joined(separator:", ")); return }
            text = Catalogue.offerText(address,learn:learn,from:from,comment)
        }
        guard mail.isEmpty || Telemetry.isEmail(mail) else { error = t("Проверьте адрес почты"); return }
        model.sendFeedback(kind:"app",text:text,card:nil,email:mail)
        session.openForm(nil)
    }
}
