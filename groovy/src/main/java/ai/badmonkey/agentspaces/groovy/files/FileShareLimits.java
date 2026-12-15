/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.files;

import ai.badmonkey.agentspaces.groovy.console.files.SharedFile;

import java.time.Duration;

/** The names and limits every file-share client follows (srad/fileshare.md §3.1 and §3.2). */
public final class FileShareLimits {

    /** The tree ref that indexes the group's shared files. */
    public static final String MAP_NAME = "file-share";

    /** The {@code location} field and tag of a notice. */
    public static final String LOCATION = "file-share";

    /** The wire name of the notice record. */
    public static final String NOTICE_TYPE = SharedFile.class.getName() + "#v1";

    /** The largest file a share takes or a fetch writes, counted while the bytes are read. */
    public static final long MAX_FILE_BYTES = 64L * 1024 * 1024;

    /** The lease of a notice. */
    public static final Duration NOTICE_LEASE = Duration.ofMinutes(30);

    /** The default cap on the bytes one share or one fetch moves. */
    public static final long DEFAULT_MAX_TOTAL_BYTES = 1L << 30;

    /** How long a fetch waits for the holders of one blob by default. */
    public static final Duration DEFAULT_FETCH_TIMEOUT = Duration.ofMinutes(2);

    /** The longest path a key may carry after its space. */
    public static final int MAX_PATH_LENGTH = 4096;

    /** How many notices a list or a fetch reads from a space to join with the map. */
    static final int NOTICE_READ_LIMIT = 4096;

    private FileShareLimits() {
    }
}
