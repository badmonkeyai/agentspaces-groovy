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

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.gradle.api.InvalidUserDataException;

/**
 * Translates a connection into the starter's nested {@code agentspaces.*} properties (srad/agentspaces-gradle.md
 * §3.1, GP-J-01), which {@code PropertiesLoader.map} binds, and checks the rules a connection must keep:
 * exactly one of {@code join} and {@code founding}; somewhere to dial; plain HTTP only to loopback (GP-J-02);
 * a pinned {@code join} with any beacon off loopback (GP-J-03, decided strict by the owner on 2026-12-14). An
 * {@code aspace-inv1} invite key names the group and somewhere to dial itself (GP-J-05).
 *
 * <p>The beacon's own checks (signature, size cap, private targets) stay in the shipped {@code UrlLocator};
 * this class only sets its options.
 */
public final class ConnectionProperties {

    private ConnectionProperties() {
    }

    /**
     * The starter's nested properties for one connection, with no secret in them.
     *
     * @param c the connection
     * @return the {@code agentspaces} subtree
     * @throws InvalidUserDataException when the connection breaks a rule; the message names the setting
     */
    public static Map<String, Object> tree(ConnectionSpec c) {
        return tree(c, null, null);
    }

    /**
     * The starter's nested properties for one connection, with the keystore and the join credential the build
     * service read when the peer started. The caller keeps the result in memory only: it never logs it, writes it,
     * or hands it to Gradle (GP-J-05, GP-Q-SEC-04).
     *
     * @param c              the connection
     * @param keystore       the keystore directory, or null for an ephemeral identity
     * @param joinCredential the join credential, or null
     * @return the {@code agentspaces} subtree
     * @throws InvalidUserDataException when the connection breaks a rule; the message names the setting
     */
    public static Map<String, Object> tree(ConnectionSpec c, String keystore, String joinCredential) {
        return tree(c, keystore, joinCredential, null, null);
    }

    /**
     * The starter's nested properties for one connection, with the secrets an invite gave the build peer when it
     * started (GP-J-05). The caller keeps the result in memory only (GP-Q-SEC-04).
     *
     * @param c              the connection, its {@code join} set from the invite's delegation when an invite key
     *                       names the group
     * @param keystore       the keystore directory, or null for an ephemeral identity
     * @param joinCredential the join credential, or null
     * @param contentKey     the group's content key in base64, from the invite's secret, or null
     * @param inviteSetting  the setting that holds an {@code aspace-inv1} invite key, or null when there is none
     * @return the {@code agentspaces} subtree
     * @throws InvalidUserDataException when the connection breaks a rule; the message names the setting
     */
    static Map<String, Object> tree(ConnectionSpec c, String keystore, String joinCredential, String contentKey,
                                    String inviteSetting) {
        check(c, inviteSetting);
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("name", c.group());
        if (c.join() != null) {
            group.put("join", c.join());
            // The starter waits this long for the group's verified founding when it starts (GP-J-08).
            group.put("join-timeout-millis", c.joinTimeoutMillis());
        } else {
            group.put("founding", c.founding());
        }
        if (joinCredential != null) {
            group.put("join-credential", joinCredential);
        }
        if (contentKey != null) {
            // The invite's group secret gives the content key, so the build peer reads the group's sealed content.
            group.put("content-key", contentKey);
        }
        if (!c.seeds().isEmpty()) {
            group.put("seeds", c.seeds());
        }
        group.put("spaces", c.spaces().stream().map(s -> Map.of("name", s)).toList());
        if (c.beacon() != null) {
            URI uri = URI.create(c.beacon());
            Map<String, Object> bootstrap = new LinkedHashMap<>();
            bootstrap.put("order", List.of("seeds", "url"));
            bootstrap.put("url", c.beacon());
            bootstrap.put("url-allow-plain", "http".equalsIgnoreCase(uri.getScheme()));
            bootstrap.put("url-allow-private", loopback(uri.getHost()) || c.allowPrivate());
            if (c.beaconPeer() != null) {
                bootstrap.put("beacon-peer", c.beaconPeer());
            }
            group.put("bootstrap", bootstrap);
        }
        Map<String, Object> root = new LinkedHashMap<>();
        if (keystore != null) {
            root.put("keystore", keystore);
        }
        if (c.listen() != null) {
            root.put("bind", c.listen());
        }
        root.put("security", Map.of("profile", c.profile()));
        root.put("groups", List.of(group));
        return root;
    }

