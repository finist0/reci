import ImageIO
import PhotosUI
import ReciCore
import SwiftUI
import UIKit

struct StatsNotice: View {
    @EnvironmentObject var model: AppModel
    var body: some View {
        let p = model.palette
        HStack {
            Text(t("Приложение раз в день отправляет анонимную статистику: сколько карточек показано, какие ") +
                 t("разделы и настройки выбраны. Отключить: Настройки → «Анонимная статистика»."))
                .font(.ui(14)).foregroundStyle(p.text)
                .accessibilityIdentifier("statsNotice")
            Button("✕") { model.closeNotice() }.foregroundStyle(p.secondary).frame(width: 40, height: 40)
                .accessibilityLabel(t("Понятно")).accessibilityIdentifier("closeNotice")
        }
        .padding(12)
        .background(RoundedRectangle(cornerRadius: 14).fill(p.highlight))
        .padding(.horizontal, 14)
        .onAppear { model.noticeShown() }
    }
}

// Opens "Куда пойти учиться?"; sits next to the flag at the bottom of a card.
struct SchoolsButton: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    var body: some View {
        Button { router.go(.schools) } label: {
            Image(systemName: "studentdesk").font(.ui(18)).foregroundStyle(model.palette.faint).frame(width: 40, height: 40)
        }
        .accessibilityLabel(t("Куда пойти учиться"))
    }
}

// A place for Serbian language schools to tell about themselves; empty for now.
struct SchoolsScreen: View {
    @EnvironmentObject var model: AppModel
    var body: some View {
        VStack(spacing: 0) {
            Header(title: t("Куда пойти учиться?"))
            Text(t("Здесь могла быть реклама вашей школы сербского языка"))
                .font(.ui(17)).foregroundStyle(model.palette.secondary).multilineTextAlignment(.center)
                .padding(32).frame(maxWidth: .infinity, maxHeight: .infinity)
                .accessibilityIdentifier("schoolsEmpty")
        }
        .background(model.palette.bg.ignoresSafeArea())
    }
}

struct FlagButton: View {
    @EnvironmentObject var model: AppModel
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Image(systemName: "flag").font(.ui(18)).foregroundStyle(model.palette.faint).frame(width: 40, height: 40)
        }
        .accessibilityLabel(t("Сообщить об ошибке"))
        .accessibilityIdentifier("report")
    }
}

struct SentToast: View {
    @EnvironmentObject var model: AppModel
    let text: String
    var body: some View {
        Label(text, systemImage: "checkmark")
            .font(.ui(14, .semibold)).foregroundStyle(.white)
            .padding(.horizontal, 16).padding(.vertical, 9)
            .background(Capsule().fill(model.palette.known))
            // One element read as its text; left alone, VoiceOver and UI tests get the icon's name.
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(text)
            .accessibilityIdentifier("sentToast")
    }
}

private var wordProblems: [(String, String)] {
    [("translation", t("Перевод")), ("stress", t("Ударение")), ("example", t("Пример")), ("forms", t("Род или формы")), ("other", t("Другое"))]
}
private var articleProblems: [(String, String)] { [("text", t("Ошибка в тексте")), ("other", t("Другое"))] }

// The layout of the forms below: a title, the fields, Cancel and Send.
private struct FormFrame<Content: View>: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    let title: String
    let sendTitle: String
    let canSend: Bool
    let onSend: () -> Bool
    @ViewBuilder let content: Content

    var body: some View {
        let p = model.palette
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) { content }.padding(20)
            }
            .background(p.card.ignoresSafeArea())
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(t("Отмена")) { dismiss() }.accessibilityIdentifier("cancel") }
                ToolbarItem(placement: .confirmationAction) {
                    Button(sendTitle) { if onSend() { dismiss() } }.disabled(!canSend).accessibilityIdentifier("send")
                }
            }
        }
        .tint(p.accent)
    }
}

