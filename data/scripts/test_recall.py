"""The meanings a card shows while it hides the Serbian word (build_json.mark_recall).

Run: cd data/scripts && python -m unittest test_recall   (the venv of data/requirements.txt)
"""
import unittest

import build_json
import mixed_text

MARKER = mixed_text.Marker(mixed_text.Lexicon.load())


def ru(meaning, word):
    return build_json.recall_ru(meaning, MARKER, build_json.stems(word))


def en(meaning, word):
    return build_json.recall_en(meaning, build_json.stems(word))


class RecallTest(unittest.TestCase):
    def test_a_quoted_form_of_the_word_goes(self):
        self.assertEqual(ru("проснуться (пробудити се)", "пробудити"), "проснуться (…)")
        self.assertEqual(ru("жалити се - жаловаться", "жалити"), "… - жаловаться")
        self.assertEqual(ru("договорились («важи»)", "важити"), "договорились («…»)")
        self.assertEqual(ru("войска (мн. трупе)", "трупа"), "войска (…)")
        self.assertEqual(ru("пододеяльник (навлака за јорган)", "навлака"), "пододеяльник (…)")
        self.assertEqual(ru("творог, брынза (бели сир)", "сир"), "творог, брынза (…)")

    def test_a_form_of_the_word_goes_outside_a_group_too(self):
        self.assertEqual(ru("закусочная с ћевабџиницом", "ћевабџиница"), "закусочная с …")
        self.assertEqual(ru("Схема: срећан/срећна/срећно + праздник", "срећан васкрс"), "Схема: … + праздник")

    def test_russian_stays(self):
        for meaning, word in [("мама", "мама"), ("звонить, звенеть (о звонке)", "звонити"), ("расстаться (о паре)", "раскинути"),
                              ("век живи - век учись", "човек се до смрти учи"), ("«пожелать удачи»", "пожелети срећу"),
                              ("назвать (прозвищем)", "прозвати"), ("хозяйка (дома)", "домаћица"),
                              ("отвечать (ответ на «как дела»)", "иде некако")]:
            self.assertEqual(ru(meaning, word), meaning)

    def test_english_keeps_its_own_words_and_serbian_that_tells_nothing(self):
        for meaning, word in [("album", "албум"), ("smog", "смог"), ("want a coffee? (informal «ти» form)", "да ли си за кафу"),
                              ("here I am (the usual answer to «Где си?»)", "ево ме")]:
            self.assertEqual(en(meaning, word), meaning)

    def test_english_hides_the_word_in_either_script(self):
        self.assertEqual(en("šajkača (traditional men's cap)", "шајкача"), "… (traditional men's cap)")
        self.assertEqual(en("«купаћи костим» swimsuit", "костим"), "«…» swimsuit")
        self.assertEqual(en("trade- (in «заштитни знак»: trademark)", "заштитни"), "trade- (in «…»: trademark)")


if __name__ == "__main__":
    unittest.main()
