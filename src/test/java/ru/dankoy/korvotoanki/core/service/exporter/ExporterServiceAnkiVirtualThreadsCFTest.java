package ru.dankoy.korvotoanki.core.service.exporter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.times;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ru.dankoy.korvotoanki.config.appprops.FilesParams;
import ru.dankoy.korvotoanki.config.appprops.FilesProperties;
import ru.dankoy.korvotoanki.core.domain.Title;
import ru.dankoy.korvotoanki.core.domain.Vocabulary;
import ru.dankoy.korvotoanki.core.domain.anki.AnkiData;
import ru.dankoy.korvotoanki.core.domain.anki.Meaning;
import ru.dankoy.korvotoanki.core.domain.googletranslation.Definition;
import ru.dankoy.korvotoanki.core.domain.googletranslation.GoogleTranslation;
import ru.dankoy.korvotoanki.core.service.converter.AnkiConverterService;
import ru.dankoy.korvotoanki.core.service.converter.AnkiConverterServiceCompletableFuture;
import ru.dankoy.korvotoanki.core.service.datetimeprovider.DateTimeProviderImpl;
import ru.dankoy.korvotoanki.core.service.filenameformatter.FileNameFormatterService;
import ru.dankoy.korvotoanki.core.service.filenameformatter.FileNameFormatterServiceImpl;
import ru.dankoy.korvotoanki.core.service.fileprovider.FileProviderService;
import ru.dankoy.korvotoanki.core.service.fileprovider.FileProviderServiceImpl;
import ru.dankoy.korvotoanki.core.service.io.IOService;
import ru.dankoy.korvotoanki.core.service.io.IOServiceFile;
import ru.dankoy.korvotoanki.core.service.state.StateService;
import ru.dankoy.korvotoanki.core.service.state.StateServiceImpl;
import ru.dankoy.korvotoanki.core.service.templatecreator.TemplateCreatorService;
import ru.dankoy.korvotoanki.core.service.templatecreator.TemplateCreatorServiceImpl;
import ru.dankoy.korvotoanki.core.service.title.TitleService;
import ru.dankoy.korvotoanki.core.service.vocabulary.VocabularyService;
import ru.dankoy.korvotoanki.core.service.vocabulary.VocabularyServiceJdbc;

@DisplayName("Test ExporterServiceAnkiVirtualThreadsCF ")
@SpringBootTest(
    classes = {
      VocabularyServiceJdbc.class,
      AnkiConverterServiceCompletableFuture.class,
      TemplateCreatorServiceImpl.class,
      FilesParams.class,
      StateServiceImpl.class,
      IOServiceFile.class,
      ExporterServiceAnkiVirtualThreadsCF.class,
      FileProviderServiceImpl.class,
      FileNameFormatterServiceImpl.class,
      DateTimeProviderImpl.class
    },
    properties = {"korvo-to-anki.async-type=vtcf", "korvo-to-anki.async=true"})
@ExtendWith(MockitoExtension.class)
class ExporterServiceAnkiVirtualThreadsCFTest {

  @MockitoBean private VocabularyService vocabularyService;

  @MockitoBean private AnkiConverterService ankiConverterService;

  @MockitoBean private TemplateCreatorService templateCreatorService;

  @MockitoBean private FilesProperties filesProperties;

  @Mock private IOService ioService; // prototype

  @MockitoBean private StateService stateService;

  @MockitoBean private TitleService titleService;

  @MockitoBean private FileProviderService fileProviderService;

  @MockitoBean private FileNameFormatterService fileNameFormatterServiceImpl;

  @InjectMocks @Autowired private ExporterServiceAnkiVirtualThreadsCF exporterServiceAnkiVTCF;

  @MockitoBean private Function<String, IOService> ioServiceFileFactory;

  @DisplayName("export one word without state")
  @Test
  void exportOneWordWithoutState() {

    var templ = "templ";
    List<Vocabulary> vocabularies = correctVocabularies();
    var sourceLanguage = "en";
    var targetLanguage = "ru";
    List<String> options = Stream.of("t").toList();

    var ankiData = getOneFromGoogleTranslate(vocabularies.get(0), getOneGt());

    given(ankiConverterService.convert(any(), eq(sourceLanguage), eq(targetLanguage), eq(options)))
        .willReturn(Optional.of(ankiData));
    given(vocabularyService.getAll()).willReturn(vocabularies);
    given(stateService.filterState(vocabularies)).willReturn(vocabularies);
    given(templateCreatorService.create(any())).willReturn(templ);
    doNothing().when(ioService).print(any());
    doNothing().when(stateService).saveState(vocabularies);
    given(ioServiceFileFactory.apply(anyString())).willReturn(ioService);
    given(filesProperties.getExportFileName()).willReturn("name");

    exporterServiceAnkiVTCF.export(sourceLanguage, targetLanguage, options, List.of());

    Mockito.verify(vocabularyService, times(1)).getAll();
    Mockito.verify(stateService, times(1)).filterState(vocabularies);
    Mockito.verify(stateService, times(1)).saveState(vocabularies);
    Mockito.verify(templateCreatorService, times(1)).create(any());
    Mockito.verify(ioService, times(1)).print(any());
  }