private struct Field: View {
    @EnvironmentObject var model: AppModel
    let placeholder: String
    @Binding var text: String
    var lines = 1
    var email = false
    // The server takes no longer text, counted in UTF-16 units as on the web and Android: an emoji
    // is two of them.
    var limit = 4000
    // What goes on the line of the count, given the count to put on it.
    var below: ((AnyView) -> AnyView)?

    var body: some View {
        if lines > 1 {
            // A message tells how much of the server's limit it has used.
            // Verbatim: a localized number would read "2 000" in Russian, unlike Android and the web.
            let count = AnyView(Text(verbatim: "\(text.utf16.count) / \(limit)").font(.ui(12)).foregroundStyle(model.palette.faint)
                .accessibilityIdentifier("count"))
            VStack(alignment: .trailing, spacing: 4) {
                field
                if let below { below(count) } else { count }
            }
        } else {
            field
        }
    }

    private var field: some View {
        let p = model.palette
        return Group {
            if lines > 1 {
                TextField(placeholder, text: $text, axis: .vertical).lineLimit(lines...lines + 6)
            } else {
                TextField(placeholder, text: $text)
            }
        }
            .keyboardType(email ? .emailAddress : .default)
            .textInputAutocapitalization(email ? .never : .sentences)
            .autocorrectionDisabled(email)
            .padding(12)
            .background(RoundedRectangle(cornerRadius: 12).fill(p.bg))
            .overlay(RoundedRectangle(cornerRadius: 12).stroke(p.divider))
            .accessibilityIdentifier(email ? "email" : "message")
            .onChange(of: text) { old, now in
                if now.utf16.count > limit { text = MessageLimit.fit(old: old, new: now, limit: limit) }
            }
    }
}

// A picture to send along, such as a screenshot, from the system photo picker, which needs no
// permission. It is kept as the JPEG that will go out, so its size is what the message carries.
// A photo of a modern camera takes a while to decode: that happens off the main actor, scaled
// while it is decoded, and sending waits for it.
// The picture is seldom needed, so it takes no line of its own until there is one: its icon sits on
// the line of the message's count.
private struct PictureField: View {
    @EnvironmentObject var model: AppModel
    @Binding var picture: Picture?
    @Binding var busy: Bool
    let count: AnyView
    @State private var item: PhotosPickerItem?
    @State private var thumb: UIImage?
    @State private var size = 0
    @State private var failed = false

    // UI tests cannot drive the photo picker: a made-up picture stands for the one picked.
    private let fake = ProcessInfo.processInfo.arguments.contains("-uitest-picture")

