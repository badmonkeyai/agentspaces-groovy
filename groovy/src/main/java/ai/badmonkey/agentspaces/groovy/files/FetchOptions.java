/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.files;

import java.nio.file.FileSystems;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * How a fetch runs.
 *
 * @param exclude       patterns of paths to leave out
 * @param timeout       how long to wait for the holders of one blob
 * @param maxTotalBytes the fetch stops before writing past this many bytes
 * @param preserveMode  whether a {@code 100755} entry gets the executable bit (POSIX only)
 * @param overwrite     whether a file that differs from the shared one is replaced; when false it is refused
 */
public record FetchOptions(List<String> exclude, Duration timeout, long maxTotalBytes, boolean preserveMode,
                           boolean overwrite) {

    /** Validates the parts. */
    public FetchOptions {
        exclude = exclude == null ? List.of() : List.copyOf(exclude);
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("timeout must be positive: " + timeout);
        }
        if (maxTotalBytes <= 0) {
            throw new IllegalArgumentException("maxTotalBytes must be positive: " + maxTotalBytes);
        }
    }

    /** No excludes, a two-minute wait, a 1 GiB cap, modes kept on POSIX, and files replaced. */
    public static FetchOptions defaults() {
        boolean posix = FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
        return new FetchOptions(List.of(), FileShareLimits.DEFAULT_FETCH_TIMEOUT, FileShareLimits.DEFAULT_MAX_TOTAL_BYTES,
                posix, true);
    }

    /** These options with other excludes. */
    public FetchOptions withExclude(Collection<String> value) {
        return new FetchOptions(value == null ? List.of() : List.copyOf(value), timeout, maxTotalBytes, preserveMode, overwrite);
    }

    /** These options with another wait. */
    public FetchOptions withTimeout(Duration value) {
        return new FetchOptions(exclude, value, maxTotalBytes, preserveMode, overwrite);
    }

    /** These options with another cap. */
    public FetchOptions withMaxTotalBytes(long value) {
        return new FetchOptions(exclude, timeout, value, preserveMode, overwrite);
    }

    /** These options with modes kept or not. */
    public FetchOptions withPreserveMode(boolean value) {
        return new FetchOptions(exclude, timeout, maxTotalBytes, value, overwrite);
    }

    /** These options with differing files replaced or refused. */
    public FetchOptions withOverwrite(boolean value) {
        return new FetchOptions(exclude, timeout, maxTotalBytes, preserveMode, value);
    }
}
