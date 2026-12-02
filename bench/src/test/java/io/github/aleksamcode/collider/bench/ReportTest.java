package io.github.aleksamcode.collider.bench;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.within;

import io.github.aleksamcode.collider.bench.Summary.Setup;
import io.github.aleksamcode.collider.bench.Summary.Timing;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

/** The summary of a file of measurements, and the tables and the picture made of it. */
class ReportTest {

  private static final Setup ONE_THREAD = new Setup(Mode.THREADS, 1, 1);
  private static final Setup FOUR_THREADS = new Setup(Mode.THREADS, 4, 4);
  private static final Setup TWO_WORKERS = new Setup(Mode.WORKERS, 2, 4);

  private static final String RESULTS =
      """
      mode,units,cores,partitions,beam_size,run,duration_ms
      workers,2,4,8,1000,1,50.000
      workers,2,4,8,1000,2,150.000
      threads,4,4,8,1000,1,25.000
      threads,4,4,8,1000,2,25.000
      threads,4,4,8,1000,3,1000.000
      threads,1,1,2,1000,1,80.000
      threads,1,1,2,1000,2,120.000
      threads,1,1,2,2000000,1,4000.000
      threads,4,4,8,2000000,1,1250.000

      """;

  private static final String RESULTS_FILE = "results.csv";

  @TempDir private Path folder;

  private Summary summary() throws IOException {
    Path file = folder.resolve(RESULTS_FILE);
    Files.writeString(file, RESULTS, StandardCharsets.UTF_8);
    return Summary.read(file);
  }

  private static Document parsed(String svg)
      throws ParserConfigurationException, SAXException, IOException {
    return DocumentBuilderFactory.newInstance()
        .newDocumentBuilder()
        .parse(new InputSource(new StringReader(svg)));
  }

  @Test
  void measurementIsReadBackAsItWasWritten() {
    Measurement measured = new Measurement(Mode.WORKERS, 4, 8, 16, 10_000_000, 3, 1234.5678);

    assertThat(measured.toCsv()).isEqualTo("workers,4,8,16,10000000,3,1234.568");
    assertThat(Measurement.parse(measured.toCsv()))
        .isEqualTo(new Measurement(Mode.WORKERS, 4, 8, 16, 10_000_000, 3, 1234.568));
    assertThatIllegalArgumentException().isThrownBy(() -> Measurement.parse("threads,1,1"));
  }

  @Test
  void ordersThreadsBeforeWorkersAndBeamsFromSmallToLarge() throws IOException {
    Summary summary = summary();

    assertThat(summary.setups()).containsExactly(ONE_THREAD, FOUR_THREADS, TWO_WORKERS);
    assertThat(summary.beamSizes()).containsExactly(1000, 2_000_000);
    assertThat(summary.baseline()).contains(ONE_THREAD);
  }

  @Test
  void timeOfCaseIsTheMedianOfItsRuns() throws IOException {
    Summary summary = summary();

    // The one slow run of three does not move it.
    assertThat(summary.timing(FOUR_THREADS, 1000)).contains(new Timing(25, 25, 1000));
    // Of an even number, half way between the two in the middle.
    assertThat(summary.timing(ONE_THREAD, 1000)).contains(new Timing(100, 80, 120));
    assertThat(summary.timing(TWO_WORKERS, 2_000_000)).isEmpty();
  }

  @Test
  void speedUpIsOverTheFewestThreadsWithTheSameBeam() throws IOException {
    Summary summary = summary();

    assertThat(summary.speedUp(ONE_THREAD, 1000))
        .hasValueSatisfying(one -> assertThat(one).isCloseTo(1.0, within(1e-9)));
    assertThat(summary.speedUp(FOUR_THREADS, 1000))
        .hasValueSatisfying(four -> assertThat(four).isCloseTo(4.0, within(1e-9)));
    assertThat(summary.speedUp(FOUR_THREADS, 2_000_000))
        .hasValueSatisfying(four -> assertThat(four).isCloseTo(3.2, within(1e-9)));
    assertThat(summary.speedUp(TWO_WORKERS, 2_000_000)).isEmpty();
  }

  @Test
  void nothingMeasuredHasNothingToCompareWith() {
    Summary nothing = Summary.of(List.of());

    assertThat(nothing.baseline()).isEmpty();
    assertThat(nothing.speedUp(ONE_THREAD, 1000)).isEmpty();
    assertThat(SpeedUpChart.draw(nothing)).isEmpty();
  }

  @Test
  void tablesHaveRowForEveryBeamAndColumnForEveryCase() throws IOException {
    String tables = SummaryTables.write(summary());

    assertThat(tables)
        .contains("| Particles | 1 thread | 4 threads | 2 workers (4 cores) |")
        .contains("| 1,000 | 100 (80.0–120) | 25.0 (25.0–1,000) | 100 (50.0–150) |")
        .contains("| 2,000,000 | 4,000 (4,000–4,000) | 1,250 (1,250–1,250) | – |")
        .contains("than on 1 thread")
        .contains("| 1,000 | 1.0× | 4.0× | 1.0× |")
        .contains("| 2,000,000 | 1.0× | 3.2× | – |");
  }

