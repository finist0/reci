import SwiftUI
import ReciCore

// The views of «Мои колоды» that show one's own decks: all of them, a deck from a file and an open one
// with its words. The counterpart of decksView and deckView in web/v225/import-screen.js.

// A question over the screen: what is lost or removed by `act`, which a yes begins.
struct Question {
    let text: String
    var more = ""
    let yes: String
    let act: () -> Void
}

// Places as high as the one that needs the most, one under the other.
private struct EqualHeights: Layout {
    let spacing: CGFloat

    private func height(_ views: Subviews, _ width: CGFloat?) -> CGFloat {
        views.map { $0.sizeThatFits(ProposedViewSize(width:width,height:nil)).height }.max() ?? 0
    }
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? subviews.map { $0.sizeThatFits(.unspecified).width }.max() ?? 0
        let gaps = spacing * CGFloat(max(0,subviews.count - 1))
        return CGSize(width:width,height:height(subviews,width) * CGFloat(subviews.count) + gaps)
    }
    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let each = height(subviews,bounds.width)
        for (i,view) in subviews.enumerated() {
            view.place(at:CGPoint(x:bounds.minX,y:bounds.minY + CGFloat(i) * (each + spacing)),
                       proposal:ProposedViewSize(width:bounds.width,height:each))
        }
    }
}

private struct OpensArrow: View {
    let palette: Palette
    var body: some View {
        Image(systemName:"chevron.right").font(.ui(14)).foregroundStyle(palette.faint).accessibilityHidden(true)
    }
}

struct DecksView: View {
    let model: AppModel
    @ObservedObject var session: DeckImportSession
    // The first start has no pair to make a list in.
    let first: Bool

    var body: some View {
        let p = model.palette
        Section {
            if !session.loaded { Button(t("Повторить")) { session.reload() }.accessibilityIdentifier("reloadDecks") }
            else if session.families.isEmpty { Text(t("Своих колод и списков пока нет.")).accessibilityIdentifier("noDecks") }
            ForEach(session.families) { family in
                let about = session.pairText(LanguagePair(learned:family.learned,translation:family.translation)) + " · " +
                    t("Карточек: %d",session.sizes[family.id] ?? 0)
                Button { session.open(family) } label: {
                    HStack(spacing:8) {
                        VStack(alignment:.leading,spacing:2) {
                            Text(verbatim:family.name).font(.headline.bold()).foregroundStyle(p.text)
                            Text(verbatim:about).font(.footnote).foregroundStyle(p.secondary)
                        }.frame(maxWidth:.infinity,alignment:.leading)
                        OpensArrow(palette:p)
                    }.contentShape(Rectangle())
                }
                .accessibilityLabel(family.name + ", " + about)
                .accessibilityIdentifier("importFamily")
            }
        }.listRowBackground(p.panel)
        if let left = session.unfinished {
            Section {
                VStack(alignment:.leading,spacing:4) {
                    Text(t("Незавершённый импорт")).font(.headline)
                    if let name = left.origin ?? left.link { Text(verbatim:name).font(.footnote).foregroundStyle(p.secondary) }
                }
                Button(t("Продолжить")) { session.recover() }.accessibilityIdentifier("resumeImport")
                Button(t("Отмена")) { session.dropUnfinished() }.accessibilityIdentifier("dropImport")
            }.listRowBackground(p.panel)
        }
        Section {
            EqualHeights(spacing:8) {
                if !first { plate("plus","Создать новый список","makeList") { session.openList(model.deck.pair) } }
                plate("folder","Загрузить колоду из файла","fromFile") { session.openFile() }
                plate("book","Выбрать колоду из готового каталога","openCatalogue") { session.openCatalogue() }
            }
            .listRowInsets(EdgeInsets())
            .listRowSeparator(.hidden)
        }.listRowBackground(Color.clear)
    }

    private func plate(_ icon: String, _ title: String, _ id: String, _ open: @escaping () -> Void) -> some View {
        let p = model.palette
        return Button(action:open) {
            HStack(spacing:14) {
                Image(systemName:icon).font(.title3).foregroundStyle(p.accent).frame(minWidth:28).accessibilityHidden(true)
                Text(t(title)).font(.body.weight(.semibold)).foregroundStyle(p.text).multilineTextAlignment(.leading)
                    .fixedSize(horizontal:false,vertical:true).frame(maxWidth:.infinity,alignment:.leading)
                OpensArrow(palette:p)
            }
            .padding(.horizontal,16).padding(.vertical,12)
            .frame(maxWidth:.infinity,minHeight:64,maxHeight:.infinity)
            .background(RoundedRectangle(cornerRadius:12).fill(p.panel))
            .contentShape(Rectangle())
        }
        // Each takes its own taps in the one row of the form.
        .buttonStyle(.plain)
        .accessibilityIdentifier(id)
    }
}