    /**
     * Turns on the content swarm and the persistent trees in a connection's properties, for a connection whose tasks
     * share or fetch files (srad/agentspaces-gradle.md §3.2, srad/fileshare.md §3.3). The node store lives in memory,
     * and the piece store sits in a directory of the build, so nothing lands in {@code ~/.agentspaces}.
     *
     * @param tree      the {@code agentspaces} subtree from {@link #tree}, changed in place
     * @param pieces    the directory of the content swarm's piece store, {@code build/tmp/agentspaces/<connection>/content}
     * @return the same tree
     */
    static Map<String, Object> withFiles(Map<String, Object> tree, String pieces) {
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("enabled", true);
        content.put("store", Map.of("backends", List.of("file"), "path", pieces));
        tree.put("content", content);
        Map<String, Object> pdt = new LinkedHashMap<>();
        pdt.put("enabled", true);
        pdt.put("store", Map.of("kind", "memory"));
        tree.put("pdt", pdt);
        return tree;
    }

    /**
     * The rule of {@code pws()} before the address file is read: the PWS names the group and the beacon, so the
     * connection sets none of {@code beacon}, {@code seeds}, {@code join} and {@code founding} (§3.1).
     *
     * @param c the connection as configured
     * @throws InvalidUserDataException when it sets one of them
     */
    static void checkPws(ConnectionSpec c) {
        String where = Messages.where(c.name());
        List<String> set = new java.util.ArrayList<>();
        if (c.beacon() != null) {
            set.add("beacon");
        }
        if (!c.seeds().isEmpty()) {
            set.add("seeds");
        }
        if (c.join() != null) {
            set.add("join");
        }
        if (c.founding() != null) {
            set.add("founding");
        }
        if (!set.isEmpty()) {
            throw new InvalidUserDataException(where + " uses pws(), which names the group and its beacon, so it"
                    + " must not also set " + String.join(", ", set) + ". Remove " + (set.size() == 1 ? "it" : "them")
                    + ", or remove pws()." + Messages.see(Messages.PWS));
        }
    }

    static void check(ConnectionSpec c) {
        check(c, null);
    }

