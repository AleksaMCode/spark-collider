package io.github.aleksamcode.collider.bench;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The settings a program was started with, each given as {@code name=value}. */
final class Arguments {

  private final Map<String, String> values;

  private Arguments(Map<String, String> values) {
    this.values = values;
  }

  static Arguments parse(String... arguments) {
    Map<String, String> values = new LinkedHashMap<>();
    for (String argument : arguments) {
      int equals = argument.indexOf('=');
      if (equals < 1) {
        throw new IllegalArgumentException("Expected name=value but was " + argument);
      }
      values.put(argument.substring(0, equals), argument.substring(equals + 1));
    }
    return new Arguments(values);
  }

  /** Every setting, in the order given. */
  Map<String, String> all() {
    return Collections.unmodifiableMap(values);
  }

  /** A setting that has to be there. */
  String text(String name) {
    String value = values.get(name);
    if (value == null) {
      throw new IllegalArgumentException("Missing " + name + "=...");
    }
    return value;
  }

  int number(String name, int fallback) {
    String value = values.get(name);
    return value == null ? fallback : Integer.parseInt(value);
  }

  /** A setting that is a list of whole numbers with commas between them. */
  List<Integer> numbers(String name) {
    return Arrays.stream(text(name).split(",")).map(String::trim).map(Integer::valueOf).toList();
  }
}
