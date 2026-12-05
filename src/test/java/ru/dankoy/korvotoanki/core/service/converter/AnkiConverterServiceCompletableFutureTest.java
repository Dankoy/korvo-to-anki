package ru.dankoy.korvotoanki.core.service.converter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import ru.dankoy.korvotoanki.config.ThreadPoolConfig;
import ru.dankoy.korvotoanki.config.appprops.ExternalApiParams;
import ru.dankoy.korvotoanki.config.appprops.ExternalApiProperties;
import ru.dankoy.korvotoanki.core.domain.Title;
import ru.dankoy.korvotoanki.core.domain.Vocabulary;
import ru.dankoy.korvotoanki.core.domain.anki.AnkiData;
import ru.dankoy.korvotoanki.core.domain.anki.Meaning;
import ru.dankoy.korvotoanki.core.domain.dictionaryapi.Phonetics;
import ru.dankoy.korvotoanki.core.domain.dictionaryapi.Word;
import ru.dankoy.korvotoanki.core.domain.freedic.FreeDictionaryWord;
import ru.dankoy.korvotoanki.core.domain.googletranslation.Definition;
import ru.dankoy.korvotoanki.core.domain.googletranslation.GoogleTranslation;
import ru.dankoy.korvotoanki.core.exceptions.DictionaryApiException;
import ru.dankoy.korvotoanki.core.fabric.anki.AnkiDataFabric;
import ru.dankoy.korvotoanki.core.fabric.anki.AnkiDataFabricImpl;
import ru.dankoy.korvotoanki.core.service.dictionaryapi.DictionaryServiceOkHttp;
import ru.dankoy.korvotoanki.core.service.dictionaryapi.DictionaryServiceWebClient;
import ru.dankoy.korvotoanki.core.service.freedic.FreeDictionaryService;
import ru.dankoy.korvotoanki.core.service.googletrans.GoogleTranslator;
import ru.dankoy.korvotoanki.core.service.googletrans.GoogleTranslatorOkHttp;

@DisplayName("Test AnkiConverterServiceCompletableFuture ")
@SpringBootTest(
    classes = {
      AnkiConverterServiceCompletableFuture.class,
      DictionaryServiceOkHttp.class,
      GoogleTranslatorOkHttp.class,
      AnkiDataFabricImpl.class,
      ExternalApiParams.class,
      ThreadPoolConfig.class
    },
    properties = {"korvo-to-anki.async=true", "korvo-to-anki.async-type=vtcf"})
class AnkiConverterServiceCompletableFutureTest {

  @MockitoBean private DictionaryServiceWebClient dictionaryService;

  @MockitoBean private GoogleTranslator googleTranslator;

  @MockitoBean private AnkiDataFabric ankiDataFabric;

  @MockitoBean private ExternalApiProperties externalApiProperties;

  @MockitoBean private FreeDictionaryService freeDictionaryService;

  @Autowired private AnkiConverterService ankiConverterService;

  @DisplayName("convert with non english source and dictionary api enabled")
  @Test
  void convertNonEnglishSourceAndDictionaryApiEnabled() {

    var sourceLanguage = "ja";
    var targetLanguage = "whatever";
    List<String> options = Stream.of("t", "md", "at", "rm").toList();

    List<Word> daResult = getWords(true);
    var vocabulary = getOneVocab();
    var gtResult = getOneGt();
    var ankiData = getOneFromGoogleTranslate(vocabulary, gtResult);

    given(externalApiProperties.isDictionaryApiEnabled()).willReturn(true);

    given(googleTranslator.translate(vocabulary.word(), targetLanguage, sourceLanguage, options))
        .willReturn(gtResult);

    given(
            ankiDataFabric.createAnkiData(
                vocabulary, gtResult, daResult, FreeDictionaryWord.emptyWord()))
        .willReturn(ankiData);

    var actual = ankiConverterService.convert(vocabulary, sourceLanguage, targetLanguage, options);

    assertThat(actual).contains(ankiData);

    Mockito.verify(ankiDataFabric, times(1))
        .createAnkiData(vocabulary, gtResult, daResult, FreeDictionaryWord.emptyWord());
    Mockito.verify(googleTranslator, times(1))
        .translate(vocabulary.word(), targetLanguage, sourceLanguage, options);
    Mockito.verify(dictionaryService, times(0)).define(vocabulary.word());
    Mockito.verify(externalApiProperties, times(1)).isDictionaryApiEnabled();
  }

