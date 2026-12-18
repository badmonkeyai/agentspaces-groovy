/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test

import static org.assertj.core.api.Assertions.assertThat

/** The space browser reads only with a group, a space, and a registered type (WorkspaceWindow.browseRefusal). */
class SpaceBrowserRefusalTest {
    static final List<String> TYPES = ['ai.badmonkey.agentspaces.harness.records.Task']
    static final String TASK = TYPES[0]

    @Test void anEmptyGroupOrSpaceIsRefusedEvenWithATypeChosen() {
        assertThat(WorkspaceWindow.browseRefusal('', '', TASK, TYPES)).contains('Select a group and a space')
        assertThat(WorkspaceWindow.browseRefusal('home', '', TASK, TYPES)).contains('Select a group and a space')
        assertThat(WorkspaceWindow.browseRefusal('', 'harness-tasks', TASK, TYPES)).contains('Select a group and a space')
        assertThat(WorkspaceWindow.browseRefusal(null, null, TASK, TYPES)).contains('Select a group and a space')
    }

    @Test void aMissingOrUnregisteredTypeIsRefused() {
        assertThat(WorkspaceWindow.browseRefusal('home', 'harness-tasks', '', TYPES)).contains('select a local record type')
        assertThat(WorkspaceWindow.browseRefusal('home', 'harness-tasks', 'other.Type', TYPES)).contains('select a local record type')
    }

    @Test void aCompleteSelectionReads() {
        assertThat(WorkspaceWindow.browseRefusal('home', 'harness-tasks', TASK, TYPES)).isNull()
    }
}
