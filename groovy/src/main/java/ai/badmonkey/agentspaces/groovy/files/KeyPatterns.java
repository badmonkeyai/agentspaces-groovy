/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.files;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Selects paths by exact path or glob: {@code *} matches within a segment, {@code ?} one character of a segment,
 * {@code **} any number of segments, a trailing {@code /} everything under a directory, and {@code \} escapes
 * the next character (a key never holds a backslash, so an escaped path is always exact).
 */
final class KeyPatterns {

    private final Set<String> exact = new LinkedHashSet<>();
    private final List<Pattern> globs = new ArrayList<>();

    private KeyPatterns() {
    }

    static KeyPatterns of(Collection<String> patterns) {
        Objects.requireNonNull(patterns, "patterns");
        KeyPatterns out = new KeyPatterns();
        for (String pattern : patterns) {
            Objects.requireNonNull(pattern, "pattern");
            if (pattern.isEmpty()) {
                throw new IllegalArgumentException("an empty pattern selects nothing; use ** for every file");
            }
            String p = pattern.endsWith("/") ? pattern + "**" : pattern;
            if (isGlob(p)) {
                out.globs.add(Pattern.compile(regex(p), Pattern.DOTALL));
            } else {
                out.exact.add(unescape(p));
            }
        }
        return out;
    }

    /** The paths named exactly, with no wildcard. */
    Set<String> exact() {
        return exact;
    }

    boolean matches(String path) {
        if (exact.contains(path)) {
            return true;
        }
        for (Pattern glob : globs) {
            if (glob.matcher(path).matches()) {
                return true;
            }
        }
        return false;
    }

    /** A path as a pattern that matches only itself. */
    static String literal(String path) {
        StringBuilder out = new StringBuilder(path.length());
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c == '*' || c == '?' || c == '\\') {
                out.append('\\');
            }
            out.append(c);
        }
        return out.toString();
    }

    private static boolean isGlob(String pattern) {
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == '*' || c == '?') {
                return true;
            }
        }
        return false;
    }

    private static String unescape(String pattern) {
        StringBuilder out = new StringBuilder(pattern.length());
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c == '\\' && i + 1 < pattern.length()) {
                c = pattern.charAt(++i);
            }
            out.append(c);
        }
        return out.toString();
    }

    private static String regex(String glob) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            if (c == '\\' && i + 1 < glob.length()) {
                out.append(Pattern.quote(String.valueOf(glob.charAt(++i))));
            } else if (c == '*') {
                if (i + 1 < glob.length() && glob.charAt(i + 1) == '*') {
                    i++;
                    if (i + 1 < glob.length() && glob.charAt(i + 1) == '/') {
                        i++;
                        out.append("(?:.*/)?");
                    } else {
                        out.append(".*");
                    }
                } else {
                    out.append("[^/]*");
                }
            } else if (c == '?') {
                out.append("[^/]");
            } else {
                out.append(Pattern.quote(String.valueOf(c)));
            }
        }
        return out.toString();
    }
}
