package io.github.aleksamcode.collider.server.config;

import java.util.regex.Pattern;

/** Makes settings safe to print or log. */
final class Redaction {

  private static final String MASK = "****";

  /** A user name, with or without a password, in front of the host: {@code //user:secret@host}. */
  private static final Pattern USER_INFO = Pattern.compile("(?<=//)[^/@?]*@");

  private Redaction() {}

  /**
   * An address without the places where credentials can be written into it: the user in front of
   * the host, and the parameters after the question mark, where for example the PostgreSQL driver
   * accepts {@code password=...}. The parameters are left out as a whole, because any of them may
   * be a secret; what remains still says which server and which database are meant.
   */
  static String url(String url) {
    int parameters = url.indexOf('?');
    String address = parameters < 0 ? url : url.substring(0, parameters);
    String withoutUser = USER_INFO.matcher(address).replaceFirst(MASK + "@");
    return parameters < 0 ? withoutUser : withoutUser + "?" + MASK;
  }
}
