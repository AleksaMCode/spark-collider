package io.github.aleksamcode.collider.server.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.aleksamcode.collider.engine.Particle;
import java.io.UncheckedIOException;
import java.util.List;
import org.jooq.JSONB;
import org.junit.jupiter.api.Test;

class JsonTest {

  /** Something the JSON library has no way to write: it has no values to write. */
  private static final class Unwritable {}

  @Test
  void valueSurvivesBeingWrittenAndRead() {
    Particle particle = new Particle(2.5, 0.25);

    JSONB json = Json.write(particle);

    assertThat(Json.read(json, Particle.class)).isEqualTo(particle);
  }

  @Test
  void listSurvivesBeingWrittenAndRead() {
    List<Particle> particles = List.of(new Particle(1.0, 0.1), new Particle(2.0, 0.2));

    JSONB json = Json.write(particles);

    assertThat(Json.readList(json, Particle.class)).isEqualTo(particles);
  }

  @Test
  void valueThatCannotBeWrittenIsReportedWithItsType() {
    assertThatThrownBy(() -> Json.write(new Unwritable()))
        .isInstanceOf(UncheckedIOException.class)
        .hasMessageContaining("Could not write")
        .hasMessageContaining("Unwritable");
  }

  @Test
  void jsonOfTheWrongShapeIsReportedWithTheTypeThatWasExpected() {
    JSONB notParticle = JSONB.valueOf("{\"energy\": \"a lot\"}");
    JSONB notList = JSONB.valueOf("{\"energy\": 1.0, \"charge\": 0.5}");

    assertThatThrownBy(() -> Json.read(notParticle, Particle.class))
        .isInstanceOf(UncheckedIOException.class)
        .hasMessageContaining("Could not read")
        .hasMessageContaining("Particle");
    assertThatThrownBy(() -> Json.readList(notList, Particle.class))
        .isInstanceOf(UncheckedIOException.class)
        .hasMessageContaining("a list of")
        .hasMessageContaining("Particle");
  }
}
