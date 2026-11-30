package io.github.aleksamcode.collider.server.config;

import java.util.Locale;
import java.util.Set;

/** Makes settings safe to print or log. */
final class Redaction {

  private static final String MASK = "****";
  private static final String AUTHORITY_START = "//";
  private static final char USER_END = '@';
  private static final char PARAMETERS_START = '?';

  /**
   * What may stand in front of the two slashes of an address and be shown: the schemes of the
   * addresses the server is given, for its database and for its storage. A list and not a pattern,
   * because a user and a password can be written to look like any scheme that is not known
   * beforehand, as in {@code jdbc:postgresql:user:secret://}.
   */
  private static final Set<String> SCHEMES = Set.of("jdbc:postgresql:", "https:", "http:");

  private Redaction() {}

  /**
   * An address without the places where credentials can be written into it: the user in front of
   * the host, and the parameters after the question mark, where for example the PostgreSQL driver
   * accepts {@code password=...}. The parameters are left out as a whole, because any of them may
   * be a secret; what remains still says which server and which database are meant.
   *
   * <p>The user is only cut out where it is plain which part of the address it is: {@code
   * //user:secret@host/...}, with a single at sign, in front of the first slash and the first
   * question mark. An address with an at sign anywhere else cannot be told apart from one whose
   * password contains an at sign, a slash or a question mark, so nothing of it is shown beyond its
   * scheme. Showing too little is the safe mistake.
   *
   * <p>What stands in front of the two slashes is only shown if it is one of the schemes the server
   * uses, such as {@code jdbc:postgresql:}. Anything else there, as in {@code
   * scheme:user:secret@host//} or {@code user:secret://host}, may be a user and a password, and
   * then the address is not shown at all, whether it has an at sign or not.
   *
   * <p>Where the at signs are is looked at in the whole address, before anything is left out of it.
   * Otherwise a question mark in a password would pass for the start of the parameters, and what
   * stands in front of it, the user and the first part of the password, would be shown.
   */
  static String url(String url) {
    int parameters = url.indexOf(PARAMETERS_START);
    String address = parameters < 0 ? url : url.substring(0, parameters);
    int authority = address.indexOf(AUTHORITY_START);
    if (authority >= 0 && !isScheme(address.substring(0, authority))) {
      return MASK;
    }
    int lastAt = url.lastIndexOf(USER_END);
    if (lastAt < 0) {
      return withoutParameters(address, parameters);
    }
    if (authority < 0) {
      // Not of the form scheme://host, so there is no telling where a user would be.
      return MASK;
    }
    int hostStart = authority + AUTHORITY_START.length();
    int firstAt = url.indexOf(USER_END, hostStart);
    int firstSlash = address.indexOf('/', hostStart);
    boolean plain =
        firstAt == lastAt
            && (parameters < 0 || firstAt < parameters)
            && (firstSlash < 0 || firstAt < firstSlash);
    if (plain) {
      String shown = address.substring(0, hostStart) + MASK + address.substring(firstAt);
      return withoutParameters(shown, parameters);
    }
    return withoutParameters(address.substring(0, hostStart) + MASK, parameters);
  }

  private static boolean isScheme(String prefix) {
    return SCHEMES.contains(prefix.toLowerCase(Locale.ROOT));
  }

  private static String withoutParameters(String shown, int parameters) {
    return parameters < 0 ? shown : shown + PARAMETERS_START + MASK;
  }
}