    var body: some View {
        let p = model.palette
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                if busy {
                    Text(t("Готовлю картинку…")).font(.ui(14)).foregroundStyle(p.secondary).accessibilityIdentifier("preparing")
                } else if picture == nil || thumb == nil {
                    Group {
                        if fake {
                            Button { take { Self.noise() } } label: { icon }
                        } else {
                            PhotosPicker(selection: $item, matching: .images) { icon }
                        }
                    }
                    .accessibilityLabel(t("Приложить картинку")).accessibilityIdentifier("attach")
                }
                Spacer()
                count
            }
            .frame(minHeight: 44)
            if !busy, picture != nil, let thumb {
                HStack(spacing: 12) {
                    Image(uiImage: thumb).resizable().scaledToFill().frame(width: 56, height: 56)
                        .clipShape(RoundedRectangle(cornerRadius: 8))
                        .accessibilityLabel(t("Картинка")).accessibilityIdentifier("picture")
                    Text(t("%d КБ", (size + 1023) / 1024)).font(.ui(14)).foregroundStyle(p.secondary)
                    Spacer()
                    Button(t("Убрать")) { picture = nil }
                        .accessibilityLabel(t("Убрать картинку")).accessibilityIdentifier("unattach")
                }
                Text(t("Картинка уйдёт только разработчику, на почту.")).font(.ui(12)).foregroundStyle(p.secondary)
            }
            if failed { Text(t("Эту картинку не удалось открыть")).font(.ui(14)).foregroundStyle(markDontKnow) }
        }
        .onChange(of: item) { _, now in
            guard let now else { return }
            item = nil
            take { try? await now.loadTransferable(type: Data.self) }
        }
    }

    private var icon: some View {
        Image(systemName: "photo.badge.plus").font(.system(size: 22)).foregroundStyle(model.palette.accent)
            .frame(width: 44, height: 44, alignment: .leading)
            .contentShape(Rectangle())
    }

    private func take(_ load: @escaping @Sendable () async -> Data?) {
        busy = true
        failed = false
        Task {
            let made = await Task.detached { await load().flatMap { Self.jpeg($0) } }.value
            if let made, let small = Self.scaled(made, 168).flatMap(UIImage.init(data:)) {
                picture = Picture(jpeg: made)
                size = made.count
                thumb = small
            } else {
                failed = true
            }
            busy = false
        }
    }

    // The picture at most `side` pixels on its longer side, turned as the camera meant, as a JPEG
    // of the given quality.
    nonisolated private static func scaled(_ data: Data, _ side: Int, quality: CGFloat = 0.85) -> Data? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil) else { return nil }
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: side,
        ]
        guard let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        return UIImage(cgImage: image).jpegData(compressionQuality: quality)
    }

    // The JPEG to send: Picture.maxSide on its longer side, under Picture.maxBytes, the quality
    // lowered when it has to; nil when even the lowest does not fit.
    nonisolated static func jpeg(_ data: Data) -> Data? {
        for q in [0.85, 0.7, 0.55, 0.4] {
            if let out = scaled(data, Picture.maxSide, quality: q), out.count <= Picture.maxBytes { return out }
        }
        return nil
    }

    // A screenshot-sized picture of noise, the worst case for JPEG.
    nonisolated private static func noise() -> Data? {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: CGSize(width: 1290, height: 2796), format: format).pngData { c in
            var g = SystemRandomNumberGenerator()
            for y in stride(from: 0, to: 2796, by: 4) {
                for x in stride(from: 0, to: 1290, by: 4) {
                    UIColor(red: .random(in: 0...1, using: &g), green: .random(in: 0...1, using: &g),
                            blue: .random(in: 0...1, using: &g), alpha: 1).setFill()
                    c.fill(CGRect(x: x, y: y, width: 4, height: 4))
                }
            }
        }
    }
}

struct ReportSheet: View {
    @EnvironmentObject var model: AppModel
    let w: Word
    // The deck of a card of another deck only looked at; the deck learned's otherwise.
    var deck: String?
    @State private var problem: String?
    @State private var text = ""
    @State private var email = ""
    @State private var picture: Picture?
    @State private var preparing = false
    @State private var error = ""
    @State private var started = false

    var body: some View {
        let p = model.palette
        FormFrame(title: t("Что не так?"), sendTitle: t("Отправить"), canSend: problem != nil && !preparing, onSend: send) {
            Text(w.pos == "note" ? model.prefs.native(w.cyr) : model.prefs.primary(w.cyr)).foregroundStyle(p.secondary)
            FlowLayout(spacing: 8) {
                ForEach(w.isArticle ? articleProblems : wordProblems, id: \.0) { k, title in
                    Button { problem = k } label: {
                        Text(title).font(.ui(14, .medium)).foregroundStyle(problem == k ? .white : p.text)
                            .padding(.horizontal, 14).padding(.vertical, 8)
                            .background(Capsule().fill(problem == k ? p.accent : p.card))
                            .overlay(Capsule().stroke(problem == k ? p.accent : p.divider))
                    }
                    .accessibilityIdentifier("problem:\(k)")
                    .accessibilityAddTraits(problem == k ? .isSelected : [])
                }
            }
            Field(placeholder: t("Что именно не так"), text: $text, lines: 4, limit: 2000) {
                AnyView(PictureField(picture: $picture, busy: $preparing, count: $0))
            }
            Field(placeholder: t("Почта для ответа, если нужен ответ"), text: $email, email: true)
            if !error.isEmpty { Text(error).foregroundStyle(markDontKnow).font(.ui(14)) }
        }
        .onAppear {
            if !started {
                started = true
                email = model.telemetry.state.email
            }
        }
    }

