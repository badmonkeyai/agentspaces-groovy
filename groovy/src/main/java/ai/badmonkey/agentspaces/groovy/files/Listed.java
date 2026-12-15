/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.files;

/**
 * A key of the merged {@code file-share} map under a space, joined with the space's newest live notice for it.
 *
 * @param key       the map key, {@code <space>/<path>}
 * @param path      the key's path in the space
 * @param root      the blob root CID
 * @param size      the size the entry claims
 * @param mode      the entry's mode
 * @param mediaType the entry's media type
 * @param notice    the newest live notice for the key, or null
 */
public record Listed(String key, String path, String root, long size, String mode, String mediaType, Notice notice) {

    /**
     * A live {@code SharedFile} notice.
     *
     * @param entryId  the notice's entry id
     * @param name     the file name it gives
     * @param root     the root it names, which can be older than the map's
     * @param sharedAt when it was written, epoch milliseconds
     * @param sharer   the PeerID of its issuer
     * @param mine     whether this peer wrote it
     */
    public record Notice(String entryId, String name, String root, long sharedAt, String sharer, boolean mine) {
    }
}
