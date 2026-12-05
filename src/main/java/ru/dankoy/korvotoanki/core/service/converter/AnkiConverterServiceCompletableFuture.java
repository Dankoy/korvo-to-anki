package ru.dankoy.korvotoanki.core.service.converter;

import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import ru.dankoy.korvotoanki.config.Languages;
import ru.dankoy.korvotoanki.config.appprops.ExternalApiProperties;
import ru.dankoy.korvotoanki.core.domain.Vocabulary;
import ru.dankoy.korvotoanki.core.domain.anki.AnkiData;
import ru.dankoy.korvotoanki.core.domain.dictionaryapi.Word;
import ru.dankoy.korvotoanki.core.domain.freedic.FreeDictionaryWord;
import ru.dankoy.korvotoanki.core.domain.googletranslation.GoogleTranslation;
import ru.dankoy.korvotoanki.core.exceptions.DictionaryApiException;
import ru.dankoy.korvotoanki.core.exceptions.FreeDictionaryApiException;
import ru.dankoy.korvotoanki.core.exceptions.GoogleTranslatorException;
import ru.dankoy.korvotoanki.core.fabric.anki.AnkiDataFabric;
import ru.dankoy.korvotoanki.core.service.dictionaryapi.DictionaryService;
import ru.dankoy.korvotoanki.core.service.freedic.FreeDictionaryService;
import ru.dankoy.korvotoanki.core.service.googletrans.GoogleTranslator;

@ConditionalOnExpression(
    """
        (${korvo-to-anki.async} and '${korvo-to-anki.async-type}'.equals('completable_future'))
        or
        (${korvo-to-anki.async} and '${korvo-to-anki.async-type}'.equals('vtcf'))
    """)
@Slf4j
@Service
@RequiredArgsConstructor
public class AnkiConverterServiceCompletableFuture implements AnkiConverterService {

  private final DictionaryService dictionaryService;
  private final GoogleTranslator googleTranslator;
  private final AnkiDataFabric ankiDataFabric;
  private final ExternalApiProperties externalApiProperties;
  private final ExecutorService ankiConverterTaskExecutor;

  // not injected directly - the only implementation is based on WebClient, so the bean doesn't
  // exist in the deprecated ok-http mode
  private final ObjectProvider<FreeDictionaryService> freeDictionaryServiceProvider;