  @DisplayName("export one word filtered by book")
  @Test
  void exportOneWordFilteredByBook() {

    var templ = "templ";
    List<Vocabulary> vocabularies = correctVocabularies();
    var sourceLanguage = "en";
    var targetLanguage = "ru";
    List<String> options = Stream.of("t").toList();
    List<String> books = List.of("Title1");
    var titles = List.of(new Title(1L, "Title1", 1L));

    var ankiData = getOneFromGoogleTranslate(vocabularies.get(0), getOneGt());

    given(ankiConverterService.convert(any(), eq(sourceLanguage), eq(targetLanguage), eq(options)))
        .willReturn(Optional.of(ankiData));
    given(titleService.getAllByNames(books)).willReturn(titles);
    given(vocabularyService.getByTitles(titles)).willReturn(vocabularies);
    given(stateService.filterState(vocabularies)).willReturn(vocabularies);
    given(templateCreatorService.create(any())).willReturn(templ);
    doNothing().when(ioService).print(any());
    doNothing().when(stateService).saveState(vocabularies);
    given(ioServiceFileFactory.apply(anyString())).willReturn(ioService);
    given(filesProperties.getExportFileName()).willReturn("name");

    exporterServiceAnkiVTCF.export(sourceLanguage, targetLanguage, options, books);

    Mockito.verify(vocabularyService, times(0)).getAll();
    Mockito.verify(titleService, times(1)).getAllByNames(books);
    Mockito.verify(vocabularyService, times(1)).getByTitles(titles);
    Mockito.verify(stateService, times(1)).filterState(vocabularies);
    Mockito.verify(stateService, times(1)).saveState(vocabularies);
    Mockito.verify(templateCreatorService, times(1)).create(any());
    Mockito.verify(ioService, times(1)).print(any());
  }

  @DisplayName("export one word with state")
  @Test
  void exportOneWordWithState() {

    var templ = "templ";
    List<Vocabulary> vocabularies = correctVocabularies();
    var sourceLanguage = "en";
    var targetLanguage = "ru";
    List<String> options = Stream.of("t").toList();

    var ankiData = getOneFromGoogleTranslate(vocabularies.get(0), getOneGt());

    given(ankiConverterService.convert(any(), eq(sourceLanguage), eq(targetLanguage), eq(options)))
        .willReturn(Optional.of(ankiData));
    given(vocabularyService.getAll()).willReturn(vocabularies);
    given(stateService.filterState(vocabularies)).willReturn(Collections.emptyList());
    given(templateCreatorService.create(any())).willReturn(templ);
    doNothing().when(stateService).saveState(vocabularies);

    exporterServiceAnkiVTCF.export(sourceLanguage, targetLanguage, options, List.of());

    Mockito.verify(vocabularyService, times(1)).getAll();
    Mockito.verify(stateService, times(1)).filterState(vocabularies);
    Mockito.verify(stateService, times(0)).saveState(vocabularies);
    Mockito.verify(templateCreatorService, times(0)).create(any());
    Mockito.verify(ioService, times(0)).print(any());
  }

