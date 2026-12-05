package ru.dankoy.korvotoanki.core.service.converter;

import java.util.List;
import java.util.Optional;
import ru.dankoy.korvotoanki.core.domain.Vocabulary;
import ru.dankoy.korvotoanki.core.domain.anki.AnkiData;

public interface AnkiConverterService {

  // empty optional - the word has no data in any enabled source (google translate has no
  // translation and all enabled dictionaries have no entry), such words are skipped
  Optional<AnkiData> convert(
      Vocabulary vocabulary, String sourceLanguage, String targetLanguage, List<String> options);
}