  @DisplayName("convert with non english source and dictionary api disabled")
  @Test
  void convertNonEnglishSourceAndDictionaryApiDisabled() {

    var sourceLanguage = "ja";
    var targetLanguage = "whatever";
    List<String> options = Stream.of("t", "md", "at", "rm").toList();

    List<Word> daResult = getWords(true);
    var vocabulary = getOneVocab();
    var gtResult = getOneGt();
    var ankiData = getOneFromGoogleTranslate(vocabulary, gtResult);

    given(externalApiProperties.isDictionaryApiEnabled()).willReturn(false);
    given(googleTranslator.translate(vocabulary.word(), targetLanguage, sourceLanguage, options))
        .willReturn(gtResult);
    given(
            ankiDataFabric.createAnkiData(
                vocabulary, gtResult, daResult, FreeDictionaryWord.emptyWord()))
        .willReturn(ankiData);

    var actual = ankiConverterService.convert(vocabulary, sourceLanguage, targetLanguage, options);

    assertThat(actual).contains(ankiData);

    Mockito.verify(ankiDataFabric, times(1))
        .createAnkiData(vocabulary, gtResult, daResult, FreeDictionaryWord.emptyWord());
    Mockito.verify(googleTranslator, times(1))
        .translate(vocabulary.word(), targetLanguage, sourceLanguage, options);
    Mockito.verify(dictionaryService, times(0)).define(vocabulary.word());
    Mockito.verify(externalApiProperties, times(1)).isDictionaryApiEnabled();
  }

  @DisplayName("convert with english source and dictionary api disabled")
  @Test
  void convertEnglishSourceAndDictionaryApiDisabled() {

    var sourceLanguage = "en";
    var targetLanguage = "whatever";
    List<String> options = Stream.of("t", "md", "at", "rm").toList();

    List<Word> daResult = getWords(true);
    var vocabulary = getOneVocab();
    var gtResult = getOneGt();
    var ankiData = getOneFromGoogleTranslate(vocabulary, gtResult);

    given(externalApiProperties.isDictionaryApiEnabled()).willReturn(false);
    given(googleTranslator.translate(vocabulary.word(), targetLanguage, sourceLanguage, options))
        .willReturn(gtResult);
    given(
            ankiDataFabric.createAnkiData(
                vocabulary, gtResult, daResult, FreeDictionaryWord.emptyWord()))
        .willReturn(ankiData);

    var actual = ankiConverterService.convert(vocabulary, sourceLanguage, targetLanguage, options);

    assertThat(actual).contains(ankiData);

    Mockito.verify(ankiDataFabric, times(1))
        .createAnkiData(vocabulary, gtResult, daResult, FreeDictionaryWord.emptyWord());
    Mockito.verify(googleTranslator, times(1))
        .translate(vocabulary.word(), targetLanguage, sourceLanguage, options);
    Mockito.verify(dictionaryService, times(0)).define(vocabulary.word());
    Mockito.verify(externalApiProperties, times(1)).isDictionaryApiEnabled();
  }

  @DisplayName("convert with english source and dictionary api enabled")
  @Test
  void convertEnglishSourceAndDictionaryApiEnabled() {

    var sourceLanguage = "en";
    var targetLanguage = "whatever";
    List<String> options = Stream.of("t", "md", "at", "rm").toList();

    List<Word> daResult = getWords(false);
    var vocabulary = getOneVocab();
    var gtResult = getOneGt();
    var ankiData = getOneFromGoogleTranslate(vocabulary, gtResult);

    given(externalApiProperties.isDictionaryApiEnabled()).willReturn(true);
    given(googleTranslator.translate(vocabulary.word(), targetLanguage, sourceLanguage, options))
        .willReturn(gtResult);
    given(
            ankiDataFabric.createAnkiData(
                vocabulary, gtResult, daResult, FreeDictionaryWord.emptyWord()))
        .willReturn(ankiData);
    given(dictionaryService.define(vocabulary.word())).willReturn(daResult);

    var actual = ankiConverterService.convert(vocabulary, sourceLanguage, targetLanguage, options);

    assertThat(actual).contains(ankiData);

    Mockito.verify(ankiDataFabric, times(1))
        .createAnkiData(vocabulary, gtResult, daResult, FreeDictionaryWord.emptyWord());
    Mockito.verify(googleTranslator, times(1))
        .translate(vocabulary.word(), targetLanguage, sourceLanguage, options);
    Mockito.verify(dictionaryService, times(1)).define(vocabulary.word());
    Mockito.verify(externalApiProperties, times(1)).isDictionaryApiEnabled();
  }

