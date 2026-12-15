/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.files;

import java.nio.file.Path;

/**
 * A file that passed the share checks (srad/fileshare.md §4.1 step 1).
 *
 * @param file      the file's real path
 * @param path      the path it takes in a space; the key is {@code <space>/<path>}
 * @param name      the file name
 * @param size      the size when inspected; the share counts again while it reads
 * @param mediaType the media type
 * @param mode      {@code 100644}, or {@code 100755} for a file its owner may execute on POSIX
 */
public record Inspected(Path file, String path, String name, long size, String mediaType, String mode) {

    /** The map key in a space. */
    public String key(String space) {
        return space + "/" + path;
    }
}
