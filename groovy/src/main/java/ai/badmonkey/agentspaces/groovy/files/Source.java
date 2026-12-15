/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.files;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * A file to share and the path it takes in the space (srad/agentspaces-gradle.md GP-F-02). With no prefix the
 * path is the file's path relative to the project. With a prefix it is {@code <prefix>/<path relative to base>}.
 * Either way the file must sit inside the project.
 *
 * @param project the project directory
 * @param file    the file
 * @param base    the directory the path is relative to when {@code prefix} is set; the project otherwise
 * @param prefix  the leading path, or null
 */
public record Source(Path project, Path file, Path base, String prefix) {

    /** Validates the parts. */
    public Source {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(file, "file");
        if (base == null) {
            base = project;
        }
        if (prefix != null) {
            prefix = trimSlashes(prefix);
            if (!prefix.isEmpty()) {
                SafePaths.check(prefix);
            }
        }
    }

    /** A file whose path is its path relative to the project. */
    public static Source of(Path project, Path file) {
        return new Source(project, file, project, null);
    }

    /** A file whose path is {@code <prefix>/<path relative to base>}. */
    public static Source of(Path project, Path file, Path base, String prefix) {
        return new Source(project, file, base, prefix);
    }

    /**
     * The sources a file or a directory gives. A directory gives its regular files, in path order, and leaves
     * out symbolic links and hidden names (those starting with {@code .}), as spacewalk does. With a prefix, the
     * paths are relative to the directory, or to the file's parent for a single file.
     *
     * @param project the project directory
     * @param source  a file or a directory inside the project
     * @param prefix  the leading path, or null for paths relative to the project
     * @return the sources
     */
    public static List<Source> walk(Path project, Path source, String prefix) {
        Objects.requireNonNull(source, "source");
        if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
            Path parent = source.toAbsolutePath().getParent();
            return List.of(new Source(project, source, prefix == null ? project : parent, prefix));
        }
        List<Source> out = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(source)) {
            paths.filter(p -> !p.equals(source))
                    .filter(p -> !hidden(source, p))
                    .filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                    .sorted()
                    .forEach(p -> out.add(new Source(project, p, prefix == null ? project : source, prefix)));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot list " + source, e);
        }
        return out;
    }

    private static boolean hidden(Path root, Path file) {
        for (Path part : root.relativize(file)) {
            if (part.toString().startsWith(".")) {
                return true;
            }
        }
        return false;
    }

    private static String trimSlashes(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && value.charAt(start) == '/') {
            start++;
        }
        while (end > start && value.charAt(end - 1) == '/') {
            end--;
        }
        return value.substring(start, end);
    }
}