  public Optional<AnkiData> convert(
      Vocabulary vocabulary, String sourceLanguage, String targetLanguage, List<String> options) {

    var isDictionaryApiEnabled = externalApiProperties.isDictionaryApiEnabled();
    var isFreeDictionaryApiEnabled = externalApiProperties.isFreeDictionaryApiEnabled();
    var isEnglish = sourceLanguage.equals(Languages.EN.name().toLowerCase());
    var isAuto = sourceLanguage.equals(Languages.AUTO.name().toLowerCase());
    var freeDictionaryService = freeDictionaryServiceProvider.getIfAvailable();

    log.debug(String.format("Working with word: '%s'", vocabulary.word()));

    // ignore auto source language because won't know the defined language. Look up
    // for Tika Language Detection
    var cf1 =
        CompletableFuture.supplyAsync(
                () -> {
                  if (isDictionaryApiEnabled && isEnglish)
                    return dictionaryService.define(vocabulary.word());
                  else return Collections.singletonList(Word.emptyWord());
                },
                ankiConverterTaskExecutor)
            .handle(
                (result, ex) -> {
                  log.atDebug()
                      .setMessage("Handle exception for word {}: {}")
                      .addArgument(vocabulary.word())
                      .addArgument(ex)
                      .log();
                  if (ex == null) {
                    return result;
                  }
                  var cause = ex.getCause();
                  if (cause instanceof DictionaryApiException dae && dae.isNotFound()) {
                    log.info(
                        "Word '{}' is not found in dictionaryapi.dev", vocabulary.word());
                    return Collections.singletonList(Word.emptyWord());
                  }
                  if (cause instanceof DictionaryApiException
                      || cause instanceof RequestNotPermitted
                      || cause instanceof WebClientResponseException
                      || cause instanceof WebClientRequestException) {
                    log.warn(
                        String.format(
                            "Couldn't get definition from dictionaryapi.dev for '%s' with cause"
                                + " '%s'. Fallback to empty word.",
                            vocabulary.word(), cause.getMessage()));
                    return Collections.singletonList(Word.emptyWord());
                  }
                  return result;
                });

    var cf2 =
        CompletableFuture.supplyAsync(
                () ->
                    googleTranslator.translate(
                        vocabulary.word(), targetLanguage, sourceLanguage, options),
                ankiConverterTaskExecutor)
            .handle(
                (result, ex) -> {
                  // it wraps exceptions in CompletionException
                  if (ex != null) {
                    var cause = Objects.nonNull(ex.getCause()) ? ex.getCause() : ex;
                    log.error(
                        String.format(
                            "Couldn't translate '%s' from %s to %s - %s",
                            vocabulary.word(), sourceLanguage, targetLanguage,
                            cause.getMessage()));
                    // rethrow the real cause (google translator or web client exception after
                    // exhausted retries) - returning null here would NPE downstream
                    throw cause instanceof RuntimeException re
                        ? re
                        : new CompletionException(cause);
                  }
                  return result;
                });

    var cf3 =
        CompletableFuture.supplyAsync(
                () -> {
                  // freedictionaryapi works with any language, not only english, so it is
                  // skipped only when the source language is unknown (auto)
                  if (isFreeDictionaryApiEnabled
                      && !isAuto
                      && Objects.nonNull(freeDictionaryService))
                    return freeDictionaryService.define(vocabulary.word(), sourceLanguage);
                  else return FreeDictionaryWord.emptyWord();
                },
                ankiConverterTaskExecutor)
            .handle(
                (result, ex) -> {
                  log.atDebug()
                      .setMessage("Handle exception for word {}: {}")
                      .addArgument(vocabulary.word())
                      .addArgument(ex)
                      .log();
                  if (ex == null) {
                    return result;
                  }
                  var cause = ex.getCause();
                  if (cause instanceof FreeDictionaryApiException fdae && fdae.isNotFound()) {
                    log.info(
                        "Word '{}' is not found in freedictionaryapi.com", vocabulary.word());
                    return FreeDictionaryWord.emptyWord();
                  }
                  if (cause instanceof FreeDictionaryApiException
                      || cause instanceof DictionaryApiException
                      || cause instanceof RequestNotPermitted
                      || cause instanceof WebClientResponseException
                      || cause instanceof WebClientRequestException) {
                    log.warn(
                        String.format(
                            "Couldn't get definition from freedictionaryapi.com for '%s' with cause"
                                + " '%s'. Fallback to empty word.",
                            vocabulary.word(), cause.getMessage()));
                    return FreeDictionaryWord.emptyWord();
                  }
                  return result;
                });

    return CompletableFuture.allOf(cf1, cf2, cf3)
        .thenApply(
            ignored -> {
              var gtResult = cf2.join();
              if (Objects.nonNull(gtResult.getPossibleMistake())) {
                log.info(
                    String.format(
                        "Google translate found possible mistake for '%s'. Maybe you meant '%s'",
                        vocabulary.word(), gtResult.getPossibleMistake()));
              }
              var daResult = cf1.join();
              var fdResult = cf3.join();
              if (isNoData(gtResult, daResult, fdResult)) {
                log.info(
                    "Skipped '{}' - no data in any source (google translate has no translation"
                        + " and dictionaries have no entry)",
                    vocabulary.word());
                return Optional.<AnkiData>empty();
              }
              return Optional.of(ankiDataFabric.createAnkiData(vocabulary, gtResult, daResult, fdResult));
            })
        .join();
  }

  // garbage tokens (ocr junk, typos) are not present in any source, while a real but rare word
  // missing in google translate is still present in at least one dictionary
  private boolean isNoData(
      GoogleTranslation gtResult, List<Word> daResult, FreeDictionaryWord fdResult) {
    var noTranslation = gtResult.getTranslations().isEmpty();
    var noDictionaryApiData =
        daResult == null
            || daResult.stream()
                .allMatch(
                    w -> w == null || w.getMeanings() == null || w.getMeanings().isEmpty());
    var noFreeDictionaryData =
        fdResult == null || fdResult.getEntries() == null || fdResult.getEntries().isEmpty();
    return noTranslation && noDictionaryApiData && noFreeDictionaryData;
  }
}
