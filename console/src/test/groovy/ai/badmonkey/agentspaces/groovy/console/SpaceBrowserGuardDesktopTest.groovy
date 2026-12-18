/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty

import javax.swing.SwingUtilities

import static org.assertj.core.api.Assertions.assertThat

/**
 * The space browser never reads with an empty group or space. While a notebook joins a group, refilling the group
 * and space lists fires the browse timer with an empty selection; once a type is already chosen (a harness group
 * registers its records at start), that used to reach the observation adapter as a read of space '' or group ''.
 */
@EnabledIfSystemProperty(named='console.desktop', matches='true')
class SpaceBrowserGuardDesktopTest {
    record GuardItem(String value) {}

    /** Records every read the browser asks for. */
    static class RecordingObservations {
        final List<List> calls = Collections.synchronizedList([])
        void watch(String g, String s, Class c) { calls << ['watch', g, s] }
        Map read(String g, String s, Class c) { calls << ['read', g, s]; [entries:[]] }
        void renew() {}
        void close() {}
    }

    @Test void anEmptyGroupOrSpaceNeverReachesARead() {
        WorkspaceWindow window
        def recorder = new RecordingObservations()
        try {
            SwingUtilities.invokeAndWait {
                window = new WorkspaceWindow(WorkspaceStore.empty())
                window.kernel.schemas.register(GuardItem)
                window.type.addItem(GuardItem.name); window.type.selectedItem = GuardItem.name
                window.observations = recorder
            }
            // Group and space both empty, as while the lists refill.
            SwingUtilities.invokeAndWait { window.browse() }
            Thread.sleep(1500)
            assertThat(recorder.calls).isEmpty()
            SwingUtilities.invokeAndWait { assertThat(window.browserStatus.text).contains('Select a group and a space') }
            // A group but no space yet.
            SwingUtilities.invokeAndWait { window.group.addItem('home'); window.group.selectedItem = 'home'; window.space.removeAllItems(); window.browse() }
            Thread.sleep(1500)
            assertThat(recorder.calls).isEmpty()
        } finally {
            SwingUtilities.invokeAndWait { window?.observations = null; window?.frame?.dispose() }
        }
    }
}
