"""The meanings a card shows while it hides the word (build_json.mark_recall).

Run: cd data/scripts && python -m unittest test_recall   (the venv of data/requirements.txt)
"""
import unittest

import build_json


def recall(meanings, word, deck="sr-ru", **card):
    build_json.DECK = build_json.DECKS[deck]
    try:
        e = {"key": word, "cyr": word, "pos": "verb", "meanings": meanings, **card}
        build_json.mark_recall([e])
        return e.get("recall", meanings)
    finally:
        build_json.DECK = build_json.DECKS["sr-ru"]


class RecallTest(unittest.TestCase):
    def test_a_form_of_the_word_goes_wherever_it_stands(self):
        cases = [("проснуться (пробудити се)", "пробудити", "проснуться (…)"),
                 ("жалити се - жаловаться", "жалити", "… - жаловаться"),
                 ("договорились («важи»)", "важити", "договорились («…»)"),
                 ("отдыхать (чаще одмарати се)", "одмарати", "отдыхать (чаще …)"),
                 ("Схема: срећан/срећна/срећно + праздник", "срећан васкрс", "Схема: … + праздник"),
                 ("гибаница (слоёный пирог с сыром)", "гибаница", "… (слоёный пирог с сыром)")]
        for meaning, word, shown in cases:
            self.assertEqual(recall([meaning], word), [shown], meaning)

    def test_labels_and_other_words_around_a_form_stay(self):
        self.assertEqual(recall(["посуда (мн. судови)"], "суд"), ["посуда (мн. …)"])
        self.assertEqual(recall(["пододеяльник (навлака за јорган)"], "навлака"), ["пододеяльник (… за јорган)"])

    def test_a_quote_of_serbian_hides_a_form_russian_also_has(self):
        cases = [("деньги (мн. паре, разг.)", "пара", "мн. паре", "деньги (мн. …, разг.)"),
                 ("наручники (мн. лисице)", "лисица", "{мн}. лисице", "наручники (мн. …)"),
                 ("творог, брынза (бели сир)", "сир", "", "творог, брынза (бели …)"),
                 ("купальник (купаћи костим)", "костим", "", "купальник (купаћи …)"),
                 ("обидно (криво ми је)", "криво", "", "обидно (… ми је)"),
                 ("красный молотый перец (алева паприка)", "паприка", "", "красный молотый перец (алева …)"),
                 ("низ + вин. - вниз по", "низ", "", "… + вин. - вниз по"),
                 ("укључујући - включая", "укључивати", "укључујем, укључују", "… - включая")]
        for meaning, word, forms, shown in cases:
            self.assertEqual(recall([meaning], word, pos="noun", forms=forms), [shown], meaning)
        self.assertEqual(recall(["жёлтая карточка (красная — «црвени картон»)"], "жути картон", pos="phrase"),
                         ["жёлтая карточка (красная — «црвени …»)"])
        self.assertEqual(recall(["ответ: «Ваистину се роди!»"], "христос се роди", pos="phrase"), ["ответ: «Ваистину …!»"])

    def test_russian_stays(self):
        for meaning, word in [("мама", "мама"), ("звонить, звенеть (о звонке)", "звонити"), ("расстаться (о паре)", "раскинути"),
                              ("век живи - век учись", "човек се до смрти учи"), ("«пожелать удачи»", "пожелети срећу"),
                              ("назвать (прозвищем)", "прозвати"), ("хозяйка (дома)", "домаћица"), ("мокрый", "мокар"),
                              ("лучше не бывает (ответ на «Како си?»)", "никад боље")]:
            self.assertEqual(recall([meaning], word), [meaning], meaning)

    def test_russian_words_pymorphy3_does_not_list_stay(self):
        for meaning, word in [("ни то ни сё, ни туда ни сюда", "ни тамо ни овамо"), ("встретить хлебом-солью", "дочекати хлебом и сољу"),
                              ("душа-человек, добряк", "душа од човека"), ("Дайте мне полкилограмма яблок", "дајте ми пола килограма јабука"),
                              ("Передавай привет Николе!", "поздрави николу"), ("кафе, кафе-бар", "кафић")]:
            self.assertEqual(recall([meaning], word, pos="phrase"), [meaning], meaning)

    def test_a_name_in_quotes_stays(self):
        self.assertEqual(recall(["«Мустанг» (автомобиль)"], "мустанг", pos="noun"), ["«Мустанг» (автомобиль)"])

    def test_spellings_of_one_sound_are_one(self):
        self.assertEqual(recall(["бадняк (дубовая ветка)"], "бадњак", pos="noun"), ["… (дубовая ветка)"])
        self.assertEqual(recall(["pinđur (vegetable spread)"], "пинџур", "sr-en", pos="noun"), ["… (vegetable spread)"])
        self.assertEqual(recall(["шайкача (мужская шапка)"], "шајкача", pos="noun"), ["… (мужская шапка)"])
        self.assertEqual(recall(["пльескавица (котлета)"], "пљескавица", pos="noun"), ["… (котлета)"])

    def test_a_phrase_keeps_the_russian_words_for_it(self):
        self.assertEqual(recall(["«мудрый как сова»"], "мудар као сова", pos="phrase"), ["«мудрый как сова»"])

    def test_a_loanword_that_is_the_whole_translation_stays(self):
        self.assertEqual(recall(["тофу"], "тофу"), ["тофу"])
        self.assertEqual(recall(["тикет, заявка"], "тикет"), ["…, заявка"])

    def test_english_keeps_its_own_words_and_serbian_that_tells_nothing(self):
        for meaning, word in [("album", "албум"), ("parking lot", "паркинг"), ("want a coffee? (informal «ти» form)", "да ли си за кафу"),
                              ("here I am (the usual answer to «Где си?»)", "ево ме"), ("student (university)", "студент"),
                              ("idol (statue)", "идол"), ("troll (internet)", "трол"), ("Say hi to Nikola!", "поздрави николу"),
                              ("Dear Ana (letter opening)", "поштована ана"), ("dinar (Serbian currency)", "динар")]:
            self.assertEqual(recall([meaning], word, "sr-en"), [meaning], meaning)

    def test_english_hides_the_word_in_either_script(self):
        self.assertEqual(recall(["šajkača (traditional men's cap)"], "шајкача", "sr-en"), ["… (traditional men's cap)"])
        self.assertEqual(recall(["kafana (traditional café-restaurant)"], "кафана", "sr-en"), ["… (traditional café-restaurant)"])
        self.assertEqual(recall(["«купаћи костим» swimsuit"], "костим", "sr-en"), ["«купаћи …» swimsuit"])
        self.assertEqual(recall(["«пробудити се» to wake up"], "пробудити", "sr-en"), ["«…» to wake up"])
        self.assertEqual(recall(["a kum (best man) can't be replaced"], "кум није дугме", "sr-en", pos="phrase"),
                         ["a … (best man) can't be replaced"])
        # The forms of an English card gloss it in English: those words are no forms.
        self.assertEqual(recall(["to blow-dry into curls"], "исфенирати на локне", "sr-en", pos="phrase",
                                forms="literally: to blow-dry into curls"), ["to blow-dry into curls"])

    def test_english_hides_the_word_in_an_english_spelling(self):
        for meaning, word, shown in [("pljeskavica (grilled burger patty)", "плескавица", "… (grilled burger patty)"),
                                     ("koshava (a cold wind)", "кошава", "… (a cold wind)"),
                                     ("paprikash (stewed meat or fish with paprika)", "паприкаш",
                                      "… (stewed meat or fish with paprika)"),
                                     ("chakshire (traditional tight trousers)", "чакшире", "… (traditional tight trousers)"),
                                     ("tamburitza player", "тамбураш", "… player")]:
            self.assertEqual(recall([meaning], word, "sr-en", pos="noun"), [shown], meaning)

    def test_english_words_that_spell_like_the_word_stay(self):
        # English words: the same letters once ch is c (charter, chili), or the beginning of the
        # word with no English spelling in them (replica, pedagogue).
        for meaning, word in [("charter flight", "чартер"), ("chili (pepper)", "чили"), ("shopping", "шопинг"),
                              ("replica, copy", "реплика"), ("laminate flooring", "ламинат"),
                              ("school pedagogue", "педагог"), ("vanilla sugar", "ванилин шећер")]:
            self.assertEqual(recall([meaning], word, "sr-en", pos="noun"), [meaning], meaning)

    def test_the_russian_decks_hide_the_russian_word(self):
        self.assertEqual(recall(["«повести себя» to behave"], "повести", "ru-en"), ["«… себя» to behave"])
        self.assertEqual(recall(["паре (мн. {ба́бки})"], "бабка", "ru-sr"), ["паре (мн. {…})"])
        self.assertEqual(recall(["себе ;; се"], "себя", "ru-sr"), ["себе ;; се"])
        self.assertEqual(recall(["({в частности}) нарочито"], "частность", "ru-sr"), ["({в …}) нарочито"])
        self.assertEqual(recall(["«наступи́ть на» to step on"], "наступать", "ru-en", forms="pf. наступи́ть"),
                         ["«… на» to step on"])

    def test_the_english_side_does_not_take_a_russian_recall(self):
        build_json.DECK = build_json.DECKS["sr-en"]
        try:
            e = {"key": "пробудити", "cyr": "пробудити", "pos": "verb", "meanings": ["проснуться"], "examples": [],
                 "related": [], "recall": ["проснуться (пробудить)"]}
            en, why = build_json.to_en(e, {"key": "пробудити", "meanings": ["to wake up"], "examples": [], "related": []})
            self.assertIsNone(why)
            self.assertNotIn("recall", en)
        finally:
            build_json.DECK = build_json.DECKS["sr-ru"]

    def test_a_card_may_give_its_own_made_of_its_meanings(self):
        self.assertEqual(recall(["войска (мн. трупе)", "труппа"], "трупа", recall=["войска (мн. …)", "труппа"]),
                         ["войска (мн. …)", "труппа"])
        for meanings, given in [(["войска, армия (мн. трупе)"], ["войска (мн. …)"]),
                                (["войска (мн. трупе; армия)"], ["войска (мн. …)"]),
                                (["войска (мн. трупе)"], ["войска (…)"]),
                                (["войска (мн. трупе)"], ["войска (мн. трупе)"])]:
            with self.assertRaises(SystemExit, msg=given):
                recall(meanings, "трупа", recall=given)


