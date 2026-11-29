package io.github.aleksamcode.collider.spark;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import org.apache.hadoop.fs.ChecksumException;
import org.apache.hadoop.fs.FileStatus;
import org.apache.hadoop.fs.FileSystem;
import org.apache.hadoop.fs.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What a location says about one version of its snapshot, and the files that record it.
 *
 * <p>Every version has a manifest file and a folder of particles, both named after the version.
 * Saving adds a new pair and never changes one that is there. The current snapshot is the one with
 * the newest manifest that was written completely, which a manifest shows by its last line. A
 * manifest that is empty or cut short is what an interrupted save leaves behind, and is passed over
 * in favour of the one before it. This does not rely on the storage replacing a file in one step.
 *
 * @param version number of the snapshot, which names its manifest and the folder of its particles
 * @param partitions number of partitions the saved beam had, including empty ones
 * @param completedRuns number of runs the simulation had completed when it was saved
 */
record SnapshotManifest(long version, int partitions, int completedRuns) implements Serializable {

  private static final Logger LOG = LoggerFactory.getLogger(SnapshotManifest.class);

  /** Start of the name of a manifest file. Spark ignores names that start with an underscore. */
  private static final String MANIFEST_PREFIX = "_snapshot-";

  /** Start of the name of a folder of particles. */
  private static final String DATA_PREFIX = "data-";

  private static final String VERSION_KEY = "version";
  private static final String PARTITIONS_KEY = "partitions";
  private static final String COMPLETED_RUNS_KEY = "completedRuns";

  /** The last line of a manifest. A manifest without it was not written completely. */
  private static final String COMPLETE_KEY = "complete";

  /** The folder holding the particles of a version. */
  static Path dataFolder(Path root, long version) {
    return new Path(root, DATA_PREFIX + version);
  }

  /** The folder holding the particles of this version. */
  Path dataFolder(Path root) {
    return dataFolder(root, version);
  }

  /**
   * Finds the manifest of the current snapshot: the newest one that was written completely.
   *
   * @return the manifest, or empty if the location holds no completely saved snapshot
   */
  static Optional<SnapshotManifest> current(FileSystem files, Path root) throws IOException {
    if (!files.exists(root)) {
      return Optional.empty();
    }
    List<Path> newestFirst =
        Arrays.stream(files.listStatus(root))
            .map(FileStatus::getPath)
            .filter(path -> versionOf(path).isPresent())
            .sorted(
                Comparator.comparingLong((Path path) -> versionOf(path).orElseThrow()).reversed())
            .toList();
    for (Path file : newestFirst) {
      Optional<SnapshotManifest> manifest = read(files, file);
      if (manifest.isPresent()) {
        return manifest;
      }
      LOG.warn("Passing over the incomplete snapshot manifest {}", file);
    }
    return Optional.empty();
  }

  /** The version in the name of a manifest file, or empty if the file is not a manifest. */
  private static Optional<Long> versionOf(Path file) {
    String name = file.getName();
    if (!name.startsWith(MANIFEST_PREFIX)) {
      return Optional.empty();
    }
    try {
      return Optional.of(Long.parseLong(name.substring(MANIFEST_PREFIX.length())));
    } catch (NumberFormatException e) {
      return Optional.empty();
    }
  }

  /** Reads one manifest file, or returns empty if it was not written completely. */
  private static Optional<SnapshotManifest> read(FileSystem files, Path file) throws IOException {
    Properties properties = new Properties();
    try (InputStream in = files.open(file)) {
      properties.load(in);
    } catch (ChecksumException e) {
      // A file system that checks its files reports one cut short this way.
      return Optional.empty();
    }
    if (!"true".equals(properties.getProperty(COMPLETE_KEY))) {
      return Optional.empty();
    }
    try {
      return Optional.of(
          new SnapshotManifest(
              Long.parseLong(properties.getProperty(VERSION_KEY, "")),
              Integer.parseInt(properties.getProperty(PARTITIONS_KEY, "")),
              Integer.parseInt(properties.getProperty(COMPLETED_RUNS_KEY, ""))));
    } catch (NumberFormatException e) {
      return Optional.empty();
    }
  }

  /**
   * Writes this manifest to a file of its own, which makes its version the current snapshot. The
   * line that marks it complete comes last, so a manifest that was cut short at any point is
   * recognised as such.
   */
  void write(FileSystem files, Path root) throws IOException {
    String text =
        VERSION_KEY
            + "="
            + version
            + "\n"
            + PARTITIONS_KEY
            + "="
            + partitions
            + "\n"
            + COMPLETED_RUNS_KEY
            + "="
            + completedRuns
            + "\n"
            + COMPLETE_KEY
            + "=true\n";
    // Overwriting only ever replaces what an interrupted save with this version left behind.
    try (OutputStream out = files.create(new Path(root, MANIFEST_PREFIX + version), true)) {
      out.write(text.getBytes(StandardCharsets.UTF_8));
    }
  }

  /**
   * Deletes the manifests and particle folders of every other version. This is tidying up after a
   * save that has already succeeded, so a failure here is logged and otherwise ignored: what is
   * left behind is never used, and the next save tries again.
   */
  void removeOtherVersions(FileSystem files, Path root) {
    String currentData = DATA_PREFIX + version;
    String currentManifest = MANIFEST_PREFIX + version;
    try {
      for (FileStatus entry : files.listStatus(root)) {
        String name = entry.getPath().getName();
        boolean oldData = name.startsWith(DATA_PREFIX) && !name.equals(currentData);
        boolean oldManifest = name.startsWith(MANIFEST_PREFIX) && !name.equals(currentManifest);
        if (oldData || oldManifest) {
          files.delete(entry.getPath(), true);
        }
      }
    } catch (IOException e) {
      LOG.warn(
          "The snapshot at {} was saved, but older data could not be removed."
              + " The next save will try again.",
          root,
          e);
    }
  }
}