  @DisplayName(
      "convert with english source, dictionary api enabled, expects WebClientRequestException from"
          + " dictionaryapi service")
  @Test
  void convertEnglishSourceAndDictionaryApiEnabledExpectsWebClientRequestException() {

    var sourceLanguage = "en";
    var targetLanguage = "whatever";
    List<String> options = Stream.of("t", "md", "at", "rm").toList();

    List<Word> daResult = getWords(true);
    var vocabulary = getOneVocab();
    var gtResult = getOneGt();
    var ankiData = getOneFromGoogleTranslate(vocabulary, gtResult);

    given(externalApiProperties.isDictionaryApiEnabled()).willReturn(true);
    given(googleTranslator.translate(vocabulary.word(), targetLanguage, sourceLanguage, options))
        .willReturn(gtResult);
    given(
            ankiDataFabric.createAnkiData(
                vocabulary, gtResult, daResult, FreeDictionaryWord.emptyWord()))
        .willReturn(ankiData);
    given(dictionaryService.define(vocabulary.word())).willThrow(WebClientRequestException.class);

    var actual = ankiConverterService.convert(vocabulary, sourceLanguage, targetLanguage, options);

    assertThat(actual).contains(ankiData);

    Mockito.verify(ankiDataFabric, times(1))
        .createAnkiData(vocabulary, gtResult, daResult, FreeDictionaryWord.emptyWord());
    Mockito.verify(googleTranslator, times(1))
        .translate(vocabulary.word(), targetLanguage, sourceLanguage, options);
    Mockito.verify(dictionaryService, times(1)).define(vocabulary.word());
    Mockito.verify(externalApiProperties, times(1)).isDictionaryApiEnabled();
  }

  @DisplayName(
      "convert with english source, dictionary api enabled, expects WebClientResponseException from"
          + " dictionaryapi service")
  @Test
  void convertEnglishSourceAndDictionaryApiEnabledExpectsWebClientResponseException() {

    var sourceLanguage = "en";
    var targetLanguage = "whatever";
    List<String> options = Stream.of("t", "md", "at", "rm").toList();

    List<Word> daResult = getWords(true);
    var vocabulary = getOneVocab();
    var gtResult = getOneGt();
    var ankiData = getOneFromGoogleTranslate(vocabulary, gtResult);

    given(externalApiProperties.isDictionaryApiEnabled()).willReturn(true);
    given(googleTranslator.translate(vocabulary.word(), targetLanguage, sourceLanguage, options))
        .willReturn(gtResult);
    given(
            ankiDataFabric.createAnkiData(
                vocabulary, gtResult, daResult, FreeDictionaryWord.emptyWord()))
        .willReturn(ankiData);
    given(dictionaryService.define(vocabulary.word()))
        .willThrow(WebClientResponseException.create(200, "status", null, null, null));

    var actual = ankiConverterService.convert(vocabulary, sourceLanguage, targetLanguage, options);

    assertThat(actual).contains(ankiData);

    Mockito.verify(ankiDataFabric, times(1))
        .createAnkiData(vocabulary, gtResult, daResult, FreeDictionaryWord.emptyWord());
    Mockito.verify(googleTranslator, times(1))
        .translate(vocabulary.word(), targetLanguage, sourceLanguage, options);
    Mockito.verify(dictionaryService, times(1)).define(vocabulary.word());
    Mockito.verify(externalApiProperties, times(1)).isDictionaryApiEnabled();
  }

  @DisplayName(
      "convert with english source, dictionary api enabled, expects DictionaryApiException")
  @Test
  void convertEnglishSourceAndDictionaryApiEnabledExpectsDictionaryApiException() {

    var sourceLanguage = "en";
    var targetLanguage = "whatever";
    List<String> options = Stream.of("t", "md", "at", "rm").toList();

    List<Word> daResult = getWords(true);
    var vocabulary = getOneVocab();
    var gtResult = getOneGt();
    var ankiData = getOneFromGoogleTranslate(vocabulary, gtResult);

    given(externalApiProperties.isDictionaryApiEnabled()).willReturn(true);
    given(googleTranslator.translate(vocabulary.word(), targetLanguage, sourceLanguage, options))
        .willReturn(gtResult);
    given(
            ankiDataFabric.createAnkiData(
                vocabulary, gtResult, daResult, FreeDictionaryWord.emptyWord()))
        .willReturn(ankiData);
    given(dictionaryService.define(vocabulary.word())).willThrow(DictionaryApiException.class);

    var actual = ankiConverterService.convert(vocabulary, sourceLanguage, targetLanguage, options);

    assertThat(actual).contains(ankiData);

    Mockito.verify(ankiDataFabric, times(1))
        .createAnkiData(vocabulary, gtResult, daResult, FreeDictionaryWord.emptyWord());
    Mockito.verify(googleTranslator, times(1))
        .translate(vocabulary.word(), targetLanguage, sourceLanguage, options);
    Mockito.verify(dictionaryService, times(1)).define(vocabulary.word());
    Mockito.verify(externalApiProperties, times(1)).isDictionaryApiEnabled();
  }