struct FileView: View {
    let model: AppModel
    @ObservedObject var session: DeckImportSession
    let pick: (CatalogueDeck?) -> Void

    var body: some View {
        Section(t("Колода из файла")) {
            Text(t("Выберите файл Anki (.apkg), CSV, TSV или TXT либо вставьте прямую HTTPS-ссылку на файл колоды.")).accessibilityIdentifier("importIntroduction")
            Button(t("Выбрать файл")) { pick(nil) }.accessibilityIdentifier("importFile")
            TextField(t("Ссылка HTTPS"),text:$session.link).keyboardType(.URL)
                .textInputAutocapitalization(.never).autocorrectionDisabled().accessibilityIdentifier("importURL")
            Button(t("Скачать и проверить")) { session.acquire(file:nil) }
                .disabled(session.link.isEmpty).accessibilityIdentifier("downloadImport")
        }.listRowBackground(model.palette.panel)
    }
}

// An open deck or list: its name, languages and words, each changed in its place.
struct DeckView: View {
    let model: AppModel
    @ObservedObject var session: DeckImportSession
    let deck: OpenDeck
    let first: Bool
    // Under another view. Hiding the form itself from VoiceOver leaves its rows to it.
    let hidden: Bool
    let ask: (Question) -> Void
    let columns: (String) -> Void

    var body: some View {
        let p = model.palette, words = Array(session.found.prefix(session.shown))
        ScrollViewReader { page in
            Form {
                Group {
                    Section { about }.listRowBackground(p.panel)
                    Section {
                        heading
                        if deck.words.count > DeckImportSession.portion {
                            TextField(t("Найти слово"),text:$session.query).textInputAutocapitalization(.never).autocorrectionDisabled()
                                .submitLabel(.done).accessibilityIdentifier("findWord")
                        }
                        if words.isEmpty { Text(t("Ничего не найдено")).accessibilityIdentifier("noWords") }
                        ForEach(words) { word in
                            if session.edit?.id == word.id { WordEditor(palette:p,session:session,ask:ask) } else { row(word) }
                        }
                        let more = session.found.count - words.count
                        if more > 0 {
                            Button(t("Показать ещё: %d",min(more,DeckImportSession.portion))) { session.showMore() }.accessibilityIdentifier("moreWords")
                        }
                    }.listRowBackground(p.panel)
                    Section {
                        if let offer = deck.offer {
                            Button(t("Предложить эту колоду в каталог")) { session.openForm(offer) }.accessibilityIdentifier("offerThis")
                        }
                        Button(action:askDeletion) { Text(t("Удалить колоду")).foregroundStyle(p.secondary) }.accessibilityIdentifier("deleteDeck")
                    }.listRowBackground(p.panel)
                }.accessibilityHidden(hidden)
            }
            // It is higher than the row it opened from, which may stand at the edge of the screen.
            .onChange(of:session.edit?.id) { _,id in
                guard let id else { return }
                DispatchQueue.main.async { withAnimation { page.scrollTo(id) } }
            }
        }
    }

    @ViewBuilder private var about: some View {
        DeckName(palette:model.palette,session:session,name:deck.family.name)
        LanguageRow(languages:session.languages,pair:deck.pair,ids:("learnedLanguage","translationLanguage")) { session.setLanguage($0,$1) }
            .listRowInsets(EdgeInsets(top:10,leading:10,bottom:10,trailing:10))
        Text(counts(deck.impact)).font(.footnote).foregroundStyle(model.palette.secondary).accessibilityIdentifier("deckCounts")
        // The columns read the cards of the pair being learned.
        if !first && deck.pair == model.deck.pair {
            Button(t("Учить столбиком")) { columns(deck.family.id) }.accessibilityIdentifier("studyColumns")
        }
    }

    // The button goes under a heading that leaves it no room.
    private var heading: some View {
        let title = Text(t("Слова")).font(.headline).accessibilityAddTraits(.isHeader)
        let add = Button(t("Добавить слова")) { session.openList(model.deck.pair) }.buttonStyle(.borderless).accessibilityIdentifier("addToDeck")
        return ViewThatFits(in:.horizontal) {
            HStack(spacing:12) { title; Spacer(minLength:0); add }
            VStack(alignment:.leading,spacing:8) { title; add }
        }
    }

    private func row(_ word: DeckWord) -> some View {
        Button {
            if session.unsaved {
                ask(Question(text:t("Исправление не сохранено. Закрыть без него?"),yes:t("Закрыть")) { session.openWord(word) })
            } else { session.openWord(word) }
        } label: {
            VStack(alignment:.leading,spacing:2) {
                Text(verbatim:word.word).font(.body.weight(.semibold)).foregroundStyle(model.palette.text)
                Text(verbatim:word.line).font(.subheadline).foregroundStyle(model.palette.secondary)
            }.frame(maxWidth:.infinity,alignment:.leading).contentShape(Rectangle())
        }
        .accessibilityLabel(word.word + ", " + word.line)
        .accessibilityHint(t("Изменить"))
        .accessibilityIdentifier("word:" + word.word)
    }

