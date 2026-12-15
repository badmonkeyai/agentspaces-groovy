/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.files;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Optional;

/**
 * The key grammar and write confinement of the file API (srad/agentspaces-gradle.md GP-F-06, GP-Q-SEC-05). A
 * path, the part of a key after {@code <space>/}, is {@code /}-separated names. {@link #refusal} refuses a path
 * that is empty or longer than {@link FileShareLimits#MAX_PATH_LENGTH}, starts with {@code /}, holds a
 * {@code \}, a NUL or another control character, has an empty, {@code .} or {@code ..} segment, or has a segment
 * that starts with a drive letter. {@link #resolve} also refuses a path whose resolved file leaves the
 * destination or passes through a symbolic link or a non-directory inside it.
 */
public final class SafePaths {

    private SafePaths() {
    }

    /**
     * Why a path is refused.
     *
     * @param path the path after {@code <space>/}
     * @return the reason, or empty when the path is safe
     */
    public static Optional<String> refusal(String path) {
        if (path == null || path.isEmpty()) {
            return Optional.of("an empty path");
        }
        if (path.length() > FileShareLimits.MAX_PATH_LENGTH) {
            return Optional.of("a path longer than " + FileShareLimits.MAX_PATH_LENGTH + " characters");
        }
        if (path.charAt(0) == '/') {
            return Optional.of("a leading '/'");
        }
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c == '\\') {
                return Optional.of("a backslash");
            }
            if (c == 0) {
                return Optional.of("a NUL");
            }
            if (c < 0x20 || c == 0x7f) {
                return Optional.of("a control character");
            }
        }
        for (String segment : path.split("/", -1)) {
            if (segment.isEmpty()) {
                return Optional.of("an empty segment");
            }
            if (segment.equals(".") || segment.equals("..")) {
                return Optional.of("a '" + segment + "' segment");
            }
            if (segment.length() >= 2 && segment.charAt(1) == ':' && isAsciiLetter(segment.charAt(0))) {
                return Optional.of("a drive letter");
            }
        }
        return Optional.empty();
    }

    /**
     * Checks a path.
     *
     * @param path the path after {@code <space>/}
     * @return the path
     * @throws IllegalArgumentException naming the path and the reason when it is refused
     */
    public static String check(String path) {
        Optional<String> refusal = refusal(path);
        if (refusal.isPresent()) {
            throw new IllegalArgumentException("refused " + quote(path) + ": " + refusal.get());
        }
        return path;
    }

    /**
     * Checks a space name: not empty, no {@code /}, no {@code \} and no control character.
     *
     * @param space the space
     * @return the space
     * @throws IllegalArgumentException when the name cannot prefix a key
     */
    public static String checkSpace(String space) {
        if (space == null || space.isBlank()) {
            throw new IllegalArgumentException("name the space");
        }
        for (int i = 0; i < space.length(); i++) {
            char c = space.charAt(i);
            if (c == '/' || c == '\\' || c < 0x20 || c == 0x7f) {
                throw new IllegalArgumentException(quote(space) + " is no space name: it holds '/', '\\' or a control character");
            }
        }
        return space;
    }

    /**
     * Resolves a path inside a destination directory. The path must pass {@link #check}, the result must stay
     * under the destination, and every directory between them that exists must be a plain directory.
     *
     * @param destination the directory the file goes under
     * @param path        the path after {@code <space>/}
     * @return the file the path names
     * @throws IllegalArgumentException when the path is refused
     */
    public static Path resolve(Path destination, String path) {
        check(path);
        Path root = destination.toAbsolutePath().normalize();
        String[] segments = path.split("/");
        Path target = root;
        try {
            for (String segment : segments) {
                target = target.resolve(segment);
            }
        } catch (InvalidPathException e) {
            throw new IllegalArgumentException("refused " + quote(path) + ": not a path on this system (" + e.getReason() + ")");
        }
        target = target.normalize();
        if (!target.startsWith(root) || target.equals(root) || target.getNameCount() != root.getNameCount() + segments.length) {
            throw new IllegalArgumentException("refused " + quote(path) + ": it leaves the destination");
        }
        Path directory = root;
        for (int i = 0; i < segments.length - 1; i++) {
            directory = directory.resolve(segments[i]);
            if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)
                    && (Files.isSymbolicLink(directory) || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))) {
                throw new IllegalArgumentException("refused " + quote(path) + ": " + directory + " is not a plain directory");
            }
        }
        return target;
    }

    /** The path relative to a base, with {@code /} separators. */
    static String relative(Path base, Path file) {
        Path relative = base.relativize(file);
        StringBuilder out = new StringBuilder();
        for (Path part : relative) {
            if (!out.isEmpty()) {
                out.append('/');
            }
            out.append(part);
        }
        return out.toString();
    }

    static void createDirectories(Path destination, Path target) {
        Path root = destination.toAbsolutePath().normalize();
        Path parent = target.getParent();
        try {
            Files.createDirectories(root);
            if (parent != null && !parent.equals(root)) {
                Files.createDirectories(parent);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot create " + parent, e);
        }
    }

    static String quote(String path) {
        if (path == null) {
            return "null";
        }
        StringBuilder out = new StringBuilder("'");
        int shown = Math.min(path.length(), 200);
        for (int i = 0; i < shown; i++) {
            char c = path.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                out.append(String.format("\\u%04x", (int) c));
            } else {
                out.append(c);
            }
        }
        if (shown < path.length()) {
            out.append("...");
        }
        return out.append('\'').toString();
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }
}
