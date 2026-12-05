package ru.dankoy.korvotoanki.core.service.exporter;

import java.util.ArrayList;
import java.util.List;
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

@ConditionalOnExpression(
    "${korvo-to-anki.async} and '${korvo-to-anki.async-type}'.equals('completable_future')")
@Slf4j
@Service
@RequiredArgsConstructor
public class ExporterServiceAnkiCompletableFuture implements ExporterService {

  private static final int STEP_SIZE = 30;
  private static final int THREADS = 2;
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

    var fixedThreadPool = Executors.newFixedThreadPool(THREADS);

    try {

      if (!filtered.isEmpty()) {

        CompletableFuture<Void> concurrentExportAllOf;

        if (filtered.size() < THREADS) {

          CompletableFuture<Void> future1 =
              CompletableFuture.runAsync(
                  () ->
                      asyncFunc(
                          ankiDataList,
                          successfulVocabularies,
                          skippedVocabularies,
                          failedVocabularies,
                          filtered,
                          sourceLanguage,
                          targetLanguage,
                          options),
                  fixedThreadPool);

          concurrentExportAllOf = CompletableFuture.allOf(future1);

        } else {

          List<Vocabulary> oneV = filtered.subList(0, filtered.size() / 2);
          List<Vocabulary> twoV = filtered.subList((filtered.size() / 2), filtered.size());

          CompletableFuture<Void> future1 =
              CompletableFuture.runAsync(
                  () ->
                      asyncFunc(
                          ankiDataList,
                          successfulVocabularies,
                          skippedVocabularies,
                          failedVocabularies,
                          oneV,
                          sourceLanguage,
                          targetLanguage,
                          options),
                  fixedThreadPool);
          CompletableFuture<Void> future2 =
              CompletableFuture.runAsync(
                  () ->
                      asyncFunc(
                          ankiDataList,
                          successfulVocabularies,
                          skippedVocabularies,
                          failedVocabularies,
                          twoV,
                          sourceLanguage,
                          targetLanguage,
                          options),
                  fixedThreadPool);
          concurrentExportAllOf = CompletableFuture.allOf(future1, future2);
        }

        // wait till export is finished
        concurrentExportAllOf.join();

        // state is saved only for actually processed words: exported + skipped. Failed words
        // are not saved, so they are retried on the next run
        List<Vocabulary> processedVocabularies = new ArrayList<>(successfulVocabularies);
        processedVocabularies.addAll(skippedVocabularies);

        if (!ankiDataList.isEmpty()) {

          var ioService = ioServiceFileFactory.apply(filesProperties.getExportFileName());

          // prepare cf for printing the template
          CompletableFuture<String> template =
              CompletableFuture.supplyAsync(
                  () -> templateCreatorService.create(ankiDataList), fixedThreadPool);

          // run all of the futures in parallel
          CompletableFuture.allOf(
                  CompletableFuture.runAsync(
                      () -> ioService.print(template.join()), fixedThreadPool),
                  CompletableFuture.runAsync(
                      () -> sqliteStateService.saveState(processedVocabularies), fixedThreadPool))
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
      fixedThreadPool.shutdownNow();
    }
  }

  private void asyncFunc(
      List<AnkiData> ankiDataList,
      List<Vocabulary> successfulVocabularies,
      List<Vocabulary> skippedVocabularies,
      List<Vocabulary> failedVocabularies,
      List<Vocabulary> vocabularies,
      String sourceLanguage,
      String targetLanguage,
      List<String> options) {
    for (Vocabulary v : vocabularies) {
      var i = atomicInteger.getAndIncrement();
      // sleep is not necessary anymore since rate limiter for dictionary api is
      // implemented
      if (i != 0 && i % STEP_SIZE == 0) {
        log.info("processed - {}", i);
      }
      try {
        var ankiData = ankiConverterService.convert(v, sourceLanguage, targetLanguage, options);
        ankiData.ifPresentOrElse(
            data -> {
              log.info(
                  "Thread {} obtained new anki for word {}",
                  Thread.currentThread().getName(),
                  data.getWord());
              ankiDataList.add(data);
              successfulVocabularies.add(v);
            },
            () -> {
              log.info(
                  "Thread {} skipped word {} - no data in any source",
                  Thread.currentThread().getName(),
                  v.word());
              skippedVocabularies.add(v);
            });
      } catch (Exception e) {
        // a failed word doesn't abort the export - it is reported and left out of the
        // state, so the next run picks it up
        log.error("Couldn't export word: {}", v.word(), e);
        failedVocabularies.add(v);
      }
    }
  }
}
