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

  /** Leaves the password out, so that logging the settings cannot leak it. */
  @Override
  public String toString() {
    return "DatabaseSettings[url=" + url + ", user=" + user + ", password=****]";
  }
}
