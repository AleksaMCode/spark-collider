package io.github.aleksamcode.collider.server.simulation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.aleksamcode.collider.engine.BeamSource;
import io.github.aleksamcode.collider.engine.Decay;
import io.github.aleksamcode.collider.engine.DecayMode;
import io.github.aleksamcode.collider.engine.ScalingParameters;
import io.github.aleksamcode.collider.engine.SimulationConfig;
import io.github.aleksamcode.collider.server.simulation.SimulationSpec.DecaySpec;
import io.github.aleksamcode.collider.server.simulation.SimulationSpec.ScalingSpec;
import io.github.aleksamcode.collider.server.simulation.SimulationSpec.SelectionKind;
import io.github.aleksamcode.collider.server.simulation.SimulationSpec.SourceSpec;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class SimulationSpecTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static SimulationConfig.Builder config() {
    return SimulationConfig.builder()
        .beamSize(1_000)
        .numberOfSeeds(200)
        .runs(12)
        .crossingsPerRun(7)
        .scaling(new ScalingParameters(0.4, 0.5, 1.2, 5.0, 7.0, 3.5))
        .seed(42);
  }

  static Stream<SimulationConfig> configurations() {
    Stream<SimulationConfig> decays =
        Stream.of(DecayMode.values()).map(mode -> config().decay(mode.createDecay(0.25)).build());
    Stream<SimulationConfig> sources =
        Stream.of(
            config().source(new BeamSource.Fixed(2.0, 0.4)).build(),
            config().source(new BeamSource.Ranged(1.0, 3.0, 0.2, 0.8)).build());
    return Stream.concat(decays, sources);
  }

  @ParameterizedTest
  @MethodSource("configurations")
  void describesConfigurationAndBack(SimulationConfig config) {
    SimulationSpec spec = SimulationSpec.from(config, 4);

    assertThat(spec.toConfig()).isEqualTo(config);
  }

  @ParameterizedTest
  @MethodSource("configurations")
  void survivesBeingWrittenAsJson(SimulationConfig config) throws JsonProcessingException {
    SimulationSpec spec = SimulationSpec.from(config, 4);

    String json = MAPPER.writeValueAsString(spec);

    assertThat(MAPPER.readValue(json, SimulationSpec.class)).isEqualTo(spec);
  }

  @Test
  void strategiesAreWrittenWithTheirTypeAndOnlyTheirOwnValues() throws JsonProcessingException {
    SimulationSpec spec =
        SimulationSpec.from(
            config()
                .decay(DecayMode.FLUCTUATION.createDecay(0.25))
                .source(new BeamSource.Fixed(2.0, 0.4))
                .build(),
            4);

    String json = MAPPER.writeValueAsString(spec);

    assertThat(json)
        .contains("\"decay\":{\"type\":\"FLUCTUATION\",\"fluctuationRate\":0.25}")
        .contains("\"source\":{\"type\":\"FIXED\",\"energy\":2.0,\"charge\":0.4}")
        .contains("\"selection\":\"ENERGY\"");
    assertThat(MAPPER.writeValueAsString(new DecaySpec.Identical()))
        .isEqualTo("{\"type\":\"IDENTICAL\"}");
  }

  @Test
  void valuesAreCheckedWhenTheConfigurationIsBuilt() {
    SimulationSpec seedsExceedBeam =
        new SimulationSpec(
            10,
            11,
            1,
            1,
            new DecaySpec.Identical(),
            ScalingSpec.from(ScalingParameters.defaults()),
            new SourceSpec.Fixed(1.0, 0.5),
            SelectionKind.ENERGY,
            1,
            4);
    SimulationSpec rateOutOfRange =
        new SimulationSpec(
            10,
            5,
            1,
            1,
            new DecaySpec.Fluctuation(1.5),
            ScalingSpec.from(ScalingParameters.defaults()),
            new SourceSpec.Fixed(1.0, 0.5),
            SelectionKind.ENERGY,
            1,
            4);

    assertThatIllegalArgumentException().isThrownBy(seedsExceedBeam::toConfig);
    assertThatIllegalArgumentException().isThrownBy(rateOutOfRange::toConfig);
  }

  @Test
  void numberOfPartitionsIsKeptWithTheSettings() throws JsonProcessingException {
    SimulationSpec spec = SimulationSpec.from(config().build(), 16);

    assertThat(spec.partitions()).isEqualTo(16);
    assertThat(MAPPER.writeValueAsString(spec)).contains("\"partitions\":16");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> SimulationSpec.from(config().build(), 0).toConfig())
        .withMessageContaining("partitions");
  }

  @Test
  void everyPartMustBePresent() {
    ScalingSpec scaling = ScalingSpec.from(ScalingParameters.defaults());
    SourceSpec source = new SourceSpec.Fixed(1.0, 0.5);
    DecaySpec decay = new DecaySpec.Identical();

    assertThatNullPointerException()
        .isThrownBy(() ->
            new SimulationSpec(10, 5, 1, 1, null, scaling, source, SelectionKind.ENERGY, 1, 4));
    assertThatNullPointerException()
        .isThrownBy(
            () -> new SimulationSpec(10, 5, 1, 1, decay, null, source, SelectionKind.ENERGY, 1, 4));
    assertThatNullPointerException()
        .isThrownBy(() ->
            new SimulationSpec(10, 5, 1, 1, decay, scaling, null, SelectionKind.ENERGY, 1, 4));
    assertThatNullPointerException()
        .isThrownBy(() -> new SimulationSpec(10, 5, 1, 1, decay, scaling, source, null, 1, 4));
  }

  @Test
  void selectionWeightWithoutNameCannotBeDescribed() {
    SimulationConfig config = config().selectionWeight(particle -> 1.0).build();

    assertThatIllegalArgumentException()
        .isThrownBy(() -> SimulationSpec.from(config, 4))
        .withMessageContaining("has no name");
  }

  @Test
  void everyDecayModeHasDescription() {
    for (DecayMode mode : DecayMode.values()) {
      Decay decay = mode.createDecay(0.5);

      assertThat(DecaySpec.from(decay).toDecay()).isEqualTo(decay);
    }
  }
}
