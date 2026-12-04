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
package ai.badmonkey.agentspaces.groovy

import ai.badmonkey.agentspaces.runtime.RuntimeProperties
import ai.badmonkey.agentspaces.runtime.PropertiesLoader
import ai.badmonkey.agentspaces.runtime.FleetRuntime
import ai.badmonkey.agentspaces.peering.bootstrap.SeedsLocator
import ai.badmonkey.agentspaces.groovy.support.Fleets
import org.junit.jupiter.api.Test

import java.time.Duration

import static org.assertj.core.api.Assertions.assertThat
import static org.assertj.core.api.Assertions.assertThatThrownBy

class BootstrapParityTest {
    @Test
    void dslAndYamlBindTheSameGlobalAndGroupBootstrapSettings() {
        def dsl = Fleet.properties {
            bootstrap {
                timeout '2s'
                order 'seeds', 'url'
                url 'https://fleet.example/beacon'
                refreshMin '30s'
            }
            group('fleet') {
                bootstrap {
                    url 'http://127.0.0.1:7780/beacon'
                    urlAllowPlain()
                    urlAllowPrivate()
                    k8s { service 'seeds'; namespace 'lab'; portName 'aspace' }
                }
            }
        }
        def yaml = Fleet.properties('''
            agentspaces:
              bootstrap:
                timeout: 2s
                order: [seeds, url]
                url: https://fleet.example/beacon
                refresh-min: 30s
              groups:
                - name: fleet
                  bootstrap:
                    url: http://127.0.0.1:7780/beacon
                    url-allow-plain: true
                    url-allow-private: true
                    k8s: { service: seeds, namespace: lab, port-name: aspace }
        ''')
        for (def props : [dsl, yaml]) {
            def settings = RuntimeProperties.bootstrapTree(props).settingsFor('fleet')
            assertThat(settings.url).isEqualTo('http://127.0.0.1:7780/beacon')
            assertThat(settings.timeout).isEqualTo(Duration.ofSeconds(2))
            assertThat(settings.refreshMin).isEqualTo(Duration.ofSeconds(30))
            assertThat(settings.urlAllowPlain).isTrue()
            assertThat(settings.urlAllowPrivate).isTrue()
            assertThat(settings.order).containsExactly('seeds', 'url')
            assertThat(settings.k8s.namespace).isEqualTo('lab')
        }
    }

    @Test
    void misspelledBootstrapKeysFailInBothForms() {
        assertThatThrownBy { Fleet.properties { group('fleet') { bootstrap { urlAllowPrvate() } } } }
                .hasMessageContaining('urlAllowPrvate').hasMessageContaining('bootstrap')
        assertThatThrownBy { Fleet.properties('agentspaces: {bootstrap: {timeot: 2s}}') }
                .hasMessageContaining('timeot').hasMessageContaining('bootstrap')
    }

    @Test
    void runtimeOptionsAcceptLocatorsWithoutSpring() {
        def customLocator = SeedsLocator.of([])
        int port = Fleets.freePort()
        def runtime = Fleet.start({
            bind "127.0.0.1:${port}"
            security { profile 'dev-local' }
            transport { tls { enabled false } }
            group('fleet') { founding 'groovy-bootstrap-parity' }
        }) {
            locator(customLocator)
        }
        try {
            assertThat(runtime.running).isTrue()
        } finally {
            runtime.close()
        }
    }
}
