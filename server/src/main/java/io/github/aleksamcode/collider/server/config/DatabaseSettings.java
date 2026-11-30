package io.github.aleksamcode.collider.server.config;

import java.util.Objects;

/**
 * How to reach the database.
 *
 * @param url the JDBC URL, for example {@code jdbc:postgresql://localhost:5432/collider}
 * @param user the user to connect as
 * @param password that user's password
 */
public record DatabaseSettings(String url, String user, String password) {

  /** Validates the settings. */
  public DatabaseSettings {
    Objects.requireNonNull(url, "url");
    Objects.requireNonNull(user, "user");
    Objects.requireNonNull(password, "password");
  }

  /**
   * The URL in a form that is safe to print or log: without its parameters and without a user
   * written in front of the host, both of which can carry a password. Use {@link #url()} to
   * connect.
   */
  public String urlWithoutSecrets() {
    return Redaction.url(url);
  }

  /**
   * Leaves out the password, and whatever in the URL could be one, so that logging the settings
   * cannot leak it.
   */
  @Override
  public String toString() {
    return "DatabaseSettings[url=" + urlWithoutSecrets() + ", user=" + user + ", password=****]";
  }
}
