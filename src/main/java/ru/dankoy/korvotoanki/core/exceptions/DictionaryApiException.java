package ru.dankoy.korvotoanki.core.exceptions;

import java.util.Objects;
import org.springframework.http.HttpStatusCode;

public class DictionaryApiException extends KorvoRootException {

  private final Integer status;

  public DictionaryApiException(Exception e) {
    super(e);
    this.status = null;
  }

  public DictionaryApiException(String message, Exception e) {
    super(message, e);
    this.status = null;
  }

  public DictionaryApiException(String message) {
    super(message);
    this.status = null;
  }

  public DictionaryApiException(HttpStatusCode status, String body) {
    super(String.format("Response is not successful: status %s, body: %s", status, body));
    this.status = status.value();
  }

  public Integer getStatus() {
    return status;
  }

  public boolean isNotFound() {
    return Objects.equals(status, 404);
  }
}
