/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console.files;
/** Metadata only. Bytes live in the group's content/PDT tree, never in an inline message. */
public record SharedFile(String location, String key, String name, String root, long size, String mediaType, long sharedAt) {}