def examples(meanings, word, translations, deck="sr-ru", **card):
    """mark_recall() on a card with examples translated so; SystemExit names those that give the word away."""
    build_json.DECK = build_json.DECKS[deck]
    try:
        e = {"key": word, "cyr": word, "pos": "noun", "meanings": meanings,
             "examples": [{"x": "", build_json.DECK["native"]: t} for t in translations], **card}
        build_json.mark_recall([e])
    finally:
        build_json.DECK = build_json.DECKS["sr-ru"]


class ExampleRecallTest(unittest.TestCase):
    def assertGivesAway(self, word, *args, **card):
        with self.assertRaises(SystemExit) as c:
            examples(*args, **card)
        self.assertIn(word, str(c.exception))

    def test_an_example_that_spells_a_word_the_meanings_hide_stops_the_build(self):
        self.assertGivesAway("гибаницу", ["гибаница (слоёный пирог с сыром)"], "гибаница", ["Бабушка готовит гибаницу к славе."])
        self.assertGivesAway("gibanica", ["gibanica (layered cheese pie)"], "гибаница", ["Grandma makes gibanica."], "sr-en")
        self.assertGivesAway("hajduks", ["hajduk (outlaw rebel)"], "хајдук", ["Folk songs sing about hajduks."], "sr-en")

    def test_the_russian_spellings_of_j_lj_nj_are_the_word(self):
        self.assertGivesAway("кец-тройка", ["мужская стрижка под машинку"], "кец-тројка",
                             ["Парикмахер сделал мне стрижку «кец-тройка»."], pos="phrase")
        self.assertGivesAway("положайником", ["первый гость на Рождество"], "положајник", ["Его назвали положайником."])
        self.assertGivesAway("лютеницу", ["острая овощная паста"], "љутеница", ["Я намазал на хлеб лютеницу."])

    def test_each_part_of_a_compound_counts(self):
        self.assertGivesAway("прангии", ["самодельная хлопушка"], "прангија", ["На Рождество взрывают хлопушки-прангии."])

    def test_a_word_the_meanings_show_anyway_gives_nothing_away(self):
        examples(["тофу"], "тофу", ["Вегетарианцы часто едят тофу."])
        examples(["судьба"], "судбина", ["От судьбы не убежишь."])
        examples(["йети", "снежный человек"], "јети", ["Он утверждает, что видел йети."])
        examples(["океан"], "океан", ["Тихий океан - самый большой в мире."])
        examples(["гибаница (слоёный пирог с сыром)"], "гибаница", ["Бабушка готовит слоёный пирог к славе."])


if __name__ == "__main__":
    unittest.main()
