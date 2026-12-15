/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.files;

/**
 * The peer runs without a capability file sharing needs (srad/fileshare.md §3.3). {@link #missing()} names it,
 * so a host can word its own advice.
 */
public final class FileShareUnavailableException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    /** The persistent trees, {@code agentspaces.pdt.enabled}. */
    public static final String PDT = "pdt";

    /** The content swarm, {@code agentspaces.content.enabled}. */
    public static final String CONTENT = "content";

    private final String missing;

    FileShareUnavailableException(String missing, String message) {
        super(message);
        this.missing = missing;
    }

    /** {@link #PDT} or {@link #CONTENT}. */
    public String missing() {
        return missing;
    }
}
