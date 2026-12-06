package ru.dankoy.korvotoanki.core.service.dictionaryapi;

import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import io.github.resilience4j.retry.annotation.Retry;
import java.net.URI;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import okhttp3.HttpUrl;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import ru.dankoy.korvotoanki.config.appprops.DictionaryApiProperties;
import ru.dankoy.korvotoanki.core.domain.dictionaryapi.Word;
import ru.dankoy.korvotoanki.core.exceptions.DictionaryApiException;
import ru.dankoy.korvotoanki.core.exceptions.TooManyRequestsException;

@ConditionalOnProperty(prefix = "korvo-to-anki", value = "http-client", havingValue = "web-client")
@Slf4j
@RequiredArgsConstructor
@Service
public class DictionaryServiceWebClient implements DictionaryService {

  private static final int MAX_ERROR_BODY_LENGTH = 200;

  private final WebClient webClient;

  private final DictionaryApiProperties dictionaryApiProperties;

  @Retry(name = "dictionary-api")
  @RateLimiter(name = "dictionary-api")
  @Cacheable(cacheManager = "cacheManager", value = "dictionaryApi", key = "#word")
  @Override
  public List<Word> define(String word) {

    var url =
        Objects.requireNonNull(HttpUrl.parse(dictionaryApiProperties.getDictionaryApiUrl() + word))
            .newBuilder()
            .build()
            .toString();

    return webClient
        .get()
        .uri(URI.create(url))
        .retrieve()
        .onRawStatus(status -> status == 429, this::handleTooManyRequestsError)
        .onStatus(HttpStatusCode::isError, this::handleAnyResponseError)
        .bodyToFlux(Word.class)
        .defaultIfEmpty(Word.emptyWord())
        .collectList()
        .block();
  }

  private Mono<? extends Throwable> handleTooManyRequestsError(ClientResponse clientResponse) {
    return Mono.error(new TooManyRequestsException("Too many requests to dictionaryapi"));
  }

  private Mono<? extends Throwable> handleAnyResponseError(ClientResponse clientResponse) {
    return clientResponse
        .bodyToMono(String.class)
        .defaultIfEmpty("")
        .flatMap(
            body ->
                Mono.error(
                    new DictionaryApiException(clientResponse.statusCode(), abbreviate(body))));
  }

  private static String abbreviate(String body) {
    return body.length() <= MAX_ERROR_BODY_LENGTH
        ? body
        : body.substring(0, MAX_ERROR_BODY_LENGTH) + "...";
  }

  // public List<Word> fallback(String word, Exception ex) {
  //   // this method is always called by resilience4j even if it ignores exception in
  // configuration.
  //   log.warn(String.format("Fallback to empty word after retry exhaust for - %s", word));
  //   return List.of(Word.emptyWord());
  // }
}