    private func counts(_ n: DeckImpact) -> String { t("Карточек: %d, звёзд: %d, с прогрессом: %d",n.cards,n.stars,n.studied) }
    private func askDeletion() {
        session.askDeletion { now in
            ask(Question(text:t("Удалить колоду вместе с её прогрессом и избранным?"),more:counts(now),yes:t("Удалить колоду")) { session.delete(now) })
        }
    }
}

// The name of a deck with a pencil at its first line, or the field it is renamed in.
private struct DeckName: View {
    let palette: Palette
    @ObservedObject var session: DeckImportSession
    let name: String
    @FocusState private var typing: Bool
    // Half the height of a capital letter of the name, where the middle of the icon goes.
    @ScaledMetric(relativeTo:.title2) private var middle = 8.0

    var body: some View {
        if session.newName != nil {
            HStack(spacing:8) {
                TextField(t("Название колоды"),text:Binding(get:{ session.newName ?? "" },set:{ text in
                    guard let old = session.newName else { return }
                    session.newName = MessageLimit.fit(old:old,new:text,limit:256)
                }))
                .font(.title2.bold()).submitLabel(.done).focused($typing).onSubmit { session.saveName() }
                .accessibilityIdentifier("deckName")
                icon("checkmark","Сохранить","saveName") { session.saveName() }
            }
            .onAppear { typing = true }
        } else {
            HStack(alignment:.firstTextBaseline,spacing:8) {
                Text(verbatim:name).font(.title2.bold()).foregroundStyle(palette.word)
                    .fixedSize(horizontal:false,vertical:true).frame(maxWidth:.infinity,alignment:.leading)
                    .accessibilityAddTraits(.isHeader).accessibilityIdentifier("deckTitle")
                icon("pencil","Переименовать","renameDeck") { session.rename() }
                    .alignmentGuide(.firstTextBaseline) { $0[VerticalAlignment.center] + middle }
            }
        }
    }

    private func icon(_ image: String, _ label: String, _ id: String, _ act: @escaping () -> Void) -> some View {
        Button(action:act) {
            Image(systemName:image).font(.title3.weight(.semibold)).foregroundStyle(palette.link).frame(width:44,height:44).contentShape(Rectangle())
        }
        .buttonStyle(.borderless)
        .accessibilityLabel(t(label))
        .accessibilityIdentifier(id)
    }
}

private struct WordEditor: View {
    let palette: Palette
    @ObservedObject var session: DeckImportSession
    let ask: (Question) -> Void

    var body: some View {
        VStack(alignment:.leading,spacing:8) {
            field("Слово","editWord",text(\.word)).submitLabel(.done).onSubmit { session.saveWord() }
            field("Перевод","editMeaning",text(\.meaning),axis:.vertical).lineLimit(1...6)
            ViewThatFits(in:.horizontal) {
                HStack(spacing:20) { buttons }
                VStack(alignment:.leading,spacing:4) { buttons }
            }
        }
        .buttonStyle(.borderless)
        .padding(.vertical,4)
    }

    private func text(_ path: WritableKeyPath<WordEdit,String>) -> Binding<String> {
        Binding(get:{ session.edit?[keyPath:path] ?? "" },set:{ session.edit?[keyPath:path] = $0 })
    }
    private func field(_ title: String, _ id: String, _ text: Binding<String>, axis: Axis = .horizontal) -> some View {
        VStack(alignment:.leading,spacing:4) {
            Text(t(title)).font(.footnote).foregroundStyle(palette.secondary).accessibilityHidden(true)
            TextField(t(title),text:text,axis:axis).textInputAutocapitalization(.never).autocorrectionDisabled()
                .foregroundStyle(palette.text).accessibilityLabel(t(title)).accessibilityIdentifier(id)
                .padding(10)
                .background(RoundedRectangle(cornerRadius:10).fill(palette.card))
                .overlay(RoundedRectangle(cornerRadius:10).strokeBorder(palette.faint))
        }
    }
    @ViewBuilder private var buttons: some View {
        button("Сохранить","saveWord") { session.saveWord() }
        button("Отмена","cancelWord") { session.edit = nil }
        button("Убрать","removeWord") {
            session.askRemoval { word,begun in
                ask(Question(text:t("Убрать «%s» из колоды?",word.word),more:begun ? t("Прогресс и звезда этого слова пропадут.") : "",yes:t("Убрать")) { session.removeWord() })
            }
        }
    }
    private func button(_ title: String, _ id: String, _ act: @escaping () -> Void) -> some View {
        Button(action:act) { Text(t(title)).fixedSize().frame(minHeight:44) }.accessibilityIdentifier(id)
    }
}
