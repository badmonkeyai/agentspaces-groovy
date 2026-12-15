/*
 * Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0.
 */
package ai.badmonkey.agentspaces.gradle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;
import org.gradle.api.GradleException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Finding the PWS and the address file checks of GP-J-04 (docs/pws-usage.md §2). */
class PwsConnectionTest {

    private static final String PEER = "zFfQg1SMCMtix7vW8gK8fVM9kHEBJAs2JBzZ4xFcQX313";
    private static final String HOME = "aspace://zDmRCrAo7RyyXqZJbkKLbvy6Uv51GEBPpyi2GLa5mX729";

    @TempDir
    Path home;

    private Path address(Path file, String url, long pid) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                {"version": 1, "url": "%s/", "pid": %d, "peer": "%s", "home": "%s"}
                """.formatted(url, pid, PEER, HOME));
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        return file;
    }

    private Path defaultFile() {
        return home.resolve(".agentspaces/pws.json");
    }

    private static long alive() {
        return ProcessHandle.current().pid();
    }

    @Test
    void theDefaultAddressFileGivesThePins() throws IOException {
        address(defaultFile(), "http://127.0.0.1:7670", alive());

        PwsConnection.Target t = PwsConnection.target("home", Map.of(), home);

        assertThat(t.url()).isEqualTo("http://127.0.0.1:7670");
        assertThat(t.peer()).isEqualTo(PEER);
        assertThat(t.home()).isEqualTo(HOME.substring("aspace://".length()));
        assertThat(t.source()).isEqualTo(defaultFile().toString());
    }

    @Test
    void agentspacesPwsMayNameTheFileOrItsDirectory() throws IOException {
        Path file = address(home.resolve("elsewhere/pws.json"), "http://127.0.0.1:7690", alive());

        assertThat(PwsConnection.target("home", Map.of("AGENTSPACES_PWS", file.toString()), home).url())
                .isEqualTo("http://127.0.0.1:7690");
        assertThat(PwsConnection.target("home", Map.of("AGENTSPACES_PWS", file.getParent().toString()), home)
                .url()).isEqualTo("http://127.0.0.1:7690");
    }

    @Test
    void aUrlTakesTheFilesPinsWhenItNamesTheSamePwsAndElseNeedsAPeerPin() throws IOException {
        address(defaultFile(), "http://127.0.0.1:7670", alive());

        assertThat(PwsConnection.target("home", Map.of("AGENTSPACES_PWS", "http://127.0.0.1:7670"), home).home())
                .isNotNull();
        assertThatThrownBy(() -> PwsConnection.target("home", Map.of("AGENTSPACES_PWS", "http://127.0.0.1:7680"),
                home)).isInstanceOf(GradleException.class).hasMessageContaining("Set AGENTSPACES_PWS_PEER");
        PwsConnection.Target pinned = PwsConnection.target("home", Map.of("AGENTSPACES_PWS", "http://127.0.0.1:7680",
                "AGENTSPACES_PWS_PEER", PEER), home);
        assertThat(pinned.peer()).isEqualTo(PEER);
        assertThat(pinned.home()).isNull();
    }

    @Test
    void offMissingOrStoppedIsUnavailable() throws IOException {
        assertThatThrownBy(() -> PwsConnection.target("home", Map.of("AGENTSPACES_PWS", "off"), home))
                .isInstanceOf(ConnectionUnavailableException.class).hasMessageContaining("AGENTSPACES_PWS is off");
        assertThatThrownBy(() -> PwsConnection.target("home", Map.of(), home))
                .isInstanceOf(ConnectionUnavailableException.class).hasMessageContaining("no PWS address file");
        long stopped = new ProcessBuilder("true").start().onExit().join().pid();
        address(defaultFile(), "http://127.0.0.1:7670", stopped);
        assertThatThrownBy(() -> PwsConnection.target("home", Map.of(), home))
                .isInstanceOf(ConnectionUnavailableException.class).hasMessageContaining("is not running");
    }

    @Test
    void anAddressFileOthersCanWriteIsRefused() throws IOException {
        Path file = address(defaultFile(), "http://127.0.0.1:7670", alive());
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw----rw-"));

        assertThatThrownBy(() -> PwsConnection.target("home", Map.of(), home))
                .isNotInstanceOf(ConnectionUnavailableException.class)
                .hasMessageContaining("its group or other users can write it")
                .hasMessageContaining("agentspaces-groovy/docs/gradle.md#pws");
    }

    @Test
    void aSymbolicLinkIsNotAnAddressFile() throws IOException {
        Path real = address(home.resolve("real/pws.json"), "http://127.0.0.1:7670", alive());
        Files.createDirectories(defaultFile().getParent());
        Files.createSymbolicLink(defaultFile(), real);

        assertThat(PwsConnection.owner(defaultFile())).isEqualTo("it is not a regular file");
    }

    @Test
    void plainHttpGoesOnlyToLoopback() throws IOException {
        address(defaultFile(), "http://pws.example.com:7670", alive());

        assertThatThrownBy(() -> PwsConnection.target("home", Map.of(), home))
                .hasMessageContaining("is plain HTTP off this machine");

        address(defaultFile(), "https://pws.example.com", alive());
        assertThat(PwsConnection.target("home", Map.of(), home).url()).isEqualTo("https://pws.example.com");
    }
}
