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

import ai.badmonkey.agentspaces.social.InviteKey;
import java.util.Collection;
import java.util.Locale;
import java.util.function.Function;
import org.gradle.api.InvalidUserDataException;

/**
 * The plugin's side of an invite (GP-J-05): reading the value by the name the connection gave, when the peer starts;
 * telling an {@code aspace-inv1} key from a join credential; the messages, each ending with its guide anchor; and
 * redaction. Everything about the key itself (its two renderings, the group secret and what derives from it, the
 * delegated credential) is {@code agentspaces-bootstrap-social}'s {@link InviteKey} and its companions, which
 * {@link SocialInvite} wires in.
 *
 * <p>No message here quotes the invite or anything derived from it: they are secrets (GP-Q-SEC-04).
 */
final class Invites {

    /** What redaction puts in place of a secret. */
    static final String REDACTED = "<redacted>";

    private Invites() {
    }

    /**
     * An invite's value and the setting that named it.
     *
     * @param setting {@code inviteEnv} or {@code inviteProperty}
     * @param value   the value, a secret
     */
    record Invite(String setting, String value) {

        @Override
        public String toString() {
            return "Invite[" + setting + "]";
        }
    }

    /**
     * The invite's value, read now by the name the connection gave (GP-J-05).
     *
     * @param connection     the connection's name, for messages
     * @param env            the environment variable's name, or null
     * @param property       the Gradle property's name, or null
     * @param environment    reads an environment variable
     * @param gradleProperty reads a Gradle property
     * @return the invite, or null when the connection names none
     * @throws InvalidUserDataException       when it names both
     * @throws ConnectionUnavailableException when the named value is not set
     */
    static Invite read(String connection, String env, String property, Function<String, String> environment,
                       Function<String, String> gradleProperty) {
        String where = Messages.where(connection);
        if (env != null && property != null) {
            throw new InvalidUserDataException(where + " sets both inviteEnv and inviteProperty; set one."
                    + Messages.see(Messages.INVITES));
        }
        if (env != null) {
            String value = environment.apply(env);
            if (value == null || value.isBlank()) {
                throw new ConnectionUnavailableException("Connection '" + connection + "' reads its invite from the"
                        + " environment variable " + env + " (" + where + ".inviteEnv), which is not set. Set it, or"
                        + " mark the connection optional." + Messages.see(Messages.INVITES), null);
            }
            return new Invite("inviteEnv", value.strip());
        }
        if (property != null) {
            String value = gradleProperty.apply(property);
            if (value == null || value.isBlank()) {
                throw new ConnectionUnavailableException("Connection '" + connection + "' reads its invite from the"
                        + " Gradle property " + property + " (" + where + ".inviteProperty), which is not set. Set it"
                        + " in ~/.gradle/gradle.properties or ORG_GRADLE_PROJECT_" + property + ", or mark the"
                        + " connection optional." + Messages.see(Messages.INVITES), null);
            }
            return new Invite("inviteProperty", value.strip());
        }
        return null;
    }

    /**
     * Whether a value is an {@code aspace-inv1} invite key, in its compact form or its URL form, rather than a join
     * credential the founder issued for this peer. A join credential is passed to the starter as it is.
     *
     * @param value the invite's value
     * @return true for an invite key
     */
    static boolean isKey(String value) {
        String v = value.strip().toLowerCase(Locale.ROOT);
        return v.startsWith(InviteKey.PREFIX)
                || ((v.startsWith("https://") || v.startsWith("http://")) && v.contains("/j/"));
    }

    /**
     * Parses an invite key through {@link InviteKey#parse(String)}.
     *
     * @param connection the connection's name
     * @param setting    the setting that named the invite
     * @param value      the key
     * @return the key
     * @throws InvalidUserDataException when it does not parse; the message does not quote it
     */
    static InviteKey parse(String connection, String setting, String value) {
        try {
            return InviteKey.parse(value);
        } catch (RuntimeException e) {
            // The library's reasons name the part that failed; one about a character quotes it, so it is dropped.
            String reason = String.valueOf(e.getMessage());
            String detail = reason.contains("'") || reason.equals("null") ? "" : " (" + reason + ")";
            throw new InvalidUserDataException(where(connection, setting) + " holds an invite that is not a valid "
                    + InviteKey.PREFIX + " key" + detail + ". Check that it was copied whole, or ask the group for a"
                    + " new one." + Messages.see(Messages.INVITES));
        }
    }

    /** The invite key carries a delegation that is not one. */
    static InvalidUserDataException badDelegation(String connection, String setting, String source) {
        return new InvalidUserDataException(where(connection, setting) + " holds an invite whose delegation (from "
                + source + ") does not parse, or does not delegate to the invite's key. Ask the group for a new"
                + " invite." + Messages.see(Messages.INVITES));
    }

    /** A setting the invite configures itself is also set. */
    static InvalidUserDataException combined(String connection, String setting, String other) {
        return new InvalidUserDataException(Messages.where(connection) + " sets '" + other + "' together with an "
                + InviteKey.PREFIX + " invite in " + setting + ". The invite names the group and how to reach it, so"
                + " remove '" + other + "'. Keep 'join' to pin the group, and 'beacon' to dial through your own"
                + " beacon." + Messages.see(Messages.INVITES));
    }

    /** {@code join} pins another group than the invite's delegation names (GP-J-03). */
    static InvalidUserDataException pinMismatch(String connection, String setting, String pinned, String invited) {
        return new InvalidUserDataException(Messages.where(connection) + ".join pins the group " + pinned
                + ", but the invite in " + setting + " admits to the group " + invited + ". Check join, or the"
                + " invite." + Messages.see(Messages.JOIN_PIN));
    }

    /** The invite's social beacon could not be asked, or gave no group or delegation. */
    static ConnectionUnavailableException socialUnavailable(String connection, String setting, String host,
                                                            String reason) {
        return new ConnectionUnavailableException("Connection '" + connection + "' could not resolve the invite in "
                + where(connection, setting) + " at its social beacon " + host + ": " + reason.strip()
                + (reason.strip().endsWith(".") ? "" : ".") + " Check that the beacon is reachable and still lists"
                + " the invite, or ask the group for an invite key that carries its delegation."
                + Messages.see(Messages.INVITES), null);
    }

    /**
     * The text with every secret replaced.
     *
     * @param text    the text
     * @param secrets the secrets: the invite, the credential and the content key
     * @return the redacted text
     */
    static String redact(String text, Collection<String> secrets) {
        String out = text;
        for (String secret : secrets) {
            if (secret != null && !secret.isEmpty()) {
                out = out.replace(secret, REDACTED);
            }
        }
        return out;
    }

    private static String where(String connection, String setting) {
        return Messages.where(connection) + "." + setting;
    }
}
