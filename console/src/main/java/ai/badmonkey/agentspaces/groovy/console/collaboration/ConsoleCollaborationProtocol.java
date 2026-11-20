/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console.collaboration;
/** Fixed wire schemas. Remote sources are data, never compiled by receipt. */
public final class ConsoleCollaborationProtocol {
    private ConsoleCollaborationProtocol() {}
    public record Chat(String id, String nickname, long sent, String text) {}
    public record NotebookPart(String notebook, String revision, long sent, int index, int count, String hash, String text) {}
    public record NotebookNetwork(String notebook, String json, long sent) {}
    public record EditPart(String notebook, String owner, String request, String baseHash, int index, int count, String hash, String text) {}
    public record EditDecision(String notebook, String request, String editor, String status, String hash, String message, long sent) {}
    public record EditorPresence(String notebook, String owner, String file, String cell, String nickname, String color, int dot, int mark, long sent) {}
    public record Presence(String notebook, String nickname, String selected, String running, long sent) {}
}
