/*
 * Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0.
 */
package ai.badmonkey.agentspaces.gradle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.DataInputStream;
import java.io.InputStream;
import java.time.Duration;
import org.gradle.api.GradleException;
import org.gradle.api.InvalidUserDataException;
import org.junit.jupiter.api.Test;

/** GP-B-03: the entry class loads on Java 17 and refuses a daemon older than Java 21 with the fix in the message. */
class PluginEntryTest {

    @Test
    void anOldDaemonIsRefusedWithTheFix() {
        assertThatThrownBy(() -> AgentSpacesPlugin.requireJava(17)).isInstanceOf(GradleException.class)
                .hasMessageContaining("Java 21 or later").hasMessageContaining("runs on Java 17")
                .hasMessageContaining("toolchainVersion=21").hasMessageContaining("gradle-daemon-jvm.properties");
        assertThatCode(() -> AgentSpacesPlugin.requireJava(21)).doesNotThrowAnyException();
        assertThatCode(() -> AgentSpacesPlugin.requireJava(25)).doesNotThrowAnyException();
    }

    @Test
    void theEntryClassIsJava17Bytecode() throws Exception {
        try (InputStream in = AgentSpacesPlugin.class.getResourceAsStream("AgentSpacesPlugin.class")) {
            DataInputStream data = new DataInputStream(in);
            assertThat(data.readInt()).isEqualTo(0xCAFEBABE);
            data.readUnsignedShort();
            assertThat(data.readUnsignedShort()).as("class file major version").isEqualTo(61);
        }
    }

    @Test
    void durationsReadShortAndIsoForms() {
        assertThat(Durations.parse("30s", "joinTimeout")).isEqualTo(Duration.ofSeconds(30));
        assertThat(Durations.parse("2m", "joinTimeout")).isEqualTo(Duration.ofMinutes(2));
        assertThat(Durations.parse("500ms", "joinTimeout")).isEqualTo(Duration.ofMillis(500));
        assertThat(Durations.parse("PT1H", "joinTimeout")).isEqualTo(Duration.ofHours(1));
        assertThatThrownBy(() -> Durations.parse("soon", "joinTimeout")).isInstanceOf(InvalidUserDataException.class)
                .hasMessageContaining("joinTimeout 'soon'");
    }
}
