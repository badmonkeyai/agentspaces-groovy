/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console.files;

/**
 * The notice of a shared file (srad/fileshare.md §3.1): metadata only, written into a space after the
 * {@code file-share} map names the file. The bytes live in the group's content and persistent-tree store and
 * never travel inside an entry. The record lives in the {@code agentspaces-groovy} library and keeps the package
 * and class name it had in the console, so its wire name stays
 * {@code ai.badmonkey.agentspaces.groovy.console.files.SharedFile#v1} and its encoding stays the same.
 *
 * @param location  always {@code file-share}
 * @param key       the map key, {@code <space>/<path>}
 * @param name      the file name
 * @param root      the blob root CID
 * @param size      the file size in bytes
 * @param mediaType the media type
 * @param sharedAt  when the sharer wrote the notice, epoch milliseconds
 */
public record SharedFile(String location, String key, String name, String root, long size, String mediaType, long sharedAt) {}
