/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import ai.badmonkey.agentspaces.runtime.PropertiesLoader
import ai.badmonkey.agentspaces.runtime.RuntimeProperties
import org.junit.jupiter.api.Test
import static org.assertj.core.api.Assertions.assertThat

class NotebookBootstrapTest {
    @Test
    void validationPreservesBootstrapAndConvertsUrlListsWithoutFetchingOrMutatingInput() {
        Map root = [bootstrap: [url: ['https://one.invalid/beacon', 'https://two.invalid/beacon']],
                    groups: [[name: 'fleet', bootstrap: [timeout: '2s']]]]
        def props = PropertiesLoader.map(NotebookBootstrap.coreTree(root))
        def settings = RuntimeProperties.bootstrapTree(props).settingsFor('fleet')
        assertThat(settings.url).isEqualTo('https://one.invalid/beacon,https://two.invalid/beacon')
        assertThat(settings.timeout).isEqualTo(java.time.Duration.ofSeconds(2))
        assertThat(root.bootstrap.url).isInstanceOf(List)
    }
}
