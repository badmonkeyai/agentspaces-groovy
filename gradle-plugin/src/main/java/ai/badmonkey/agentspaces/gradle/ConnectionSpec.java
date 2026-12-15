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

import java.util.List;

/**
 * A connection's settings as plain values, read from the build service's parameters when the peer starts. It holds
 * no secret: an invite and a keystore stay with the build service.
 *
 * @param name         the connection's name
 * @param group        the group's local name
 * @param beacon       the beacon URL, or null
 * @param join         the group id, or null
 * @param founding     the founding text, or null
 * @param seeds        the seed addresses
 * @param spaces       the spaces: the connection's own and the ones its tasks name (GP-J-12)
 * @param profile      the security profile
 * @param allowPrivate whether a beacon on a private address is accepted
 * @param pws          whether the connection joins the personal workspace (GP-J-04)
 * @param beaconPeer   the PeerId that must sign the beacon document, or null
 * @param listen       the address the build peer listens on, or null for a dial-only peer (GP-J-07)
 * @param joinTimeoutMillis how long the build peer waits to join (GP-J-08)
 */
public record ConnectionSpec(String name, String group, String beacon, String join, String founding,
                             List<String> seeds, List<String> spaces, String profile, boolean allowPrivate,
                             boolean pws, String beaconPeer, String listen, long joinTimeoutMillis) {

    /** Copies the lists, drops repeated spaces and turns blank strings into null. */
    public ConnectionSpec {
        beacon = blankToNull(beacon);
        join = blankToNull(join);
        founding = blankToNull(founding);
        beaconPeer = blankToNull(beaconPeer);
        listen = blankToNull(listen);
        seeds = seeds == null ? List.of() : List.copyOf(seeds);
        spaces = spaces == null ? List.of() : spaces.stream().distinct().toList();
    }

    /**
     * A connection that is not a PWS connection and does not listen.
     *
     * @param name         the connection's name
     * @param group        the group's local name
     * @param beacon       the beacon URL, or null
     * @param join         the group id, or null
     * @param founding     the founding text, or null
     * @param seeds        the seed addresses
     * @param spaces       the spaces
     * @param profile      the security profile
     * @param allowPrivate whether a beacon on a private address is accepted
     */
    public ConnectionSpec(String name, String group, String beacon, String join, String founding,
                          List<String> seeds, List<String> spaces, String profile, boolean allowPrivate) {
        this(name, group, beacon, join, founding, seeds, spaces, profile, allowPrivate, false, null, null,
                AgentSpacesPluginSupport.DEFAULT_JOIN_TIMEOUT.toMillis());
    }

    /**
     * This PWS connection with what the address file and the beacon gave it.
     *
     * @param beaconUrl the PWS's beacon document URL
     * @param groupId   the group's id
     * @param signer    the PeerId that signs the beacon document
     * @return the resolved connection
     */
    public ConnectionSpec resolvedPws(String beaconUrl, String groupId, String signer) {
        return new ConnectionSpec(name, group, beaconUrl, groupId, founding, seeds, spaces, profile, allowPrivate,
                true, signer, listen, joinTimeoutMillis);
    }

    /**
     * This connection in the group an invite key's delegation names (GP-J-05).
     *
     * @param groupId the group's {@code aspace://} id
     * @return the connection with {@code join} set
     */
    public ConnectionSpec withJoin(String groupId) {
        return new ConnectionSpec(name, group, beacon, groupId, founding, seeds, spaces, profile, allowPrivate, pws,
                beaconPeer, listen, joinTimeoutMillis);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
