package io.github.aleksamcode.collider.bench;

import io.github.aleksamcode.collider.bench.Summary.Setup;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Draws what was measured as a picture, in SVG: how many times faster a run gets as Spark is given
 * more cores. A panel for every size of beam, each with a line for the threads of one JVM and a
 * line for the workers of a cluster, and a thin line for what would be ideal: twice the cores,
 * twice as fast.
 *
 * <p>Both axes are logarithmic, in steps of two, so that the ideal is a straight line and a
 * slow-down takes as much room as a speed-up of the same size. The picture brings its own
 * background and has colours for a light and for a dark screen, so it reads the same wherever it is
 * shown.
 */
final class SpeedUpChart {

  private static final int PANEL_WIDTH = 168;
  private static final int PANEL_HEIGHT = 200;
  private static final int PANEL_GAP = 40;
  private static final int LEFT = 56;
  private static final int TOP = 112;
  private static final int BOTTOM = 56;
  private static final int RIGHT = 32;

  /** The room the title and the key to the lines need, however few panels there are. */
  private static final int HEADER_WIDTH = 700;

  /** Room between the edge of a panel and its first and last cores, for the dots and labels. */
  private static final int INSET = 14;

  private static final String START = "start";
  private static final String MIDDLE = "middle";
  private static final String END = "end";
  private static final String MUTED = "muted";
  private static final String SECONDARY = "secondary";

  private static final String STYLE =
      """
      <style>
        .surface { fill: #fcfcfb; }
        text { font-family: system-ui, -apple-system, "Segoe UI", sans-serif; font-size: 12px; }
        .primary { fill: #0b0b0b; }
        .secondary { fill: #52514e; }
        .muted { fill: #898781; }
        .title { font-size: 15px; font-weight: 600; }
        .panel { font-size: 13px; font-weight: 600; }
        .grid { stroke: #e1e0d9; stroke-width: 1; }
        .axis { stroke: #c3c2b7; stroke-width: 1; }
        .ideal { stroke: #898781; stroke-width: 1; fill: none; }
        .line { stroke-width: 2; fill: none; stroke-linejoin: round; stroke-linecap: round; }
        .value { paint-order: stroke; stroke: #fcfcfb; stroke-width: 4; stroke-linejoin: round; }
        .threads { stroke: #2a78d6; }
        .workers { stroke: #eb6834; }
        .dot { stroke-width: 2; }
        .dot.threads { fill: #2a78d6; stroke: #fcfcfb; }
        .dot.workers { fill: #eb6834; stroke: #fcfcfb; }
        @media (prefers-color-scheme: dark) {
          .surface { fill: #1a1a19; }
          .primary { fill: #f0efec; }
          .secondary { fill: #c3c2b7; }
          .grid { stroke: #2c2c2a; }
          .axis { stroke: #383835; }
          .value { stroke: #1a1a19; }
          .threads { stroke: #3987e5; }
          .workers { stroke: #d95926; }
          .dot.threads { fill: #3987e5; stroke: #1a1a19; }
          .dot.workers { fill: #d95926; stroke: #1a1a19; }
        }
      </style>
      """;

  private final Summary summary;
  private final List<Integer> beamSizes;
  private final Setup baseline;
  private final Scale across;
  private final Scale up;

  private SpeedUpChart(Summary summary, Setup baseline) {
    this.summary = summary;
    this.beamSizes = summary.beamSizes();
    this.baseline = baseline;
    List<Integer> cores = summary.setups().stream().map(Setup::cores).sorted().toList();
    int fewest = cores.getFirst();
    int most = cores.getLast();
    List<Double> speedUps =
        summary.setups().stream()
            .flatMap(setup -> beamSizes.stream().map(beam -> summary.speedUp(setup, beam)))
            .flatMap(Optional::stream)
            .toList();
    double best = speedUps.stream().mapToDouble(Double::doubleValue).max().orElse(1);
    double worst = speedUps.stream().mapToDouble(Double::doubleValue).min().orElse(1);
    this.across = new Scale(log2(fewest), log2(most), INSET, PANEL_WIDTH - 2.0 * INSET);
    // From the next power of two above the best down to the next below the worst, and no less
    // than from what would be ideal on the most cores down to 1, or to what would be ideal on
    // the fewest where those are fewer than the cores everything is compared with.
    double idealOnFewest = (double) fewest / baseline.cores();
    this.up =
        new Scale(
            Math.ceil(log2(Math.max(best, (double) most / baseline.cores()))),
            Math.floor(log2(Math.min(Math.min(worst, 1), idealOnFewest))),
            0,
            PANEL_HEIGHT);
  }

