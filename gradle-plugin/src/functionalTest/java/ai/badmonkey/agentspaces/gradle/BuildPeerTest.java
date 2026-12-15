/*
 * Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0.
 */
package ai.badmonkey.agentspaces.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The build peer itself: a keystore keeps its PeerId across builds and stays out of the project directory
 * (GP-J-06), it dials only unless the connection sets {@code listen} (GP-J-07), and the status task prints the
 * locator evidence (GP-J-13) and writes its receipt (GP-G-02).
 */
class BuildPeerTest {

    private static final Pattern PEER = Pattern.compile("build peer (\\S+),");

    private static GroupFixture group;

    @TempDir
    Path dir;

    @TempDir
    Path keys;

    @BeforeAll
    static void startGroup() throws Exception {
        group = GroupFixture.start();
    }

    @AfterAll
    static void stopGroup() {
        group.close();
    }

    private TestBuild consumer(String extra) {
        return new TestBuild(dir)
                .settings("rootProject.name = 'consumer'\n")
                .build("plugins { id 'ai.badmonkey.agentspaces' }\n" + TestBuild.connection(group, extra));
    }

    private static String peer(BuildResult result) {
        Matcher m = PEER.matcher(result.getOutput());
        assertThat(m.find()).as("the status names the build peer").isTrue();
        return m.group(1);
    }

    @Test
    void aKeystoreKeepsTheBuildPeersIdentity() {
        TestBuild withKeys = consumer("            keystore = file('" + keys + "')");

        String first = peer(withKeys.runner("agentspacesStatus").build());
        String second = peer(withKeys.runner("agentspacesStatus").build());
        String ephemeral = peer(consumer("").runner("agentspacesStatus").build());

        assertThat(second).isEqualTo(first);
        assertThat(ephemeral).isNotEqualTo(first);
    }

    @Test
    void aKeystoreInsideTheProjectIsRefusedUnlessAllowed() {
        BuildResult refused = consumer("            keystore = layout.projectDirectory.dir('keys')")
                .runner("agentspacesStatus").buildAndFail();
        assertThat(refused.getOutput()).contains("agentspaces.connections.team.keystore is ")
                .contains("inside the project directory")
                .contains("allowKeystoreInProject = true")
                .contains("See agentspaces-groovy/docs/gradle.md#keystore.");

        BuildResult allowed = consumer("""
                            keystore = layout.projectDirectory.dir('keys')
                            allowKeystoreInProject = true
                """).runner("agentspacesStatus").build();
        assertThat(allowed.getOutput()).contains("joined group 'team'");
    }

    @Test
    void theBuildPeerDialsOnlyUnlessItListens() throws IOException {
        BuildResult dialOnly = consumer("").runner("agentspacesStatus").build();
        assertThat(dialOnly.getOutput()).containsPattern("build peer \\S+, dial-only");

        int port = freePort();
        BuildResult listening = consumer("            listen = '127.0.0.1:" + port + "'").runner("agentspacesStatus")
                .build();
        assertThat(listening.getOutput()).containsPattern("build peer \\S+, listening on \\S*127\\.0\\.0\\.1:" + port);
    }

    @Test
    void theStatusPrintsTheLocatorEvidenceAndWritesItsReceipt() {
        TestBuild build = consumer("");

        BuildResult result = build.runner("agentspacesStatus").build();

        assertThat(result.getOutput())
                .contains("dialed the beacon " + group.beaconUrl() + "; profile dev-local")
                .contains("locator hint: url: GET " + group.beaconUrl())
                .contains("builds: 0 entries")
                .contains("content off, persistent trees off");
        Map<String, Object> receipt = read(build.read("build/agentspaces/receipts/agentspacesStatusTeam.json"));
        assertThat(receipt.keySet()).containsExactly("version", "task", "type", "connection", "group", "peer",
                "space", "started", "millis", "items", "keep", "refused");
        assertThat(receipt).containsEntry("version", 1).containsEntry("task", ":agentspacesStatusTeam")
                .containsEntry("type", "Status").containsEntry("connection", "team")
                .containsEntry("group", group.groupId()).containsEntry("peer", peer(result))
                .containsEntry("refused", List.of());
        assertThat(receipt.get("items")).isEqualTo(List.of(Map.of("peer", group.seedPeerId())));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> read(String json) {
        try {
            return new ObjectMapper().readValue(json, LinkedHashMap.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }
}
