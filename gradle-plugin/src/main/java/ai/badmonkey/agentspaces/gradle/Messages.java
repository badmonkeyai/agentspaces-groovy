/*
 * Copyright 2026 Bad Monkey, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package ai.badmonkey.agentspaces.gradle;

/**
 * The guide anchors failure messages point at (GP-G-07). Every failure names the connection, the setting and the
 * next thing to do, and ends with the guide section that explains it. The guide is
 * {@code agentspaces-groovy/docs/gradle.md}; these anchor names are stable, so the guide keeps them.
 */
final class Messages {

    /** The guide every failure points into. */
    static final String GUIDE = "agentspaces-groovy/docs/gradle.md";

    /** Naming the group: exactly one of {@code join}, {@code founding} and {@code pws()}, and somewhere to dial. */
    static final String CONNECTIONS = "connections";
    /** HTTPS beacons, plain HTTP only on loopback, private targets. */
    static final String BEACON = "beacon";
    /** The beacon document's signature. */
    static final String BEACON_SIGNATURE = "beacon-signature";
    /** Pinning the group id with {@code join}. */
    static final String JOIN_PIN = "join-pin";
    /** The personal workspace and its four checks. */
    static final String PWS = "pws";
    /** Invites, passed by the name of an environment variable or Gradle property. */
    static final String INVITES = "invites";
    /** Keeping a build peer's identity in a keystore. */
    static final String KEYSTORE = "keystore";
    /** Listening for peers. */
    static final String LISTEN = "listen";
    /** Security profiles. */
    static final String PROFILES = "profiles";
    /** Readiness and the join timeout. */
    static final String JOIN_TIMEOUT = "join-timeout";
    /** Running with {@code --offline}, and optional connections. */
    static final String OFFLINE = "offline";
    /** The spaces a connection declares. */
    static final String SPACES = "spaces";
    /** Sharing files with {@code ShareFiles}: keys, prefixes and the refusals. */
    static final String SHARE_FILES = "share-files";
    /** Fetching files with {@code FetchFiles}: patterns, the destination, refusals, caps and {@code sync}. */
    static final String FETCH_FILES = "fetch-files";
    /** Removing files with {@code RemoveFiles}. */
    static final String REMOVE_FILES = "remove-files";
    /** Keep policies: {@code none()}, {@code holders(n)} and the timeout. */
    static final String KEEP = "keep";

    private Messages() {
    }

    /**
     * The sentence that ends a failure message.
     *
     * @param anchor one of the anchors above
     * @return {@code See agentspaces-groovy/docs/gradle.md#<anchor>.}
     */
    static String see(String anchor) {
        return " See " + GUIDE + "#" + anchor + ".";
    }

    /**
     * A key as a log line shows it: in single quotes, control characters such as NUL written as Java escapes, and
     * cut at 200 characters, so a hostile key cannot break or flood the build output.
     *
     * @param key the key
     * @return the quoted key
     */
    static String quote(String key) {
        if (key == null) {
            return "null";
        }
        StringBuilder out = new StringBuilder("'");
        int shown = Math.min(key.length(), 200);
        for (int i = 0; i < shown; i++) {
            char c = key.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                out.append(String.format("\\u%04x", (int) c));
            } else {
                out.append(c);
            }
        }
        return out.append(shown < key.length() ? "...'" : "'").toString();
    }

    /**
     * The settings path of a connection.
     *
     * @param connection the connection's name
     * @return {@code agentspaces.connections.<name>}
     */
    static String where(String connection) {
        return "agentspaces.connections." + connection;
    }
}
