import AVFoundation
import ReciCore

// Speech through the system voices; the counterpart of data/Speaker.kt and web/js/speech.js.
final class Speech {
    private let synth = AVSpeechSynthesizer()
    private var voice: AVSpeechSynthesisVoice?
    // The language of the voice in use.
    private var language: String?
    private var latinOnly = false
    private var picked = false
    // The voice speaks the language the deck teaches.
    var deck = Decks.deck(nil) {
        didSet {
            if deck != oldValue { forget() }
        }
    }

    private func forget() {
        picked = false
        voice = nil
        language = nil
        latinOnly = false
    }

    // The user may have installed or removed a voice while the app was away.
    func refresh() {
        Self.known = nil
        forget()
    }

    // Every system voice speaks on the device. UI tests list the tags of the voices there are in
    // RECI_VOICES, so that a card has its speaker or not whatever the simulator has.
    private static var systemVoices: [SystemVoice] {
        if let known { return known }
        let voices = readVoices()
        known = voices
        return voices
    }
    private static var known: [SystemVoice]?

    private static func readVoices() -> [SystemVoice] {
        let process = ProcessInfo.processInfo
        if let tags = process.environment["RECI_VOICES"], process.arguments.contains(where: { $0.hasPrefix("-uitest") }) {
            return tags.split(separator: ",").map { SystemVoice(name: "uitest." + $0, tag: String($0), local: true) }
        }
        return AVSpeechSynthesisVoice.speechVoices().map { SystemVoice(name: $0.identifier, tag: $0.language, local: true) }
    }

    private func pick() {
        if picked { return }
        picked = true
        guard !deck.voices.isEmpty else {
            guard let found = Voices.pick(deck.target, Self.systemVoices) else { return }
            voice = AVSpeechSynthesisVoice(identifier: found.voice.name)
            language = found.voice.tag
            latinOnly = found.latin
            return
        }
        let voices = AVSpeechSynthesisVoice.speechVoices()
        for (tag, latin) in deck.voices {
            if let v = voices.first(where: { $0.language.lowercased().hasPrefix(tag) }) {
                voice = v
                language = v.language
                latinOnly = latin
                return
            }
        }
    }

    // The language of the voice in use, in the language of the interface, or nil when there is none.
    var voiceName: String? {
        pick()
        guard let code = language else { return nil }
        let lang = I18n.lang == "sr" && I18n.latin ? "sr_Latn" : I18n.lang
        return Locale(identifier: lang).localizedString(forIdentifier: code) ?? code
    }

    // The language of an imported deck only in a voice of the device; a shipped one in any.
    func speak(_ cyr: String) {
        pick()
        let text = latinOnly ? Translit.toLatin(cyr) : cyr
        if !deck.voices.isEmpty {
            say(text, voice ?? AVSpeechSynthesisVoice(language: deck.target == "ru" ? "ru-RU" : deck.target == "en" ? "en-US" : "sr-RS"))
        } else if let voice {
            say(text, voice)
        }
    }

    // The headword of an imported card and a voice of the device for the language of its deck,
    // which the text never leaves for a speech server; nil without one, and no speaker.
    func imported(_ w: Word) -> (voice: SystemVoice, latin: Bool, text: String)? {
        let text = Voices.spokenHeadword(w.cyr)
        guard !text.isEmpty, let learned = w.importedLearned, let found = Voices.pick(learned, Self.systemVoices) else { return nil }
        return (found.voice, found.latin, text)
    }

    func speakImported(_ w: Word) {
        // Without the voice, removed since, the system would say the word in its own.
        guard let found = imported(w), let voice = AVSpeechSynthesisVoice(identifier: found.voice.name) else { return }
        say(found.latin ? Translit.toLatin(found.text) : found.text, voice)
    }

    private func say(_ text: String, _ voice: AVSpeechSynthesisVoice?) {
        let u = AVSpeechUtterance(string: text)
        u.voice = voice
        synth.stopSpeaking(at: .immediate)
        synth.speak(u)
    }
}