  @DisplayName("counter should reset on each export")
  @Test
  void counterShouldResetOnEachExport() {

    var templ = "templ";
    List<Vocabulary> vocabularies =
        Stream.generate(this::correctVocabularies).limit(120).flatMap(Collection::stream).toList();
    var sourceLanguage = "en";
    var targetLanguage = "ru";
    List<String> options = Stream.of("t").toList();

    var ankiData = getOneFromGoogleTranslate(vocabularies.get(0), getOneGt());

    given(ankiConverterService.convert(any(), eq(sourceLanguage), eq(targetLanguage), eq(options)))
        .willReturn(Optional.of(ankiData));
    given(vocabularyService.getAll()).willReturn(vocabularies);
    given(stateService.filterState(vocabularies)).willReturn(vocabularies);
    given(templateCreatorService.create(any())).willReturn(templ);
    doNothing().when(ioService).print(any());
    doNothing().when(stateService).saveState(vocabularies);
    given(ioServiceFileFactory.apply(anyString())).willReturn(ioService);
    given(filesProperties.getExportFileName()).willReturn("name");

    var logger = (Logger) LoggerFactory.getLogger(ExporterServiceAnkiVirtualThreadsCF.class);
    var listAppender = new ListAppender<ILoggingEvent>();
    listAppender.start();
    logger.addAppender(listAppender);
    try {
      exporterServiceAnkiVTCF.export(sourceLanguage, targetLanguage, options, List.of());
      exporterServiceAnkiVTCF.export(sourceLanguage, targetLanguage, options, List.of());
    } finally {
      logger.detachAppender(listAppender);
    }

    var messages = listAppender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();

    // 120 words per export, step 30. Each export should log progress starting from 0
    assertThat(Collections.frequency(messages, "processed - 30")).isEqualTo(2);
    assertThat(Collections.frequency(messages, "processed - 60")).isEqualTo(2);
    assertThat(Collections.frequency(messages, "processed - 90")).isEqualTo(2);
    assertThat(messages).doesNotContain("processed - 120", "processed - 150");
  }

  @DisplayName("failed word doesn't abort the export and is left out of the state")
  @Test
  void exportFailedWordDoesNotAbortExport() {

    var templ = "templ";
    var title = new Title(1L, "Title1", 1L);
    var failedVocabulary =
        new Vocabulary("failed", title, 1695239837, 1695239837, 1695240137, 0, null, null, 0);
    var successfulVocabulary =
        new Vocabulary("success", title, 1695239837, 1695239837, 1695240137, 0, null, null, 0);
    List<Vocabulary> vocabularies = List.of(failedVocabulary, successfulVocabulary);
    var sourceLanguage = "en";
    var targetLanguage = "ru";
    List<String> options = Stream.of("t").toList();

    var ankiData = getOneFromGoogleTranslate(successfulVocabulary, getOneGt());

    given(
            ankiConverterService.convert(
                eq(failedVocabulary), eq(sourceLanguage), eq(targetLanguage), eq(options)))
        .willThrow(new RuntimeException("google is throttling"));
    given(
            ankiConverterService.convert(
                eq(successfulVocabulary), eq(sourceLanguage), eq(targetLanguage), eq(options)))
        .willReturn(Optional.of(ankiData));
    given(vocabularyService.getAll()).willReturn(vocabularies);
    given(stateService.filterState(vocabularies)).willReturn(vocabularies);
    given(templateCreatorService.create(any())).willReturn(templ);
    doNothing().when(ioService).print(any());
    given(ioServiceFileFactory.apply(anyString())).willReturn(ioService);
    given(filesProperties.getExportFileName()).willReturn("name");

    exporterServiceAnkiVTCF.export(sourceLanguage, targetLanguage, options, List.of());

    // the successful word is exported and saved to the state, the failed one is not
    Mockito.verify(ioService, times(1)).print(any());
    Mockito.verify(stateService, times(1)).saveState(List.of(successfulVocabulary));
  }

  @DisplayName("skipped word is saved to the state but no file is printed")
  @Test
  void exportSkippedWordSavedToStateButNotPrinted() {

    List<Vocabulary> vocabularies = correctVocabularies();
    var sourceLanguage = "en";
    var targetLanguage = "ru";
    List<String> options = Stream.of("t").toList();

    given(ankiConverterService.convert(any(), eq(sourceLanguage), eq(targetLanguage), eq(options)))
        .willReturn(Optional.empty());
    given(vocabularyService.getAll()).willReturn(vocabularies);
    given(stateService.filterState(vocabularies)).willReturn(vocabularies);

    exporterServiceAnkiVTCF.export(sourceLanguage, targetLanguage, options, List.of());

    // nothing to print, but the skipped word is saved to the state to not be re-fetched
    Mockito.verify(templateCreatorService, times(0)).create(any());
    Mockito.verify(ioService, times(0)).print(any());
    Mockito.verify(stateService, times(1)).saveState(vocabularies);
  }

  private List<Vocabulary> correctVocabularies() {

    var title = new Title(1L, "Title1", 1L);

    return Stream.of(
            new Vocabulary("word", title, 1695239837, 1695239837, 1695240137, 0, null, null, 0))
        .toList();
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
}
