/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.files;

import java.nio.file.Path;
import java.util.List;

/**
 * What a fetch did.
 *
 * @param space       the space
 * @param destination the directory written under
 * @param written     the files written
 * @param unchanged   the files already in place with the shared content, left as they were
 * @param refused     the keys refused: a hostile path, a size past a cap, a blob no holder delivered, a mismatch
 * @param skipped     the symbolic-link entries, which a fetch never writes
 * @param bytes       the bytes written
 */
public record Fetched(String space, Path destination, List<Item> written, List<Item> unchanged, List<Refusal> refused,
                      List<Refusal> skipped, long bytes) {

    /** Copies the lists. */
    public Fetched {
        written = List.copyOf(written);
        unchanged = List.copyOf(unchanged);
        refused = List.copyOf(refused);
        skipped = List.copyOf(skipped);
    }

    /**
     * One file in place.
     *
     * @param key  the map key
     * @param path the key's path in the space
     * @param file the file under the destination
     * @param root the blob root CID
     * @param size the size in bytes
     */
    public record Item(String key, String path, Path file, String root, long size) {
    }
}
