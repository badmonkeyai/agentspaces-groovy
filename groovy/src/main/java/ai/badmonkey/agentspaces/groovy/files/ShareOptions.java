/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.files;

/**
 * How a share runs.
 *
 * @param maxTotalBytes the cap on the bytes the batch reads, counted while reading
 */
public record ShareOptions(long maxTotalBytes) {

    /** Validates the cap. */
    public ShareOptions {
        if (maxTotalBytes <= 0) {
            throw new IllegalArgumentException("maxTotalBytes must be positive: " + maxTotalBytes);
        }
    }

    /** A cap of {@link FileShareLimits#DEFAULT_MAX_TOTAL_BYTES}. */
    public static ShareOptions defaults() {
        return new ShareOptions(FileShareLimits.DEFAULT_MAX_TOTAL_BYTES);
    }

    /** These options with another cap. */
    public ShareOptions withMaxTotalBytes(long value) {
        return new ShareOptions(value);
    }
}