  /**
   * A straight scale: where a value between two ends comes to lie on a stretch of the picture.
   *
   * @param from the value at the start of the stretch
   * @param to the value at its end
   * @param start where the stretch starts, in pixels
   * @param length how long it is, in pixels
   */
  private record Scale(double from, double to, double start, double length) {

    double at(double value) {
      // A scale between two equal ends has one place only: the middle.
      return Double.compare(from, to) == 0
          ? start + length / 2
          : start + (value - from) / (to - from) * length;
    }
  }

  /**
   * The end of a line, or a point on the way to it.
   *
   * @param x where it lies in its panel, from the left
   * @param y where it lies in its panel, from the top
   * @param speedUp what it stands for
   */
  private record Point(double x, double y, double speedUp) {}

  /** The picture, or nothing to draw if nothing was measured. */
  static Optional<String> draw(Summary summary) {
    return summary.baseline().map(baseline -> new SpeedUpChart(summary, baseline).draw());
  }

  private String draw() {
    int panels = LEFT + beamSizes.size() * (PANEL_WIDTH + PANEL_GAP) - PANEL_GAP + RIGHT;
    int width = Math.max(panels, HEADER_WIDTH);
    int height = TOP + PANEL_HEIGHT + BOTTOM;
    String title = "How much faster a run gets with more cores";
    String open =
        "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 "
            + width
            + " "
            + height
            + "\" width=\""
            + width
            + "\" height=\""
            + height
            + "\" role=\"img\" aria-label=\""
            + title
            + "\">";
    String surface =
        "<rect class=\"surface\" width=\"" + width + "\" height=\"" + height + "\" rx=\"8\"/>";
    String elements =
        surface
            + text(LEFT, 30, "primary title", START, title)
            + text(
                LEFT,
                50,
                SECONDARY,
                START,
                "Speed-up of one run over "
                    + baseline.label()
                    + ", by the median times. Both axes are logarithmic.")
            + legend()
            + IntStream.range(0, beamSizes.size())
                .mapToObj(this::panel)
                .collect(Collectors.joining());
    // One element to a line, so that a change to the picture can be read as a change of lines.
    return open + "\n" + STYLE + elements.replace("><", ">\n<") + "\n</svg>\n";
  }

  private static String legend() {
    int y = 76;
    return key(LEFT, y, "line threads", "Threads of one JVM")
        + key(LEFT + 170, y, "line workers", "Workers of a cluster")
        + key(LEFT + 350, y, "ideal", "Ideal: twice the cores, twice as fast");
  }

  private static String key(int x, int y, String style, String label) {
    return line(x, y - 4, x + 20, y - 4, style) + text(x + 28, y, SECONDARY, START, label);
  }

  private String panel(int index) {
    int beamSize = beamSizes.get(index);
    StringBuilder panel =
        new StringBuilder(160)
            .append("<g transform=\"translate(")
            .append(LEFT + index * (PANEL_WIDTH + PANEL_GAP))
            .append(' ')
            .append(TOP)
            .append(")\">")
            .append(text(0, -12, "primary panel", START, Summary.grouped(beamSize) + " particles"));
    for (int power = (int) up.to(); power <= (int) up.from(); power++) {
      double y = up.at(power);
      panel.append(line(0, y, PANEL_WIDTH, y, power == 0 ? "axis" : "grid"));
      if (index == 0) {
        panel.append(text(-8, y + 4, MUTED, END, tick(power)));
      }
    }
    String cores =
        summary.setups().stream()
            .map(Setup::cores)
            .distinct()
            .map(count ->
                text(across.at(log2(count)), PANEL_HEIGHT + 18, MUTED, MIDDLE, count.toString()))
            .collect(Collectors.joining());
    String lines =
        Arrays.stream(Mode.values())
            .map(mode -> series(mode, beamSize))
            .collect(Collectors.joining());
    return panel
        .append(cores)
        .append(text(PANEL_WIDTH / 2.0, PANEL_HEIGHT + 38, MUTED, MIDDLE, "cores"))
        .append(idealLine())
        .append(lines)
        .append(labels(beamSize))
        .append("</g>")
        .toString();
  }

