/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
/**
 * The Groovy library's file API (srad/agentspaces-gradle.md §3.8, GP-L-01): {@link
 * ai.badmonkey.agentspaces.groovy.files.FileShare} shares, lists, fetches and removes files through a group's
 * {@code file-share} map with the conventions of srad/fileshare.md §3, {@link
 * ai.badmonkey.agentspaces.groovy.files.SafePaths} checks map keys and confines writes, and {@link
 * ai.badmonkey.agentspaces.groovy.files.FileShareLimits} holds the constants.
 *
 * <p>The package is plain Java. It refers to no Groovy type and to no other package of the library except the
 * {@code SharedFile} notice record (GP-L-02), so any JVM host can load it, including a Gradle plugin on Gradle's
 * Groovy 4. Groovy code reaches it through {@code FilesExtensions}.
 */
package ai.badmonkey.agentspaces.groovy.files;
