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
package ai.badmonkey.agentspaces.groovy.workflow

import ai.badmonkey.agentspaces.api.ad.AssetCard
import ai.badmonkey.agentspaces.api.ad.GroupAdvertisement
import ai.badmonkey.agentspaces.api.space.ConflictStrategyType
import ai.badmonkey.agentspaces.common.codec.CborCodec
import ai.badmonkey.agentspaces.common.id.GroupId
import ai.badmonkey.agentspaces.common.id.PeerId
import ai.badmonkey.agentspaces.connect.AssetProvider
import ai.badmonkey.agentspaces.connect.ConnectorRuntime
import ai.badmonkey.agentspaces.connect.DataCard
import ai.badmonkey.agentspaces.connect.DataQueryEntries
import ai.badmonkey.agentspaces.connect.DataSpaces
import ai.badmonkey.agentspaces.connect.SchemaCards
import ai.badmonkey.agentspaces.connect.SchemaRenderings
import ai.badmonkey.agentspaces.discovery.AdCache
import ai.badmonkey.agentspaces.discovery.DiscoveryService
import ai.badmonkey.agentspaces.identity.PeerIdentity
import ai.badmonkey.agentspaces.peering.blocks.BlockExchange
import ai.badmonkey.agentspaces.peering.membership.GroupMembership
import ai.badmonkey.agentspaces.peering.node.PeerNode
import ai.badmonkey.agentspaces.test.SimNetwork
import ai.badmonkey.agentspaces.test.TestClock
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout

import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

import static org.assertj.core.api.Assertions.assertThat
import static org.assertj.core.api.Assertions.assertThatThrownBy

/**
 * {@code WorkflowContext.items} reads typed items as Spring AI's {@code FleetDiscoveryTools.preferItems} does
 * (srad/a2ui-remix.md §6.8, release 2 deferred items): a card whose {@code results} key lists {@code items} is read
 * typed, so values keep their types; any other card is read as text rows with no {@code accepts}, so a provider that
 * predates typed results never sees a typed query. Over a simulated network, no ports.
 */
class WorkflowContextItemsTest {

    static final GroupId GROUP = GroupId.of('zWorkflowItems')
    static final DataQueryEntries.SchemaRef REF = new DataQueryEntries.SchemaRef('https://example.com/schemas/Claim', '1', '')

    /** Two assets: {@code claims} answers typed items, {@code legacy} only text rows. */
    static final class Provider implements AssetProvider {
        final Map<String, AtomicInteger> typedAsks = new ConcurrentHashMap<>()

        @Override
        List<AssetCard> describeAssets(GroupId group, PeerId issuer, Instant now) {
            Map<String, String> typed = [mode: 'read-only', query: 'aspace:cap/data-query']
            DataCard.declare(typed, REF)
            Map<String, String> text = [mode: 'read-only', query: 'aspace:cap/data-query']
            [new AssetCard('aspace://' + group.value() + '/asset/claims', issuer, group, now, Duration.ofMinutes(5),
                    'claims', 'test://claims', 'Claims', 'table:claims', 'PT5M', [:], typed),
             new AssetCard('aspace://' + group.value() + '/asset/legacy', issuer, group, now, Duration.ofMinutes(5),
                    'legacy', 'test://legacy', 'Legacy', 'table:legacy', 'PT5M', [:], text)]
        }

        @Override
        AssetProvider.QueryResult query(String asset, Map<String, String> parameters) {
            AssetProvider.QueryResult.of([[id: 'c1', amount: '12.50', open: 'true']])
        }

        @Override
        AssetProvider.ItemsResult queryItems(String asset, Map<String, String> parameters) {
            typedAsks.computeIfAbsent(asset, { new AtomicInteger() }).incrementAndGet()
            if (asset != 'claims') {
                return null
            }
            AssetProvider.ItemsResult.of(REF, [
                    DataQueryEntries.Item.of('c1', [id: 'c1', amount: '12.50', open: true, lines: 3L] as Map<String, Object>),
                    new DataQueryEntries.Item('c2', '', null, true, [id: 'c2'] as Map<String, Object>)], null, null)
        }
    }

