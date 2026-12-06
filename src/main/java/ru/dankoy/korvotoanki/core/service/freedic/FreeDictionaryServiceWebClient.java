package ru.dankoy.korvotoanki.core.service.freedic;

import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import io.github.resilience4j.retry.annotation.Retry;
import java.net.URI;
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
import ru.dankoy.korvotoanki.config.appprops.FreeDictionaryApiProperties;
import ru.dankoy.korvotoanki.core.domain.freedic.FreeDictionaryWord;
import ru.dankoy.korvotoanki.core.exceptions.FreeDictionaryApiException;
import ru.dankoy.korvotoanki.core.exceptions.TooManyRequestsException;

@ConditionalOnProperty(prefix = "korvo-to-anki", value = "http-client", havingValue = "web-client")
@Slf4j
@RequiredArgsConstructor
@Service
public class FreeDictionaryServiceWebClient implements FreeDictionaryService {

  private static final int MAX_ERROR_BODY_LENGTH = 200;

  private final WebClient webClient;

  private final FreeDictionaryApiProperties freeDictionaryApiProperties;

  // the api supports any iso 639-1/639-3 language code in the path, not only english
  @Retry(name = "free-dictionary-api")
  @RateLimiter(name = "free-dictionary-api")
  @Cacheable(
      cacheManager = "cacheManager",
      value = "freeDictionaryApi",
      key = "#word + ':' + #language")
  @Override
  public FreeDictionaryWord define(String word, String language) {

    var url =
        Objects.requireNonNull(
                HttpUrl.parse(
                    freeDictionaryApiProperties.getFreeDictionaryApiUrl() + language + "/" + word))
            .newBuilder()
            .build()
            .toString();

    return webClient
        .get()
        .uri(URI.create(url))
        .retrieve()
        .onRawStatus(status -> status == 429, this::handleTooManyRequestsError)
        .onStatus(HttpStatusCode::isError, this::handleAnyResponseError)
        .bodyToMono(FreeDictionaryWord.class)
        .defaultIfEmpty(FreeDictionaryWord.emptyWord())
        .block();
  }

  private Mono<? extends Throwable> handleTooManyRequestsError(ClientResponse clientResponse) {
    return Mono.error(new TooManyRequestsException("Too many requests to freedictionaryapi"));
  }

  private Mono<? extends Throwable> handleAnyResponseError(ClientResponse clientResponse) {
    return clientResponse
        .bodyToMono(String.class)
        .defaultIfEmpty("")
        .flatMap(
            body ->
                Mono.error(
                    new FreeDictionaryApiException(clientResponse.statusCode(), abbreviate(body))));
  }

  private static String abbreviate(String body) {
    return body.length() <= MAX_ERROR_BODY_LENGTH
        ? body
        : body.substring(0, MAX_ERROR_BODY_LENGTH) + "...";
  }
}
