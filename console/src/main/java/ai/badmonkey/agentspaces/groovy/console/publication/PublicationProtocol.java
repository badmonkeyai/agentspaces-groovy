/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console.publication;
public final class PublicationProtocol {
    private PublicationProtocol() {}
    public record DatasetQuery(String requestId, String asset) {}
    public record DatasetReply(String requestId, String asset, String revision, String rowsJson) {}
}