    private func send() -> Bool {
        let body = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let mail = email.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let problem else { return false }
        if body.isEmpty {
            error = t("Напишите, что не так")
            return false
        }
        if !mail.isEmpty && !Telemetry.isEmail(mail) {
            error = t("Проверьте адрес почты")
            return false
        }
        let card = CardInfo(key: String(w.key.prefix(120)), word: String(Translit.plain(w.cyr).prefix(120)), problem: problem,
                            latin: model.prefs.latinFirst, stress: model.prefs.accentMode,
                            deck: deck ?? model.prefs.deckId)
        model.sendFeedback(kind: "card", text: body, card: card, email: mail, image: picture)
        return true
    }
}

struct WriteSheet: View {
    @EnvironmentObject var model: AppModel
    @State private var text = ""
    @State private var email = ""
    @State private var picture: Picture?
    @State private var preparing = false
    @State private var error = ""
    @State private var started = false

    var body: some View {
        FormFrame(title: t("Сообщение"), sendTitle: t("Отправить"), canSend: !preparing, onSend: send) {
            Text(t("Идея, ошибка, вопрос — что угодно.")).foregroundStyle(model.palette.secondary)
            Field(placeholder: t("Сообщение"), text: $text, lines: 6) {
                AnyView(PictureField(picture: $picture, busy: $preparing, count: $0))
            }
            Field(placeholder: t("Почта для ответа, если нужен ответ"), text: $email, email: true)
            if !error.isEmpty { Text(error).foregroundStyle(markDontKnow).font(.ui(14)) }
        }
        .onAppear {
            if !started {
                started = true
                email = model.telemetry.state.email
            }
        }
    }

    private func send() -> Bool {
        let body = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let mail = email.trimmingCharacters(in: .whitespacesAndNewlines)
        if body.isEmpty {
            error = t("Напишите сообщение")
            return false
        }
        if !mail.isEmpty && !Telemetry.isEmail(mail) {
            error = t("Проверьте адрес почты")
            return false
        }
        model.sendFeedback(kind: "app", text: body, card: nil, email: mail, image: picture)
        return true
    }
}

