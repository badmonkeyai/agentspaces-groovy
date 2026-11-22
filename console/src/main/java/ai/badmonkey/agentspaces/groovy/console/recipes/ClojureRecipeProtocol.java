/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console.recipes;
public final class ClojureRecipeProtocol {
    private ClojureRecipeProtocol() {}
    public record Item(String id, String category, int value) {}
    public record Result(String id, int value) {}
}
