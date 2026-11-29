package io.github.aleksamcode.collider.server.config;

/** Makes settings safe to print or log. */
final class Redaction {

  private static final String MASK = "****";
  private static final String AUTHORITY_START = "//";
  private static final char USER_END = '@';

  private Redaction() {}

  /**
   * An address without the places where credentials can be written into it: the user in front of
   * the host, and the parameters after the question mark, where for example the PostgreSQL driver
   * accepts {@code password=...}. The parameters are left out as a whole, because any of them may
   * be a secret; what remains still says which server and which database are meant.
   *
   * <p>The user is only cut out where it is plain which part of the address it is: {@code
   * //user:secret@host/...}, with a single at sign, in front of the first slash. An address with an
   * at sign anywhere else cannot be told apart from one whose password contains an at sign or a
   * slash, so nothing of it is shown beyond its scheme. Showing too little is the safe mistake.
   */
  static String url(String url) {
    int parameters = url.indexOf('?');
    String address = parameters < 0 ? url : url.substring(0, parameters);
    String shown = withoutUser(address);
    return parameters < 0 ? shown : shown + "?" + MASK;
  }

  private static String withoutUser(String address) {
    int lastAt = address.lastIndexOf(USER_END);
    if (lastAt < 0) {
      return address;
    }
    int authority = address.indexOf(AUTHORITY_START);
    if (authority < 0) {
      // Not of the form scheme://host, so there is no telling where a user would be.
      return MASK;
    }
    int hostStart = authority + AUTHORITY_START.length();
    int firstAt = address.indexOf(USER_END, hostStart);
    int firstSlash = address.indexOf('/', hostStart);
    boolean plain = firstAt == lastAt && (firstSlash < 0 || firstAt < firstSlash);
    if (plain) {
      return address.substring(0, hostStart) + MASK + address.substring(firstAt);
    }
    return address.substring(0, hostStart) + MASK;
  }
}