struct WhatSentSheet: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @State private var asking = false
    @State private var result: String?

    var body: some View {
        let p = model.palette
        let last = model.telemetry.state.last
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    Text(t("Раз в день уходит: случайный номер этой установки, платформа, версии приложения и системы, ") +
                         t("язык, сколько карточек показано и ответов дано, сколько слов выучено, выбранные разделы ") +
                         t("и настройки, какой способ показа карточки на экране блокировки выбран, какие виджеты приложения стоят, давно ли рисовались обои, сколько ответов дано на экране блокировки, какие экраны открывали.\n\n") +
                         t("Не уходит: слова и ответы по отдельным словам, имя, почта, точное местоположение. Адрес IP сервер не сохраняет."))
                        .foregroundStyle(p.secondary)
                    Text(last.map { t("Последний пакет, %s", $0.day) } ?? t("Пока ничего не отправлялось")).foregroundStyle(p.text)
                    if let last {
                        SideScroll(id: "packet", indicators: true) {
                            Text(packetText(last)).font(.ui(12, design: .monospaced)).fixedSize()
                                .padding(10)
                                .accessibilityIdentifier("packet")
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(RoundedRectangle(cornerRadius: 12).fill(p.panel))
                    }
                    // Quoted when asking about a message or the deletion of the data.
                    VStack(alignment: .leading, spacing: 2) {
                        Text(t("Номер этой установки, для статистики")).font(.ui(13)).foregroundStyle(p.secondary)
                        Text(model.telemetry.state.id).font(.ui(12, design: .monospaced)).foregroundStyle(p.text)
                            .textSelection(.enabled).accessibilityIdentifier("installId")
                        Text(t("Номер для сообщений разработчику")).font(.ui(13)).foregroundStyle(p.secondary).padding(.top, 6)
                        Text(model.telemetry.state.feedbackId).font(.ui(12, design: .monospaced)).foregroundStyle(p.text)
                            .textSelection(.enabled).accessibilityIdentifier("feedbackId")
                    }
                    Link(t("Политика конфиденциальности"), destination: URL(string: Telemetry.privacy)!)
                    Button(t("Удалить мои данные с сервера")) { asking = true }
                        .font(.ui(13)).foregroundStyle(p.secondary)
                    if let result {
                        Text(result).font(.ui(13)).foregroundStyle(p.text).accessibilityIdentifier("forgetResult")
                    }
                }
                .padding(20)
            }
            .alert(t("Удалить данные с сервера?"), isPresented: $asking) {
                Button(t("Отмена"), role: .cancel) {}
                Button(t("Удалить"), role: .destructive) {
                    Task {
                        result = await model.telemetry.forget()
                            ? t("Данные удалены с сервера") : t("Не удалось связаться с сервером. Попробуйте позже")
                    }
                }
            } message: {
                Text(t("С сервера разработчика удалятся статистика и сообщения, отправленные с этого телефона. Прогресс и ") +
                     t("настройки на телефоне останутся. Приложение получит новые номера и дальше будет отправлять ") +
                     t("статистику уже с ними, если она включена."))
            }
            .background(p.card.ignoresSafeArea())
            .navigationTitle(t("Анонимная статистика"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button(t("Закрыть")) { dismiss() }.accessibilityIdentifier("close") } }
        }
        .tint(p.accent)
    }

    private func packetText(_ ping: Ping) -> String {
        let enc = JSONEncoder()
        enc.outputFormatting = [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes]
        return (try? enc.encode(ping)).map { String(decoding: $0, as: UTF8.self) } ?? ""
    }
}

func shareText(_ deck: Deck) -> String {
    deck.shareText + "\nAndroid: https://play.google.com/store/apps/details?id=org.kostja.reci\n" + t("iPhone и компьютер:") + " https://finist0.github.io/reci/web/"
}

// No App Store page yet, so there is nothing to rate on the iPhone.
struct HelpSheet: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL

    var body: some View {
        let p = model.palette
        NavigationStack {
            VStack(alignment: .leading, spacing: 14) {
                Text(t("Приложение бесплатное. Вот чем можно помочь:")).foregroundStyle(p.secondary)
                VStack(alignment: .leading, spacing: 0) {
                    ShareLink(item: shareText(model.deck)) {
                        row(t("Поделиться с другом"), t("Ссылки на Android, iPhone и компьютер"))
                    }
                    .simultaneousGesture(TapGesture().onEnded { model.telemetry.count("opened", "share") })
                    .accessibilityIdentifier("share")
                    Line()
                    Button {
                        model.telemetry.count("opened", "star")
                        openURL(URL(string: "https://github.com/finist0/reci")!)
                    } label: {
                        row(t("Поставить звезду на GitHub"), t("Там лежит код приложения"))
                    }
                    .accessibilityIdentifier("star")
                }
                .background(RoundedRectangle(cornerRadius: 20).fill(p.bg))
                Spacer()
            }
            .padding(20)
            .background(p.card.ignoresSafeArea())
            .navigationTitle(t("Помочь автору"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button(t("Закрыть")) { dismiss() } } }
        }
        .tint(p.accent)
    }

    private func row(_ title: String, _ summary: String) -> some View {
        let p = model.palette
        return HStack {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.ui(16)).foregroundStyle(p.text)
                Text(summary).font(.ui(13)).foregroundStyle(p.secondary)
            }
            .multilineTextAlignment(.leading)
            Spacer()
            Image(systemName: "chevron.right").font(.ui(14)).foregroundStyle(p.faint)
        }
        .padding(.horizontal, 18).padding(.vertical, 13)
        .contentShape(Rectangle())
    }
}
