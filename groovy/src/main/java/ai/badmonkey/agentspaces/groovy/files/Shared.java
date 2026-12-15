/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.files;

import java.nio.file.Path;
import java.util.List;

/**
 * What a share did.
 *
 * @param space   the space
 * @param items   one item per source, in the order given
 * @param swapped whether the batch changed the map; false when every key already named its root
 */
public record Shared(String space, List<Item> items, boolean swapped) {

    /** Copies the list. */
    public Shared {
        items = List.copyOf(items);
    }

    /** How many keys the batch added or changed. */
    public long changed() {
        return items.stream().filter(i -> i.change() != Change.UNCHANGED).count();
    }

    /** What happened to one key. */
    public enum Change {
        /** The map had no entry for the key. */
        ADDED,
        /** The map's entry named another root, size, mode or media type. */
        CHANGED,
        /** The map's entry already named this blob. */
        UNCHANGED
    }

    /**
     * One shared file.
     *
     * @param key       the map key
     * @param path      the key's path in the space
     * @param file      the file read
     * @param root      the blob root CID
     * @param size      the bytes read
     * @param mode      the entry's mode
     * @param mediaType the entry's media type
     * @param change    what the share did to the key
     * @param noticeId  the entry id of the notice this share wrote, or of the live notice that already names
     *                  the root; null when the space holds neither
     */
    public record Item(String key, String path, Path file, String root, long size, String mode, String mediaType,
                       Change change, String noticeId) {
    }
}
