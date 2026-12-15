/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.files;

/**
 * A key a fetch did not write, and why.
 *
 * @param key    the map key
 * @param reason the reason
 * @param writer the PeerID of the key's newest live notice, or null when the space holds none
 */
public record Refusal(String key, String reason, String writer) {
}
