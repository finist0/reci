# Language fixtures

The profile builder reads IBus emoji annotations derived from Unicode CLDR.
It selects frequent tokens per locale, with separate selections for Serbian
Latin and Cyrillic. The Esperanto control uses an authored inventory of
pronouns, prepositions and other function words. The builder has no fixture
inputs. The stem index for Bosnian, Croatian and Serbian uses Latin words
from those profiles.

* `languages.json` exercises script, hint, normalization and sampling rules.
* `held-out.json` contains authored vocabulary and words from CLDR unit
  patterns, including short Serbian Latin lists. The lists were frozen
  before the current profiles were built.
* `reviewer-vocabulary.json` preserves external evaluation inputs, including
  unrelated languages, deliberately misleading hints and shared spellings.
  Identical lists with the same language and hint share one record. The
  probe labels preserve their origins. Spelling, word order and hint strings
  are part of the input.
* `column-hints.tsv` exercises both columns through a selected section. The
  section title names languages that differ from both columns.

Each JSON record keeps the input language separate from the expected tag
and confidence. A null tag indicates abstention. A possible suggestion may
be incorrect. A likely suggestion must match the input language. The three
test suites check this condition separately from the pinned predictions.