    @Test
    @Timeout(60L)
    void typedCardsAreReadAsItemsAndOtherCardsAsTextRows() {
        TestClock clock = TestClock.create()
        SimNetwork network = new SimNetwork()
        CborCodec codec = CborCodec.defaultCodec()
        GroupAdvertisement groupAd = new GroupAdvertisement('aspace://zWorkflowItems', PeerIdentity.generate().peerId(), GROUP,
                Instant.EPOCH, Duration.ofDays(1), 'workflow-items', GroupAdvertisement.MembershipPolicy.OPEN,
                ConflictStrategyType.LEASE_RACE, GroupAdvertisement.GossipParameters.defaults())
        PeerIdentity identity = PeerIdentity.generate()
        PeerNode node = PeerNode.builder(identity).clock(clock).randomSeed(1).build()
        ConnectorRuntime connector = null
        try {
            node.listen(network.register('conn'), 'conn')
            def runtime = node.joinGroup(groupAd, GroupMembership.Config.defaults(), [])
            def discovery = new DiscoveryService(runtime, new AdCache(codec, clock), codec, identity.peerId())
            def data = DataSpaces.builder(runtime, DataSpaces.DEFAULT_NAME, identity, 'conn', new BlockExchange(runtime, codec))
                    .clock(clock).settleWindow(Duration.ZERO).build()
            Provider provider = new Provider()
            connector = new ConnectorRuntime(data, discovery, identity, 'claims-connector', provider, GROUP, clock,
                    Duration.ofMinutes(5))
            connector.start()
            List<AssetCard> cards = provider.describeAssets(GROUP, identity.peerId(), clock.instant())
            // the group as a workflow sees it: its id, its discovery cache and its spaces
            def group = new Expando(id: { GROUP }, space: { String name -> assert name == DataSpaces.DEFAULT_NAME; data },
                    discovery: { new Expando(find: { Class type, java.util.function.Predicate p -> cards.findAll { p.test(it) } },
                            remoteFind: { Class type, Map query, Duration wait -> cards.findAll { it.shape() == query.shape } }) })
            def ctx = new WorkflowContext(group, [
                    claims: [logicalName: 'claims', protocol: 'aspace:cap/data-query'],
                    legacy: [logicalName: 'legacy', protocol: 'aspace:cap/data-query']])

            // a typed card: its items, typed, tombstones left out
            List<Map<String, Object>> claims = ctx.items('claims', [:], timeout: '10s')
            assertThat(claims).hasSize(1)
            assertThat(claims[0]).containsEntry('id', 'c1').containsEntry('amount', '12.50').containsEntry('open', true)
            assertThat(claims[0].lines).isInstanceOf(Number)
            assertThat(((Number) claims[0].lines).longValue()).isEqualTo(3L)

            // a card that lists no typed results: text rows, with no typed query reaching its provider
            List<Map<String, Object>> legacy = ctx.items('legacy', [:])
            assertThat(legacy).containsExactly([id: 'c1', amount: '12.50', open: 'true'])
            assertThat(provider.typedAsks.get('legacy')).as('the text card was never asked for items').isNull()
            assertThat(provider.typedAsks.get('claims').get()).isEqualTo(1)

            // query keeps its text rows for either card
            assertThat(ctx.query('claims', [:])).containsExactly([id: 'c1', amount: '12.50', open: 'true'])
        } finally {
            connector?.close()
            node.close()
        }
    }

    static final Map<String, Object> CLAIM = SchemaCards.parse('''{"$schema":"https://json-schema.org/draft/2020-12/schema",
        "$id":"https://example.com/schemas/Claim","type":"object","required":["id","amount"],
        "properties":{"id":{"type":"string"},"amount":{"type":"string"}}}''')
    static final DataQueryEntries.SchemaRef CLAIM_REF = new DataQueryEntries.SchemaRef('https://example.com/schemas/Claim', '1',
            SchemaCards.digest(CLAIM))

    /** {@code claims} under the Claim data card, its typed answer naming {@code answered} and holding {@code items}. */
    static final class Answering implements AssetProvider {
        final DataQueryEntries.SchemaRef answered
        final List<DataQueryEntries.Item> items

        Answering(DataQueryEntries.SchemaRef answered, List<DataQueryEntries.Item> items) {
            this.answered = answered
            this.items = items
        }

        @Override
        List<AssetCard> describeAssets(GroupId group, PeerId issuer, Instant now) {
            Map<String, String> typed = [mode: 'read-only', query: 'aspace:cap/data-query']
            DataCard.declare(typed, new DataQueryEntries.SchemaRef(CLAIM_REF.iri(), CLAIM_REF.version(), ''))
            [new AssetCard('aspace://' + group.value() + '/asset/claims', issuer, group, now, Duration.ofMinutes(5),
                    'claims', 'test://claims', 'Claims', 'table:claims', 'PT5M', [:], typed)]
        }

