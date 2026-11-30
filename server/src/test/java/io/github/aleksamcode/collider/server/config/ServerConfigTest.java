package io.github.aleksamcode.collider.server.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import io.github.aleksamcode.collider.engine.SummaryOptions;
import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.eclipse.microprofile.config.Config;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ServerConfigTest {

  private static final String URL = "db.url";
  private static final String USER = "db.user";
  private static final String PASSWORD = "db.password";
  private static final String BUCKET = "s3.bucket";
  private static final String ACCESS_KEY = "s3.access.key";
  private static final String SECRET_KEY = "s3.secret.key";
  private static final String BEAMS = "beams";
  private static final String REGION = "us-east-1";
  private static final String DB_USER = "user";
  private static final String ANY_ADDRESS = "all.interfaces.example";
  private static final String KEY = "key";
  private static final String SECRET = "database-password";
  private static final String STORAGE_SECRET = "storage-password";

  /** The settings that have no default. */
  private static Map<String, String> required() {
    Map<String, String> values = new HashMap<>();
    values.put(URL, "jdbc:postgresql://localhost:5432/collider");
    values.put(USER, "collider");
    values.put(PASSWORD, SECRET);
    values.put(BUCKET, BEAMS);
    values.put(ACCESS_KEY, "collider-key");
    values.put(SECRET_KEY, STORAGE_SECRET);
    return values;
  }

  private static Config configOf(Map<String, String> values) {
    return new SmallRyeConfigBuilder()
        .withSources(new PropertiesConfigSource(values, "test", 100))
        .build();
  }

  @Test
  void readsTheDatabaseSettings() {
    DatabaseSettings database = ServerConfig.from(configOf(required())).database();

    assertThat(database.url()).isEqualTo("jdbc:postgresql://localhost:5432/collider");
    assertThat(database.user()).isEqualTo("collider");
    assertThat(database.password()).isEqualTo(SECRET);
  }

  @Test
  void readsTheStorageSettings() {
    Map<String, String> values = required();
    values.put("s3.endpoint", "http://localhost:9000");
    values.put("s3.region", "eu-central-1");

    StorageSettings storage = ServerConfig.from(configOf(values)).storage();

    assertThat(storage.bucket()).isEqualTo(BEAMS);
    assertThat(storage.endpoint()).contains("http://localhost:9000");
    assertThat(storage.region()).isEqualTo("eu-central-1");
    assertThat(storage.accessKey()).isEqualTo("collider-key");
    assertThat(storage.secretKey()).isEqualTo(STORAGE_SECRET);
  }

  @Test
  void settingsThatSayHowTheServerBehavesHaveDefaults() throws UnknownHostException {
    ServerConfig config = ServerConfig.from(configOf(required()));

    assertThat(config.storage().endpoint()).isEmpty();
    assertThat(config.storage().region()).isEqualTo(StorageSettings.DEFAULT_REGION);
    assertThat(config.http()).isEqualTo(HttpSettings.defaults());
    assertThat(config.http().port()).isEqualTo(8080);
    assertThat(InetAddress.getByName(config.http().host()).isLoopbackAddress()).isTrue();
    assertThat(config.spark()).isEqualTo(SparkSettings.defaults());
    assertThat(config.spark().master()).isEqualTo("local[*]");
    assertThat(config.simulations()).isEqualTo(SimulationSettings.defaults());
    assertThat(config.simulations()).isEqualTo(new SimulationSettings(1, 10, 500));
  }

  @Test
  void defaultsCanBeReplaced() {
    Map<String, String> values = required();
    values.put("server.host", ANY_ADDRESS);
    values.put("server.port", "9090");
    values.put("spark.master", "spark://cluster:7077");
    values.put("simulation.max.concurrent", "3");
    values.put("simulation.snapshot.every.runs", "25");
    values.put("simulation.sample.size", "0");

    ServerConfig config = ServerConfig.from(configOf(values));

    assertThat(config.http()).isEqualTo(new HttpSettings(ANY_ADDRESS, 9090));
    assertThat(config.spark().master()).isEqualTo("spark://cluster:7077");
    assertThat(config.simulations()).isEqualTo(new SimulationSettings(3, 25, 0));
  }

  @Test
  void missingSettingNamesTheEnvironmentVariableToSet() {
    Map<String, String> withoutPassword = required();
    withoutPassword.remove(PASSWORD);
    Map<String, String> withoutSecretKey = required();
    withoutSecretKey.remove(SECRET_KEY);

    assertThatIllegalStateException()
        .isThrownBy(() -> ServerConfig.from(configOf(withoutPassword)))
        .withMessageContaining(PASSWORD)
        .withMessageContaining("DB_PASSWORD")
        .withMessageContaining(".env.example");
    assertThatIllegalStateException()
        .isThrownBy(() -> ServerConfig.from(configOf(withoutSecretKey)))
        .withMessageContaining("S3_SECRET_KEY");
  }

  @Test
  void loadsSettingsFromSystemProperties() {
    Map<String, String> values = required();
    values.put(URL, "jdbc:postgresql://localhost:5432/from-properties");
    values.put(USER, "property-user");
    values.forEach(System::setProperty);
    try {
      assertThat(ServerConfig.load().database().user()).isEqualTo("property-user");
      assertThat(ServerConfig.loadDatabase().url())
          .isEqualTo("jdbc:postgresql://localhost:5432/from-properties");
    } finally {
      values.keySet().forEach(System::clearProperty);
    }
  }

  @Test
  void secretsAreLeftOutOfTheTextForm() {
    DatabaseSettings database = new DatabaseSettings("jdbc:postgresql://host/db", DB_USER, SECRET);
    StorageSettings storage =
        new StorageSettings(BEAMS, Optional.of("http://storage:9000"), REGION, KEY, STORAGE_SECRET);
    StorageSettings amazon =
        new StorageSettings(BEAMS, Optional.empty(), REGION, KEY, STORAGE_SECRET);
    ServerConfig config =
        new ServerConfig(
            HttpSettings.defaults(),
            database,
            storage,
            SparkSettings.defaults(),
            SimulationSettings.defaults());

    assertThat(database.toString()).contains("host/db", DB_USER).doesNotContain(SECRET);
    assertThat(storage.toString())
        .contains(BEAMS, "http://storage:9000", KEY)
        .doesNotContain(STORAGE_SECRET);
    assertThat(amazon.toString()).contains("Amazon S3");
    assertThat(config.toString()).doesNotContain(SECRET).doesNotContain(STORAGE_SECRET);
  }

  @Test
  void passwordWrittenIntoTheDatabaseUrlIsLeftOutOfTheTextForm() {
    String url = "jdbc:postgresql://db.example:5432/collider?ssl=true&password=" + SECRET;
    DatabaseSettings inParameters = new DatabaseSettings(url, DB_USER, "unused");
    DatabaseSettings inFrontOfHost =
        new DatabaseSettings("jdbc:postgresql://user:" + SECRET + "@db.example/collider", "u", "p");

    assertThat(inParameters.toString())
        .contains("jdbc:postgresql://db.example:5432/collider?****")
        .doesNotContain(SECRET);
    assertThat(inParameters.urlWithoutSecrets())
        .isEqualTo("jdbc:postgresql://db.example:5432/collider?****");
    assertThat(inFrontOfHost.urlWithoutSecrets())
        .isEqualTo("jdbc:postgresql://****@db.example/collider");
    // The URL that is connected to is the one that was given.
    assertThat(inParameters.url()).isEqualTo(url);
  }

  @Test
  void urlWithoutCredentialsIsShownAsItIs() {
    String url = "jdbc:postgresql://localhost:5432/collider";

    assertThat(new DatabaseSettings(url, DB_USER, SECRET).urlWithoutSecrets()).isEqualTo(url);
  }

  @ParameterizedTest
  @CsvSource({
    // More than one at sign: where the user ends cannot be told.
    "jdbc:postgresql://ops@example.com:database-password@db/collider, jdbc:postgresql://****",
    "jdbc:postgresql://user:data@base-password@db.example:5432/collider, jdbc:postgresql://****",
    // An at sign after a slash: a password with a slash in it looks the same.
    "jdbc:postgresql://user:database/password@db/collider, jdbc:postgresql://****",
    "jdbc:postgresql://host/data@base, jdbc:postgresql://****",
    // No scheme://host form at all.
    "jdbc:oracle:thin:user/database-password@db:1521/collider, ****",
    // An at sign after a question mark: a password with a question mark in it looks the same.
    "jdbc:postgresql://user:database-password?rest@db/collider, jdbc:postgresql://****?****",
    "jdbc:postgresql://u:database-password?a/b@db/c?ssl=true, jdbc:postgresql://****?****",
    "jdbc:postgresql://db/collider?user=ops@example.com&ssl=true, jdbc:postgresql://****?****",
    "jdbc:oracle:thin:user/database-password?rest@db:1521/collider, ****",
    "user:database-password?next=//rest@db/collider, ****",
    // Something other than a scheme in front of the two slashes: a user may be written there.
    "jdbc:postgresql:user:database-password@db//collider, ****",
    "jdbc:postgresql:user:database-password@db//collider?ssl=true, ****",
    "user:database-password//rest@db/collider, ****",
    // A user and a password that look like part of the scheme.
    "jdbc:postgresql:user:database-password://rest@db/collider, ****",
    "jdbc:database-password://rest@db/collider, ****",
    "user:database-password://db/collider, ****",
    "JDBC:PostgreSQL://u:database-password@db/c, JDBC:PostgreSQL://****@db/c",
    // Parameters are left out as before, whatever the rest looks like.
    "jdbc:postgresql://a@b:database-password@db/collider?ssl=true, jdbc:postgresql://****?****",
    "jdbc:postgresql://u:database-password@db/c?ssl=true, jdbc:postgresql://****@db/c?****"
  })
  void addressWhoseUserCannotBeToldApartIsNotShownAtAll(String url, String shown) {
    DatabaseSettings settings = new DatabaseSettings(url, DB_USER, "unused");

    assertThat(settings.urlWithoutSecrets()).isEqualTo(shown);
    assertThat(settings.toString())
        .doesNotContain("database-password")
        .doesNotContain("password@")
        .doesNotContain(SECRET);
    // The URL that is connected to is the one that was given.
    assertThat(settings.url()).isEqualTo(url);
  }

  @Test
  void credentialsWrittenIntoTheStorageEndpointAreLeftOutOfTheTextForm() {
    StorageSettings storage =
        new StorageSettings(
            BEAMS,
            Optional.of(
                "https://admin:" + STORAGE_SECRET + "@storage.example:9000?token=" + SECRET),
            REGION,
            KEY,
            "unused");

    assertThat(storage.toString())
        .contains("https://****@storage.example:9000?****")
        .doesNotContain(STORAGE_SECRET)
        .doesNotContain(SECRET);
    assertThat(storage.endpoint().orElseThrow()).contains(STORAGE_SECRET);
  }

  @Test
  void eachSimulationHasItsOwnSnapshotLocation() {
    StorageSettings storage =
        new StorageSettings(BEAMS, Optional.empty(), REGION, KEY, STORAGE_SECRET);
    UUID id = UUID.fromString("00000000-0000-0000-0000-00000000002a");

    assertThat(storage.snapshotLocation(id))
        .isEqualTo("s3a://beams/simulations/00000000-0000-0000-0000-00000000002a");
  }

  @Test
  void runSummariesCarryTheConfiguredSample() {
    SummaryOptions options = new SimulationSettings(1, 10, 123).summaryOptions();

    assertThat(options.sampleSize()).isEqualTo(123);
    assertThat(options.exampleCollisions())
        .isEqualTo(SummaryOptions.defaults().exampleCollisions());
    assertThat(options.histogramBins()).isEqualTo(SummaryOptions.defaults().histogramBins());
  }

  @Test
  void valuesThatAreNotAllowedAreRejected() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new SimulationSettings(0, 10, 500))
        .withMessageContaining("maxConcurrent");
    assertThatIllegalArgumentException().isThrownBy(() -> new SimulationSettings(1, 0, 500));
    assertThatIllegalArgumentException().isThrownBy(() -> new SimulationSettings(1, 10, -1));
    assertThatIllegalArgumentException().isThrownBy(() -> new HttpSettings("localhost", -1));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new HttpSettings("localhost", 65_536))
        .withMessageContaining("port");
  }

  @Test
  void settingsMustBePresent() {
    DatabaseSettings database = new DatabaseSettings("url", "u", "p");
    StorageSettings storage = new StorageSettings("b", Optional.empty(), "r", "k", "s");
    SparkSettings spark = SparkSettings.defaults();
    SimulationSettings simulations = SimulationSettings.defaults();
    HttpSettings http = HttpSettings.defaults();

    assertThatNullPointerException().isThrownBy(() -> new DatabaseSettings(null, "u", "p"));
    assertThatNullPointerException().isThrownBy(() -> new DatabaseSettings("url", null, "p"));
    assertThatNullPointerException().isThrownBy(() -> new DatabaseSettings("url", "u", null));
    assertThatNullPointerException()
        .isThrownBy(() -> new StorageSettings(null, Optional.empty(), "r", "k", "s"));
    assertThatNullPointerException()
        .isThrownBy(() -> new StorageSettings("b", null, "r", "k", "s"));
    assertThatNullPointerException()
        .isThrownBy(() -> new StorageSettings("b", Optional.empty(), null, "k", "s"));
    assertThatNullPointerException()
        .isThrownBy(() -> new StorageSettings("b", Optional.empty(), "r", null, "s"));
    assertThatNullPointerException()
        .isThrownBy(() -> new StorageSettings("b", Optional.empty(), "r", "k", null));
    assertThatNullPointerException().isThrownBy(() -> new SparkSettings(null));
    assertThatNullPointerException()
        .isThrownBy(() -> new ServerConfig(null, database, storage, spark, simulations));
    assertThatNullPointerException()
        .isThrownBy(() -> new ServerConfig(http, null, storage, spark, simulations));
    assertThatNullPointerException()
        .isThrownBy(() -> new ServerConfig(http, database, null, spark, simulations));
    assertThatNullPointerException()
        .isThrownBy(() -> new ServerConfig(http, database, storage, null, simulations));
    assertThatNullPointerException()
        .isThrownBy(() -> new ServerConfig(http, database, storage, spark, null));
    assertThatNullPointerException().isThrownBy(() -> new HttpSettings(null, 8080));
  }
}