  /** What would be ideal: as many times faster as there are more cores, as a straight line. */
  private String idealLine() {
    List<Integer> cores = summary.setups().stream().map(Setup::cores).sorted().toList();
    double fewest = cores.getFirst();
    double most = cores.getLast();
    return line(
        across.at(log2(fewest)),
        up.at(log2(fewest / baseline.cores())),
        across.at(log2(most)),
        up.at(log2(most / baseline.cores())),
        "ideal");
  }

  /** The points of one line in the panel of one size of beam, from few cores to many. */
  private List<Point> points(Mode mode, int beamSize) {
    return summary.setups().stream()
        .filter(setup -> setup.mode() == mode)
        .flatMap(setup ->
            summary
                .speedUp(setup, beamSize)
                .map(speedUp ->
                    new Point(across.at(log2(setup.cores())), up.at(log2(speedUp)), speedUp))
                .stream())
        .toList();
  }

  private String series(Mode mode, int beamSize) {
    List<Point> points = points(mode, beamSize);
    if (points.isEmpty()) {
      return "";
    }
    String path =
        points.stream()
            .map(point -> number(point.x()) + "," + number(point.y()))
            .collect(Collectors.joining(" "));
    String dots =
        points.stream()
            .map(point ->
                "<circle class=\"dot "
                    + mode.label()
                    + "\" cx=\""
                    + number(point.x())
                    + "\" cy=\""
                    + number(point.y())
                    + "\" r=\"5\"/>")
            .collect(Collectors.joining());
    return "<polyline class=\"line " + mode.label() + "\" points=\"" + path + "\"/>" + dots;
  }

  /**
   * The speed-up on the most cores, written at the end of each line: above the end of the line that
   * ends higher and below the end of the other, so the two never lie on each other.
   */
  private String labels(int beamSize) {
    List<Point> ends =
        Arrays.stream(Mode.values())
            .map(mode -> points(mode, beamSize))
            .filter(points -> !points.isEmpty())
            .map(List::getLast)
            .sorted(Comparator.comparingDouble(Point::y))
            .toList();
    StringBuilder labels = new StringBuilder();
    for (int place = 0; place < ends.size(); place++) {
      Point end = ends.get(place);
      // Below the end of the lower line, unless that is where the cores are written.
      double below = end.y() + 21;
      double y = place == 0 || below > PANEL_HEIGHT - 2 ? end.y() - 11 : below;
      labels.append(text(end.x() + 8, y, "primary value", END, Summary.times(end.speedUp())));
    }
    return labels.toString();
  }

  /** A step of the scale upwards: 4× for two steps up, 1/4× for two steps down. */
  private static String tick(int power) {
    long times = 1L << Math.abs(power);
    return power < 0 ? "1/" + times + "×" : times + "×";
  }

  private static double log2(double value) {
    return Math.log(value) / Math.log(2);
  }

  /** A place in the picture, to a tenth of a pixel. */
  private static String number(double value) {
    return String.format(Locale.ROOT, "%.1f", value);
  }

  private static String line(double x1, double y1, double x2, double y2, String style) {
    return "<line class=\""
        + style
        + "\" x1=\""
        + number(x1)
        + "\" y1=\""
        + number(y1)
        + "\" x2=\""
        + number(x2)
        + "\" y2=\""
        + number(y2)
        + "\"/>";
  }

  private static String text(double x, double y, String style, String anchor, String content) {
    return "<text class=\""
        + style
        + "\" x=\""
        + number(x)
        + "\" y=\""
        + number(y)
        + "\" text-anchor=\""
        + anchor
        + "\">"
        + content
        + "</text>";
  }
}