        @Override
        AssetProvider.QueryResult query(String asset, Map<String, String> parameters) {
            AssetProvider.QueryResult.of([[id: 'c1', amount: '12.50']])
        }

        @Override
        AssetProvider.ItemsResult queryItems(String asset, Map<String, String> parameters) {
            AssetProvider.ItemsResult.of(answered, items, null, null)
        }
    }

    /**
     * Runs {@code body} against a workflow over one peer that hosts {@code provider} and the Claim schema card (served by
     * query by a second runtime, as a connector host serves it).
     */
    static void withClaims(AssetProvider provider, Closure body) {
        TestClock clock = TestClock.create()
        SimNetwork network = new SimNetwork()
        CborCodec codec = CborCodec.defaultCodec()
        GroupAdvertisement groupAd = new GroupAdvertisement('aspace://zWorkflowItems', PeerIdentity.generate().peerId(), GROUP,
                Instant.EPOCH, Duration.ofDays(1), 'workflow-items', GroupAdvertisement.MembershipPolicy.OPEN,
                ConflictStrategyType.LEASE_RACE, GroupAdvertisement.GossipParameters.defaults())
        PeerIdentity identity = PeerIdentity.generate()
        PeerNode node = PeerNode.builder(identity).clock(clock).randomSeed(1).build()
        List<ConnectorRuntime> runtimes = []
        try {
            node.listen(network.register('conn'), 'conn')
            def runtime = node.joinGroup(groupAd, GroupMembership.Config.defaults(), [])
            def discovery = new DiscoveryService(runtime, new AdCache(codec, clock), codec, identity.peerId())
            def data = DataSpaces.builder(runtime, DataSpaces.DEFAULT_NAME, identity, 'conn', new BlockExchange(runtime, codec))
                    .clock(clock).settleWindow(Duration.ZERO).build()
            def server = new SchemaCards.Server({ [new SchemaCards.Schema('Claim', CLAIM_REF, CLAIM, ['id'], 'A claim')] },
                    Duration.ofHours(1), SchemaRenderings.standard())
            runtimes << new ConnectorRuntime(data, discovery, identity, 'claims-connector', provider, GROUP, clock, Duration.ofMinutes(5))
            runtimes << new ConnectorRuntime(data, discovery, identity, 'claims-connector-schemas', server, GROUP, clock, Duration.ofMinutes(5))
            runtimes*.start()
            List<AssetCard> cards = provider.describeAssets(GROUP, identity.peerId(), clock.instant()) +
                    server.describeAssets(GROUP, identity.peerId(), clock.instant())
            def group = new Expando(id: { GROUP }, space: { String name -> assert name == DataSpaces.DEFAULT_NAME; data },
                    discovery: { new Expando(find: { Class type, java.util.function.Predicate p -> cards.findAll { p.test(it) } },
                            remoteFind: { Class type, Map query, Duration wait -> cards.findAll { it.shape() == query.shape } }) })
            body(new WorkflowContext(group, [claims: [logicalName: 'claims', protocol: 'aspace:cap/data-query']]))
        } finally {
            runtimes*.close()
            node.close()
        }
    }

    @Test
    @Timeout(60L)
    void aForgedDigestFailsTheReadByDefaultAndCheckFalseLetsItThrough() {
        def forged = new DataQueryEntries.SchemaRef(CLAIM_REF.iri(), CLAIM_REF.version(), 'sha256:' + '0' * 64)
        withClaims(new Answering(forged, [DataQueryEntries.Item.of('c1', [id: 'c1', amount: '12.50'] as Map<String, Object>)])) { ctx ->
            assertThatThrownBy { ctx.items('claims', [:], timeout: '10s') }
                    .isInstanceOf(IllegalStateException).hasMessageContaining('does not hold')
            assertThat(ctx.items('claims', [:], timeout: '10s', check: false)).containsExactly([id: 'c1', amount: '12.50'])
        }
    }

    @Test
    @Timeout(60L)
    void anItemThatFailsItsSchemaIsLeftOut() {
        withClaims(new Answering(CLAIM_REF, [
                DataQueryEntries.Item.of('c1', [id: 'c1', amount: '12.50'] as Map<String, Object>),
                DataQueryEntries.Item.of('c9', [id: 'c9'] as Map<String, Object>)])) { ctx ->
            assertThat(ctx.items('claims', [:], timeout: '10s')).containsExactly([id: 'c1', amount: '12.50'])
            assertThat(ctx.items('claims', [:], check: false)).hasSize(2)
        }
    }
}
