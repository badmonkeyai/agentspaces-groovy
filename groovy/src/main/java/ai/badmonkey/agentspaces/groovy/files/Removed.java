/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.files;

import java.util.List;

/**
 * What a remove did.
 *
 * @param space            the space
 * @param keys             the keys removed from the map
 * @param swapped          whether the map changed
 * @param noticesCancelled this peer's notices for those keys that the remove cancelled
 * @param noticesLeft      this peer's live notices for those keys that it could not cancel, because an earlier
 *                         process wrote them; they lapse with their lease
 */
public record Removed(String space, List<String> keys, boolean swapped, int noticesCancelled, int noticesLeft) {

    /** Copies the list. */
    public Removed {
        keys = List.copyOf(keys);
    }
}