  @DisplayName("convert with non english source calls freedictionaryapi with the source language")
  @Test
  void convertNonEnglishSourceCallsFreeDictionaryApi() {

    var sourceLanguage = "de";
    var targetLanguage = "whatever";
    List<String> options = Stream.of("t", "md", "at", "rm").toList();

    List<Word> daResult = getWords(true);
    var vocabulary = getOneVocab();
    var gtResult = getOneGt();
    var ankiData = getOneFromGoogleTranslate(vocabulary, gtResult);
    var fdResult = new FreeDictionaryWord("word", List.of());

    given(externalApiProperties.isFreeDictionaryApiEnabled()).willReturn(true);
    given(freeDictionaryService.define(vocabulary.word(), sourceLanguage)).willReturn(fdResult);
    given(googleTranslator.translate(vocabulary.word(), targetLanguage, sourceLanguage, options))
        .willReturn(gtResult);
    given(ankiDataFabric.createAnkiData(vocabulary, gtResult, daResult, fdResult))
        .willReturn(ankiData);

    var actual = ankiConverterService.convert(vocabulary, sourceLanguage, targetLanguage, options);

    assertThat(actual).contains(ankiData);

    Mockito.verify(freeDictionaryService, times(1)).define(vocabulary.word(), sourceLanguage);
    Mockito.verify(ankiDataFabric, times(1))
        .createAnkiData(vocabulary, gtResult, daResult, fdResult);
  }

  @DisplayName("convert with auto source skips freedictionaryapi")
  @Test
  void convertAutoSourceSkipsFreeDictionaryApi() {

    var sourceLanguage = "auto";
    var targetLanguage = "whatever";
    List<String> options = Stream.of("t", "md", "at", "rm").toList();

    List<Word> daResult = getWords(true);
    var vocabulary = getOneVocab();
    var gtResult = getOneGt();
    var ankiData = getOneFromGoogleTranslate(vocabulary, gtResult);

    given(externalApiProperties.isFreeDictionaryApiEnabled()).willReturn(true);
    given(googleTranslator.translate(vocabulary.word(), targetLanguage, sourceLanguage, options))
        .willReturn(gtResult);
    given(
            ankiDataFabric.createAnkiData(
                vocabulary, gtResult, daResult, FreeDictionaryWord.emptyWord()))
        .willReturn(ankiData);

    var actual = ankiConverterService.convert(vocabulary, sourceLanguage, targetLanguage, options);

    assertThat(actual).contains(ankiData);

    Mockito.verify(freeDictionaryService, times(0))
        .define(Mockito.anyString(), Mockito.anyString());
    Mockito.verify(ankiDataFabric, times(1))
        .createAnkiData(vocabulary, gtResult, daResult, FreeDictionaryWord.emptyWord());
  }

  @DisplayName("convert returns empty optional when no source has data")
  @Test
  void convertNoDataInAnySourceReturnsEmpty() {

    var sourceLanguage = "en";
    var targetLanguage = "whatever";
    List<String> options = Stream.of("t", "md", "at", "rm").toList();

    var vocabulary = getOneVocab();
    var emptyGtResult = new GoogleTranslation("transcription");

    given(externalApiProperties.isDictionaryApiEnabled()).willReturn(true);
    given(externalApiProperties.isFreeDictionaryApiEnabled()).willReturn(true);
    given(dictionaryService.define(vocabulary.word()))
        .willReturn(Collections.singletonList(Word.emptyWord()));
    given(freeDictionaryService.define(vocabulary.word(), sourceLanguage))
        .willReturn(FreeDictionaryWord.emptyWord());
    given(googleTranslator.translate(vocabulary.word(), targetLanguage, sourceLanguage, options))
        .willReturn(emptyGtResult);

    var actual = ankiConverterService.convert(vocabulary, sourceLanguage, targetLanguage, options);

    assertThat(actual).isEmpty();

    Mockito.verify(ankiDataFabric, times(0))
        .createAnkiData(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any());
  }

