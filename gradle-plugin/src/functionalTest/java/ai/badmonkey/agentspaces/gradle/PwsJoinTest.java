/*
 * Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0.
 */
package ai.badmonkey.agentspaces.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import ai.badmonkey.agentspaces.bootstrap.BeaconDocument;
import ai.badmonkey.agentspaces.identity.PeerIdentity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code pws()} (GP-J-04): the address file names the beacon, its signer and the home group; the build service reads
 * it when the peer starts and applies the four checks of docs/pws-usage.md §2; the connection uses {@code dev-local}
 * (GP-Q-SEC-10). A beacon signed by another key than the file's {@code peer} is refused (GP-Q-SEC-01).
 */
class PwsJoinTest {

    private static GroupFixture group;
    private static String homeUrl;

    @TempDir
    Path dir;

    @TempDir
    Path pws;

    @BeforeAll
    static void startGroup() throws Exception {
        group = GroupFixture.start();
        homeUrl = group.serve(group.document(PwsConnection.HOME, group.groupId()));
    }

    @AfterAll
    static void stopGroup() {
        group.close();
    }

    private TestBuild consumer(String settings) {
        return new TestBuild(dir)
                .settings("rootProject.name = 'consumer'\n")
                .build("""
                        plugins { id 'ai.badmonkey.agentspaces' }
                        agentspaces { connections { home {
                            pws()
                            spaces = ['builds']
                            joinTimeout '30s'
                        %s
                        } } }
                        """.formatted(settings));
    }

    private Path address(String url, String peer, String home) throws IOException {
        Path file = pws.resolve("pws.json");
        Files.writeString(file, """
                {"version": 1, "url": "%s", "pid": %d, "peer": "%s", "home": "%s",
                 "started": "2026-12-14T00:00:00Z", "directory": "%s", "pws": "0.8.0"}
                """.formatted(url, ProcessHandle.current().pid(), peer, home, pws));
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        return file;
    }

    private Map<String, String> env() {
        return Map.of(PwsConnection.ENV_PWS, pws.toString());
    }

    @Test
    void joinsTheHomeGroupAndReadsTheAddressFileOnlyWhenATaskRuns() throws IOException {
        address(homeUrl, group.seedPeerId(), group.groupId());
        TestBuild build = consumer("");

        BuildResult first = build.runner(env(), "agentspacesStatus", "--configuration-cache").build();

        assertThat(first.getOutput())
                .contains("Connection 'home': joined group 'home' (" + group.groupId() + ")")
                .contains("dialed the beacon " + homeUrl + BeaconDocument.WELL_KNOWN + " (signer pinned to "
                        + group.seedPeerId() + ")")
                .contains("profile dev-local")
                .contains("Configuration cache entry stored");

        // The PWS moved: the cached configuration still holds, and the new address is read at execution.
        String moved = group.serve(group.document(PwsConnection.HOME, group.groupId()));
        address(moved, group.seedPeerId(), group.groupId());
        BuildResult second = build.runner(env(), "agentspacesStatus", "--configuration-cache").build();

        assertThat(second.getOutput())
                .contains("Reusing configuration cache.")
                .contains("dialed the beacon " + moved + BeaconDocument.WELL_KNOWN);
    }

    @Test
    void joinsTheGroupThatAgentspacesPwsGroupNames() throws IOException {
        String base = group.beaconUrl().replace(BeaconDocument.WELL_KNOWN, "");
        address(base, group.seedPeerId(), "aspace://zNotTheBuildsGroup");

        BuildResult result = consumer("").runner(Map.of(PwsConnection.ENV_PWS, pws.toString(),
                PwsConnection.ENV_GROUP, GroupFixture.GROUP), "agentspacesStatus").build();

        assertThat(result.getOutput()).contains("joined group 'home' (" + group.groupId() + ")");
    }

    @Test
    void aBeaconSignedByAnotherKeyIsRefused() throws IOException {
        String stranger = PeerIdentity.generate().peerId().value();
        address(homeUrl, stranger, group.groupId());

        BuildResult result = consumer("").runner(env(), "agentspacesStatus").buildAndFail();

        assertThat(result.getOutput())
                .contains("Connection 'home' (agentspaces.connections.home) uses pws(), and the PWS beacon at")
                .contains("not signed by the pinned beacon")
                .contains("agentspaces-groovy/docs/gradle.md#pws");
    }

    @Test
    void aHomeIdOtherThanTheBeaconsIsRefused() throws IOException {
        address(homeUrl, group.seedPeerId(), "aspace://zSomeOtherHome");

        BuildResult result = consumer("").runner(env(), "agentspacesStatus").buildAndFail();

        assertThat(result.getOutput()).contains("the PWS beacon's home group is " + group.groupId())
                .contains("names aspace://zSomeOtherHome as home");
    }

    @Test
    void anAddressFileOthersCanWriteIsRefused() throws IOException {
        Path file = address(homeUrl, group.seedPeerId(), group.groupId());
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-rw-r--"));

        BuildResult result = consumer("").runner(env(), "agentspacesStatus").buildAndFail();

        assertThat(result.getOutput()).contains("refuses the PWS address file " + file)
                .contains("its group or other users can write it");
    }

    @Test
    void plainHttpOffLoopbackIsRefused() throws IOException {
        address("http://pws.example.com:7670", group.seedPeerId(), group.groupId());

        BuildResult result = consumer("").runner(env(), "agentspacesStatus").buildAndFail();

        assertThat(result.getOutput()).contains("is plain HTTP off this machine");
    }

    @Test
    void pwsExcludesJoin() {
        BuildResult result = consumer("    join = '" + group.groupId() + "'")
                .runner(env(), "agentspacesStatus").buildAndFail();

        assertThat(result.getOutput()).contains("agentspaces.connections.home uses pws(), which names the group and"
                + " its beacon, so it must not also set join");
    }

    @Test
    void offSkipsAnOptionalConnectionAndConfiguringReadsNothing() {
        TestBuild build = consumer("    optional = true");

        BuildResult configured = build.runner(Map.of(PwsConnection.ENV_PWS, pws.resolve("missing").toString()),
                "tasks", "--all").build();
        assertThat(configured.getOutput()).contains("agentspacesStatusHome");

        BuildResult result = build.runner(Map.of(PwsConnection.ENV_PWS, "off"), "agentspacesStatus").build();
        assertThat(result.getOutput()).contains("Skipped: Connection 'home' (agentspaces.connections.home) uses"
                + " pws(), and AGENTSPACES_PWS is off.");
    }
}
