package ru.dankoy.korvotoanki.core.service.exporter;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Service;
import ru.dankoy.korvotoanki.config.appprops.FilesProperties;
import ru.dankoy.korvotoanki.core.domain.Vocabulary;
import ru.dankoy.korvotoanki.core.domain.anki.AnkiData;
import ru.dankoy.korvotoanki.core.service.converter.AnkiConverterService;
import ru.dankoy.korvotoanki.core.service.io.IOService;
import ru.dankoy.korvotoanki.core.service.state.StateService;
import ru.dankoy.korvotoanki.core.service.templatecreator.TemplateCreatorService;
import ru.dankoy.korvotoanki.core.service.title.TitleService;
import ru.dankoy.korvotoanki.core.service.vocabulary.VocabularyService;

@ConditionalOnExpression("${korvo-to-anki.async} and '${korvo-to-anki.async-type}'.equals('vtcf')")
@Slf4j
@Service
@RequiredArgsConstructor
public class ExporterServiceAnkiVirtualThreadsCF implements ExporterService {

  private static final int STEP_SIZE = 30;
  private final AtomicInteger atomicInteger = new AtomicInteger(0);
  private final VocabularyService vocabularyService;
  private final AnkiConverterService ankiConverterService;
  private final TemplateCreatorService templateCreatorService;
  private final FilesProperties filesProperties;
  private final StateService sqliteStateService;
  private final Function<String, IOService> ioServiceFileFactory;
  private final TitleService titleService;

  @Override
  public void export(
      String sourceLanguage, String targetLanguage, List<String> options, List<String> books) {

    atomicInteger.set(0);

    List<AnkiData> ankiDataList = new CopyOnWriteArrayList<>();
    List<Vocabulary> successfulVocabularies = new CopyOnWriteArrayList<>();
    List<Vocabulary> skippedVocabularies = new CopyOnWriteArrayList<>();
    List<Vocabulary> failedVocabularies = new CopyOnWriteArrayList<>();

    List<Vocabulary> vocabulariesFull =
        books.isEmpty()
            ? vocabularyService.getAll()
            : vocabularyService.getByTitles(titleService.getAllByNames(books));
    List<Vocabulary> filtered = sqliteStateService.filterState(vocabulariesFull);

    var virtualThreadsExecutorService = Executors.newVirtualThreadPerTaskExecutor();

    try {

      if (!filtered.isEmpty()) {

        List<CompletableFuture<Void>> completableFutures = new ArrayList<>();

        for (Vocabulary vocabulary : filtered) {

          completableFutures.add(
              CompletableFuture.supplyAsync(
                      () -> asyncFunc(vocabulary, sourceLanguage, targetLanguage, options),
                      virtualThreadsExecutorService)
                  // handle instead of whenComplete - whenComplete passes the original exception
                  // through and allOf would still fail fast
                  .handle(
                      (res, ex) -> {
                        if (ex != null) {
                          // a failed word doesn't abort the export - it is reported and
                          // left out of the state, so the next run picks it up
                          log.error("Couldn't export word: {}", vocabulary.word(), ex);
                          failedVocabularies.add(vocabulary);
                        } else if (res.isEmpty()) {
                          skippedVocabularies.add(vocabulary);
                        } else {
                          ankiDataList.add(res.get());
                          successfulVocabularies.add(vocabulary);
                        }
                        var i = atomicInteger.getAndIncrement();
                        if (i != 0 && i % STEP_SIZE == 0) {
                          log.info("processed - {}", i);
                        }
                        return null;
                      }));
        }

        // wait till export is finished
        CompletableFuture.allOf(
                completableFutures.toArray(new CompletableFuture[completableFutures.size()]))
            .join();

        // state is saved only for actually processed words: exported + skipped. Failed words
        // are not saved, so they are retried on the next run
        List<Vocabulary> processedVocabularies =
            new ArrayList<>(successfulVocabularies);
        processedVocabularies.addAll(skippedVocabularies);

        if (!ankiDataList.isEmpty()) {

          var ioService = ioServiceFileFactory.apply(filesProperties.getExportFileName());

          // prepare cf for printing the template
          CompletableFuture<String> template =
              CompletableFuture.supplyAsync(
                  () -> templateCreatorService.create(ankiDataList), virtualThreadsExecutorService);

          // run all of the futures in parallel
          CompletableFuture.allOf(
                  CompletableFuture.runAsync(
                      () -> ioService.print(template.join()), virtualThreadsExecutorService),
                  CompletableFuture.runAsync(
                      () -> sqliteStateService.saveState(processedVocabularies),
                      virtualThreadsExecutorService))
              .join();

        } else if (!processedVocabularies.isEmpty()) {
          // nothing to print but the state still has to be saved
          sqliteStateService.saveState(processedVocabularies);
        }

        log.info(
            "Exported: {}, skipped: {}, failed: {}",
            successfulVocabularies.size(),
            skippedVocabularies.size(),
            failedVocabularies.size());
        if (!skippedVocabularies.isEmpty()) {
          log.info(
              "Skipped words (no data in any source): {}",
              skippedVocabularies.stream().map(Vocabulary::word).toList());
        }
        if (!failedVocabularies.isEmpty()) {
          log.warn(
              "Failed words (will be retried on the next run): {}",
              failedVocabularies.stream().map(Vocabulary::word).toList());
        }

      } else {
        log.info("State is the same as database. Export is not necessary.");
      }

    } finally {
      virtualThreadsExecutorService.shutdownNow();
    }
  }

  private Optional<AnkiData> asyncFunc(
      Vocabulary vocabulary, String sourceLanguage, String targetLanguage, List<String> options) {
    var ankiData =
        ankiConverterService.convert(vocabulary, sourceLanguage, targetLanguage, options);
    ankiData.ifPresentOrElse(
        data ->
            log.info(
                "Thread {} obtained new anki for word {}",
                Thread.currentThread().toString(),
                data.getWord()),
        () ->
            log.info(
                "Thread {} skipped word {} - no data in any source",
                Thread.currentThread().toString(),
                vocabulary.word()));
    return ankiData;
  }
}