  @Test
  void slowDownIsWrittenWithTwoDecimals() {
    assertThat(Summary.times(0.3125)).isEqualTo("0.31×");
    assertThat(Summary.times(5.2)).isEqualTo("5.2×");
  }

  @Test
  void pictureHasPanelForEveryBeamWithLineForThreadsAndForWorkers()
      throws IOException, ParserConfigurationException, SAXException {
    String svg = SpeedUpChart.draw(summary()).orElseThrow();

    Document picture = parsed(svg);
    assertThat(picture.getElementsByTagName("g").getLength()).isEqualTo(2);
    assertThat(picture.getElementsByTagName("polyline").getLength()).isEqualTo(3);
    // A dot for every case that was measured: three with the small beam, two with the large.
    assertThat(picture.getElementsByTagName("circle").getLength()).isEqualTo(5);
    assertThat(svg)
        .contains("1,000 particles")
        .contains("2,000,000 particles")
        .contains("over 1 thread")
        .contains("Threads of one JVM")
        .contains("Workers of a cluster")
        .contains(">4.0×<")
        .contains(">3.2×<")
        .contains("prefers-color-scheme: dark");
  }

  @Test
  void pictureOfOneCaseAloneIsDrawnToo()
      throws IOException, ParserConfigurationException, SAXException {
    Summary alone = Summary.of(List.of(new Measurement(Mode.WORKERS, 2, 4, 8, 5000, 1, 10)));

    String svg = SpeedUpChart.draw(alone).orElseThrow();

    assertThat(parsed(svg).getElementsByTagName("circle").getLength()).isEqualTo(1);
    assertThat(svg).contains("over 2 workers (4 cores)").doesNotContain("NaN");
  }

  @Test
  void slowDownStretchesThePictureDownwards() throws IOException {
    Summary slower =
        Summary.of(
            List.of(
                new Measurement(Mode.THREADS, 1, 1, 2, 5000, 1, 10),
                new Measurement(Mode.WORKERS, 1, 2, 4, 5000, 1, 80)));

    assertThat(SpeedUpChart.draw(slower).orElseThrow()).contains(">1/8×<").contains(">0.13×<");
  }

  @Test
  void idealLineStaysInThePanelWhenSomeCasesHaveFewerCoresThanTheBaseline()
      throws IOException, ParserConfigurationException, SAXException {
    // Compared with 4 threads, the ideal on the 2 cores of one worker is half as fast.
    Summary fewerCores =
        Summary.of(
            List.of(
                new Measurement(Mode.THREADS, 4, 4, 8, 5000, 1, 100),
                new Measurement(Mode.WORKERS, 1, 2, 4, 5000, 1, 100),
                new Measurement(Mode.WORKERS, 4, 8, 16, 5000, 1, 100)));

    String svg = SpeedUpChart.draw(fewerCores).orElseThrow();

    NodeList lines = parsed(svg).getElementsByTagName("line");
    List<Element> ideal =
        IntStream.range(0, lines.getLength())
            .mapToObj(index -> (Element) lines.item(index))
            .filter(line -> "ideal".equals(line.getAttribute("class")))
            .toList();
    assertThat(ideal)
        .hasSize(2)
        .allSatisfy(line -> {
          assertThat(Double.parseDouble(line.getAttribute("y1"))).isBetween(0.0, 200.0);
          assertThat(Double.parseDouble(line.getAttribute("y2"))).isBetween(0.0, 200.0);
        });
    assertThat(svg).contains(">1/2×<").contains(">2×<");
  }

  @Test
  void writesTablesAndPictureBesideTheResults() throws IOException {
    Files.writeString(folder.resolve(RESULTS_FILE), RESULTS, StandardCharsets.UTF_8);

    ReportMain.main(new String[] {"folder=" + folder});

    assertThat(folder.resolve("summary.md")).content(StandardCharsets.UTF_8).contains("Speed-up");
    assertThat(folder.resolve("chart.svg")).content(StandardCharsets.UTF_8).startsWith("<svg");
  }

  @Test
  void writesNoPictureOfNothing() throws IOException {
    Files.writeString(
        folder.resolve(RESULTS_FILE), Measurement.HEADER + "\n", StandardCharsets.UTF_8);

    ReportMain.write(folder);

    assertThat(folder.resolve("summary.md")).exists();
    assertThat(folder.resolve("chart.svg")).doesNotExist();
  }

  @Test
  void removesPictureOfMeasurementsThatAreNoLongerThere() throws IOException {
    Files.writeString(folder.resolve(RESULTS_FILE), RESULTS, StandardCharsets.UTF_8);
    ReportMain.write(folder);
    Files.writeString(
        folder.resolve(RESULTS_FILE), Measurement.HEADER + "\n", StandardCharsets.UTF_8);

    ReportMain.write(folder);

    assertThat(folder.resolve("summary.md")).content(StandardCharsets.UTF_8).doesNotContain("×");
    assertThat(folder.resolve("chart.svg")).doesNotExist();
  }
}