    /**
     * The connection rules, with an {@code aspace-inv1} invite key in {@code inviteSetting} or none. An invite key
     * names the group (its delegation) and somewhere to dial (its social beacon), as the starter's social keys do,
     * so the connection needs neither {@code join} nor {@code beacon}; it may keep {@code join} to pin the group and
     * {@code beacon} to dial its own beacon, and must not set {@code founding} or {@code seeds}.
     *
     * @param c             the connection
     * @param inviteSetting the setting that holds an invite key, or null
     * @throws InvalidUserDataException when the connection breaks a rule; the message names the setting
     */
    static void check(ConnectionSpec c, String inviteSetting) {
        String where = Messages.where(c.name());
        boolean invited = inviteSetting != null;
        if (invited && c.founding() != null) {
            throw Invites.combined(c.name(), inviteSetting, "founding");
        }
        if (invited && !c.seeds().isEmpty()) {
            throw Invites.combined(c.name(), inviteSetting, "seeds");
        }
        if (!invited && (c.join() == null) == (c.founding() == null)) {
            throw new InvalidUserDataException(where + " must name its group with exactly one of 'join' (an"
                    + " aspace:// id), 'founding' (a founding text) and pws(), or with an invite key."
                    + Messages.see(Messages.CONNECTIONS));
        }
        if (c.join() != null && !c.join().startsWith("aspace://")) {
            throw new InvalidUserDataException(where + ".join must be an aspace:// group id, and is '"
                    + c.join() + "'." + Messages.see(Messages.JOIN_PIN));
        }
        if (!invited && c.beacon() == null && c.seeds().isEmpty()) {
            throw new InvalidUserDataException(where + " needs somewhere to dial: set 'beacon' or 'seeds', or use"
                    + " pws() or an invite key." + Messages.see(Messages.CONNECTIONS));
        }
        if (c.pws() && c.beaconPeer() == null) {
            throw new InvalidUserDataException(where + " uses pws(), and the PWS address names no beacon signer."
                    + Messages.see(Messages.PWS));
        }
        if (c.beacon() != null) {
            URI uri;
            try {
                uri = URI.create(c.beacon());
            } catch (IllegalArgumentException e) {
                throw new InvalidUserDataException(where + ".beacon is not a URL: '" + c.beacon() + "'."
                        + Messages.see(Messages.BEACON), e);
            }
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            String host = uri.getHost();
            if (host == null || !(scheme.equals("https") || scheme.equals("http"))) {
                throw new InvalidUserDataException(where + ".beacon must be an https:// URL (http:// only on"
                        + " loopback), and is '" + c.beacon() + "'." + Messages.see(Messages.BEACON));
            }
            boolean loopback = loopback(host);
            if (scheme.equals("http") && !loopback) {
                throw new InvalidUserDataException(where + ".beacon uses plain http:// to " + host + "; use https://,"
                        + " since plain HTTP is accepted only on loopback." + Messages.see(Messages.BEACON));
            }
            // An invite key pins the group itself: its delegation names the group the credential admits to.
            if (!loopback && c.join() == null && !invited) {
                throw new InvalidUserDataException(where + " reads its beacon from " + host + ", so it must pin the"
                        + " group with 'join' (the aspace:// id), so that a substituted beacon cannot move the"
                        + " build into another group." + Messages.see(Messages.JOIN_PIN));
            }
        }
    }

    /**
     * Whether a connection runs the {@code dev-local} profile while it dials a host off loopback (GP-J-11).
     *
     * @param c the connection
     * @return the hosts off loopback it dials under {@code dev-local}; empty when there are none
     */
    static List<String> devLocalOffLoopback(ConnectionSpec c) {
        if (!"dev-local".equals(c.profile())) {
            return List.of();
        }
        List<String> hosts = new java.util.ArrayList<>();
        if (c.beacon() != null) {
            try {
                String host = URI.create(c.beacon()).getHost();
                if (!loopback(host)) {
                    hosts.add(String.valueOf(host));
                }
            } catch (IllegalArgumentException e) {
                hosts.add(c.beacon());
            }
        }
        for (String seed : c.seeds()) {
            String host = seedHost(seed);
            if (!loopback(host)) {
                hosts.add(host);
            }
        }
        return hosts;
    }

    /** The host of {@code host:port}, {@code [v6]:port} or {@code scheme://host:port}. */
    static String seedHost(String seed) {
        String s = seed.trim();
        int scheme = s.indexOf("://");
        if (scheme >= 0) {
            s = s.substring(scheme + 3);
        }
        if (s.startsWith("[")) {
            int end = s.indexOf(']');
            return end < 0 ? s : s.substring(0, end + 1);
        }
        int colon = s.lastIndexOf(':');
        return colon < 0 ? s : s.substring(0, colon);
    }

    /** A loopback host by its literal form; no name is resolved. */
    static boolean loopback(String host) {
        if (host == null) {
            return false;
        }
        String h = host.toLowerCase(Locale.ROOT);
        if (h.startsWith("[") && h.endsWith("]")) {
            h = h.substring(1, h.length() - 1);
        }
        return h.equals("localhost") || h.equals("::1") || h.equals("0:0:0:0:0:0:0:1") || h.matches("127(\\.\\d{1,3}){3}");
    }
}