  @DisplayName("convert returns card when google translate has no translation but dictionary has the word")
  @Test
  void convertNoTranslationButDictionaryHasWordReturnsCard() {

    var sourceLanguage = "en";
    var targetLanguage = "whatever";
    List<String> options = Stream.of("t", "md", "at", "rm").toList();

    List<Word> daResult = getWords(false);
    var vocabulary = getOneVocab();
    var emptyGtResult = new GoogleTranslation("transcription");
    var ankiData = getOneFromGoogleTranslate(vocabulary, emptyGtResult);

    given(externalApiProperties.isDictionaryApiEnabled()).willReturn(true);
    given(dictionaryService.define(vocabulary.word())).willReturn(daResult);
    given(googleTranslator.translate(vocabulary.word(), targetLanguage, sourceLanguage, options))
        .willReturn(emptyGtResult);
    given(
            ankiDataFabric.createAnkiData(
                vocabulary, emptyGtResult, daResult, FreeDictionaryWord.emptyWord()))
        .willReturn(ankiData);

    var actual = ankiConverterService.convert(vocabulary, sourceLanguage, targetLanguage, options);

    assertThat(actual).contains(ankiData);

    Mockito.verify(ankiDataFabric, times(1))
        .createAnkiData(vocabulary, emptyGtResult, daResult, FreeDictionaryWord.emptyWord());
  }

  @DisplayName("convert propagates google translate web client exception instead of npe")
  @Test
  void convertGoogleTranslateRequestExceptionPropagates() {

    var sourceLanguage = "en";
    var targetLanguage = "whatever";
    List<String> options = Stream.of("t").toList();
    var vocabulary = getOneVocab();

    given(externalApiProperties.isDictionaryApiEnabled()).willReturn(true);
    given(dictionaryService.define(vocabulary.word()))
        .willReturn(Collections.singletonList(Word.emptyWord()));

    var exception =
        new WebClientRequestException(
            new RuntimeException("Failed to resolve 'translate.googleapis.com'"),
            HttpMethod.GET,
            java.net.URI.create("http://localhost"),
            HttpHeaders.EMPTY);
    given(googleTranslator.translate(vocabulary.word(), targetLanguage, sourceLanguage, options))
        .willThrow(exception);

    org.assertj.core.api.Assertions.assertThatThrownBy(
            () ->
                ankiConverterService.convert(vocabulary, sourceLanguage, targetLanguage, options))
        .hasStackTraceContaining("Failed to resolve 'translate.googleapis.com'")
        .isNotInstanceOf(NullPointerException.class);
  }

  private AnkiData getOneFromGoogleTranslate(Vocabulary vocabulary, GoogleTranslation gtResult) {

    return AnkiData.builder()
        .book(vocabulary.title().name())
        .translations(gtResult.getTranslations())
        .meanings(
            gtResult.getDefinitions().stream()
                .map(
                    gtd ->
                        new Meaning(
                            gtd.type(),
                            Collections.singletonList(
                                new ru.dankoy.korvotoanki.core.domain.anki.Definition(
                                    gtd.info(), null, new ArrayList<>(), new ArrayList<>())),
                            new ArrayList<>(),
                            new ArrayList<>()))
                .toList())
        .myExample(vocabulary.prevContext() + vocabulary.word() + vocabulary.nextContext())
        .transcription(gtResult.getTranscription())
        .build();
  }

  private GoogleTranslation getOneGt() {

    var gtResult = new GoogleTranslation("transcription");
    gtResult.getDefinitions().add(new Definition("type", "info", null, null));
    gtResult.getTranslations().add("tr1");

    return gtResult;
  }

  private Vocabulary getOneVocab() {

    return new Vocabulary(
        "word", new Title(1L, "title1", 1L), 1L, 1L, 1L, 1L, "prev_context", "next_context", 0L);
  }

  private List<Word> getWords(boolean isEmpty) {

    if (isEmpty) {
      return Collections.singletonList(Word.emptyWord());
    } else {

      return Stream.of(
              new Word(
                  "data",
                  "phonetic",
                  Stream.of(new Phonetics("text", "audio", "source")).toList(),
                  Stream.of(
                          new ru.dankoy.korvotoanki.core.domain.dictionaryapi.Meaning(
                              "ps",
                              Stream.of(
                                      new ru.dankoy.korvotoanki.core.domain.dictionaryapi
                                          .Definition(
                                          "info",
                                          Stream.of("synonym1").toList(),
                                          Stream.of("antonym1").toList(),
                                          "example"))
                                  .toList(),
                              Stream.of("synonym1").toList(),
                              Stream.of("antonym1").toList()))
                      .toList()))
          .toList();
    }
  }
}
