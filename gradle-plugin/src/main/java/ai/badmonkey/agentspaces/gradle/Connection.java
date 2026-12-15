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

import java.time.Duration;
import java.util.Arrays;
import javax.inject.Inject;
import org.gradle.api.Named;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;

/**
 * One connection: how the build reaches one group (srad/agentspaces-gradle.md §3.1). Exactly one of
 * {@link #getJoin() join}, {@link #getFounding() founding} and {@link #pws()} names the group;
 * {@link #getBeacon() beacon} and {@link #getSeeds() seeds} say where to dial. Every setting is a Gradle property,
 * so the Groovy and Kotlin DSLs read the same and the configuration cache keeps them (GP-B-04, GP-B-05).
 *
 * <p>A connection holds no secret value. An invite is the name of an environment variable or a Gradle property, and
 * a keystore is a directory; the build service reads both when the peer starts (GP-J-05, GP-J-06).
 */
public abstract class Connection implements Named {

    private final String name;

    /**
     * Created by Gradle for each entry of {@code agentspaces.connections}.
     *
     * @param name the connection's name
     */
    @Inject
    public Connection(String name) {
        this.name = name;
    }

    @Override
    public String getName() {
        return name;
    }

    /** @return the beacon document's URL; HTTPS except for loopback hosts */
    public abstract Property<String> getBeacon();

    /** @return the group's {@code aspace://} id; required with a beacon that is not on loopback */
    public abstract Property<String> getJoin();

    /** @return the group's founding text, for a group founded from text */
    public abstract Property<String> getFounding();

    /** @return the seed addresses, {@code host:port} or {@code scheme://host:port} */
    public abstract ListProperty<String> getSeeds();

    /** @return the group's local name; the connection's name by default */
    public abstract Property<String> getGroup();

    /** @return the spaces the build uses in the group */
    public abstract ListProperty<String> getSpaces();

    /** @return the security profile: {@code mtls} (the starter's default), {@code dev-local}, ... */
    public abstract Property<String> getProfile();

    /** @return whether a beacon on a private address is accepted */
    public abstract Property<Boolean> getAllowPrivate();

    /** @return whether a task skips, with a warning, when the group cannot be reached */
    public abstract Property<Boolean> getOptional();

    /** @return how long the build peer waits for a member before a task fails (60 s by default) */
    public abstract Property<Duration> getJoinTimeout();

    /** @return whether the connection joins the personal workspace; set by {@link #pws()} */
    public abstract Property<Boolean> getPws();

    /** @return the name of the environment variable that holds the invite */
    public abstract Property<String> getInviteEnv();

    /** @return the name of the Gradle property that holds the invite */
    public abstract Property<String> getInviteProperty();

    /** @return the directory that keeps the build peer's identity; none means an ephemeral identity */
    public abstract DirectoryProperty getKeystore();

    /** @return whether the keystore may sit inside the project directory (false by default) */
    public abstract Property<Boolean> getAllowKeystoreInProject();

    /** @return the address the build peer listens on, such as {@code 0.0.0.0:7700}; none means dial-only */
    public abstract Property<String> getListen();

    /**
     * The spaces the connection's tasks name (GP-J-12), collected at configuration time. A build file sets
     * {@link #getSpaces() spaces}; the plugin's task types add to this through {@link #taskSpace(Provider)}.
     *
     * @return the spaces the tasks name
     */
    public abstract ListProperty<String> getTaskSpaces();

    /**
     * Joins the personal workspace on this machine (GP-J-04): its address file names the beacon, its signer and the
     * home group, and the connection uses the {@code dev-local} profile unless it sets {@code profile}. It excludes
     * {@code beacon}, {@code seeds}, {@code join} and {@code founding}. Nothing is read until a task runs.
     */
    public void pws() {
        getPws().set(true);
    }

    /**
     * Declares a space a task of this connection names, so the build peer opens it (GP-J-12). The plugin's task
     * types call this when they are configured.
     *
     * @param space the space's name
     */
    public void taskSpace(Provider<String> space) {
        getTaskSpaces().add(space);
    }

    /**
     * Whether a task of this connection shares or fetches files, collected at configuration time (§3.2). The build
     * peer runs the content swarm and the persistent trees when any value is true. A build file leaves it alone; the
     * plugin's file task types add to it through {@link #taskFiles(Provider)}.
     *
     * @return one value per task of the plugin's types: true for a file task of this connection
     */
    public abstract ListProperty<Boolean> getTaskFiles();

    /**
     * Declares whether a task of this connection works with files, so the build peer turns on the content swarm and
     * the persistent trees (§3.2). The plugin's task types call this when they are configured, as they call
     * {@link #taskSpace(Provider)}.
     *
     * @param uses true when the task shares, fetches or removes files through this connection
     */
    public void taskFiles(Provider<Boolean> uses) {
        getTaskFiles().add(uses);
    }

    /**
     * Adds seed addresses.
     *
     * @param addresses the addresses
     */
    public void seeds(String... addresses) {
        getSeeds().addAll(Arrays.asList(addresses));
    }

    /**
     * Adds spaces.
     *
     * @param names the space names
     */
    public void spaces(String... names) {
        getSpaces().addAll(Arrays.asList(names));
    }

    /**
     * Sets the join timeout from text such as {@code 30s}, {@code 2m} or an ISO-8601 duration.
     *
     * @param text the duration
     */
    public void joinTimeout(String text) {
        getJoinTimeout().set(Durations.parse(text, "joinTimeout"));
    }
}
