package io.github.aleksamcode.collider.server.config;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * The S3-compatible storage beam snapshots are kept in.
 *
 * @param bucket the bucket the snapshots go to
 * @param endpoint the address of the storage, for example {@code http://localhost:9000}; empty for
 *     Amazon S3 itself
 * @param region the region of the bucket
 * @param accessKey the access key to sign in with
 * @param secretKey that key's secret
 */
public record StorageSettings(
    String bucket, Optional<String> endpoint, String region, String accessKey, String secretKey) {

  /** The region used when none is set. Storage other than Amazon S3 accepts any. */
  public static final String DEFAULT_REGION = "us-east-1";

  /** Validates the settings. */
  public StorageSettings {
    Objects.requireNonNull(bucket, "bucket");
    Objects.requireNonNull(endpoint, "endpoint");
    Objects.requireNonNull(region, "region");
    Objects.requireNonNull(accessKey, "accessKey");
    Objects.requireNonNull(secretKey, "secretKey");
  }

  /** Where the snapshot of a simulation is kept. Each simulation has one location. */
  public String snapshotLocation(UUID simulationId) {
    return "s3a://" + bucket + "/simulations/" + simulationId;
  }

  /**
   * Leaves out the secret, and whatever in the endpoint could be one, so that logging the settings
   * cannot leak it.
   */
  @Override
  public String toString() {
    return "StorageSettings[bucket="
        + bucket
        + ", endpoint="
        + endpoint.map(Redaction::url).orElse("Amazon S3")
        + ", region="
        + region
        + ", accessKey="
        + accessKey
        + ", secretKey=****]";
  }
}
