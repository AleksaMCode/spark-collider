package io.github.aleksamcode.collider.server.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;
import java.util.Map;
import org.eclipse.microprofile.config.Config;
import org.junit.jupiter.api.Test;

class ServerConfigTest {

  private static final String URL = "db.url";
  private static final String USER = "db.user";
  private static final String PASSWORD = "db.password";
  private static final String SECRET = "secret";

  private static Config configOf(Map<String, String> values) {
    return new SmallRyeConfigBuilder()
        .withSources(new PropertiesConfigSource(values, "test", 100))
        .build();
  }

  @Test
  void readsTheDatabaseSettings() {
    Config config =
        configOf(
            Map.of(
                URL, "jdbc:postgresql://localhost:5432/collider",
                USER, "collider",
                PASSWORD, SECRET));

    DatabaseSettings database = ServerConfig.from(config).database();

    assertThat(database.url()).isEqualTo("jdbc:postgresql://localhost:5432/collider");
    assertThat(database.user()).isEqualTo("collider");
    assertThat(database.password()).isEqualTo(SECRET);
  }

  @Test
  void missingSettingNamesTheEnvironmentVariableToSet() {
    Config config = configOf(Map.of(URL, "jdbc:postgresql://localhost/x", USER, "u"));

    assertThatIllegalStateException()
        .isThrownBy(() -> ServerConfig.from(config))
        .withMessageContaining(PASSWORD)
        .withMessageContaining("DB_PASSWORD")
        .withMessageContaining(".env.example");
  }

  @Test
  void loadsSettingsFromSystemProperties() {
    System.setProperty(URL, "jdbc:postgresql://localhost:5432/from-properties");
    System.setProperty(USER, "property-user");
    System.setProperty(PASSWORD, "property-secret");
    try {
      DatabaseSettings database = ServerConfig.load().database();

      assertThat(database.url()).isEqualTo("jdbc:postgresql://localhost:5432/from-properties");
      assertThat(database.user()).isEqualTo("property-user");
    } finally {
      System.clearProperty(URL);
      System.clearProperty(USER);
      System.clearProperty(PASSWORD);
    }
  }

  @Test
  void passwordIsLeftOutOfTheTextForm() {
    DatabaseSettings settings = new DatabaseSettings("jdbc:postgresql://host/db", "user", SECRET);

    assertThat(settings.toString()).contains("host/db", "user").doesNotContain(SECRET);
    assertThat(new ServerConfig(settings).toString()).doesNotContain(SECRET);
  }

  @Test
  void settingsMustBePresent() {
    assertThatNullPointerException().isThrownBy(() -> new DatabaseSettings(null, "u", "p"));
    assertThatNullPointerException().isThrownBy(() -> new DatabaseSettings("url", null, "p"));
    assertThatNullPointerException().isThrownBy(() -> new DatabaseSettings("url", "u", null));
  }
}
