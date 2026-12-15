/*
 * Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0.
 */
package ai.badmonkey.agentspaces.gradle;

import ai.badmonkey.agentspaces.agent.pdt.PRef;
import ai.badmonkey.agentspaces.api.ad.GroupAdvertisement;
import ai.badmonkey.agentspaces.api.space.ConflictStrategyType;
import ai.badmonkey.agentspaces.api.space.Lease;
import ai.badmonkey.agentspaces.api.space.SpaceEvent;
import ai.badmonkey.agentspaces.api.space.Subscription;
import ai.badmonkey.agentspaces.api.space.Template;
import ai.badmonkey.agentspaces.common.id.PeerId;
import ai.badmonkey.agentspaces.content.Content;
import ai.badmonkey.agentspaces.content.tree.TreeFetch;
import ai.badmonkey.agentspaces.groovy.console.files.SharedFile;
import ai.badmonkey.agentspaces.groovy.files.FileShare;
import ai.badmonkey.agentspaces.groovy.files.FileShareLimits;
import ai.badmonkey.agentspaces.api.space.Space;
import ai.badmonkey.agentspaces.pdt.Pdt;
import ai.badmonkey.agentspaces.pdt.blob.FileEntry;
import ai.badmonkey.agentspaces.pdt.blob.PBlob;
import ai.badmonkey.agentspaces.pdt.refs.Heads;
import ai.badmonkey.agentspaces.pdt.refs.Ref;
import ai.badmonkey.agentspaces.pdt.values.PMap;
import ai.badmonkey.agentspaces.runtime.FleetContext;
import ai.badmonkey.agentspaces.beacon.BeaconServer;
import ai.badmonkey.agentspaces.beacon.social.GroupRegistry;
import ai.badmonkey.agentspaces.beacon.social.SocialBeacon;
import ai.badmonkey.agentspaces.beacon.social.SocialBeaconServer;
import ai.badmonkey.agentspaces.bootstrap.BeaconDocument;
import ai.badmonkey.agentspaces.common.codec.CborCodec;
import ai.badmonkey.agentspaces.identity.PeerIdentity;
import ai.badmonkey.agentspaces.peering.node.GroupFounding;
import ai.badmonkey.agentspaces.peering.node.JoinCredentials;
import ai.badmonkey.agentspaces.peering.node.PeerNode;
import ai.badmonkey.agentspaces.peering.node.SignedGroupAdvertisement;
import ai.badmonkey.agentspaces.runtime.FleetRuntime;
import ai.badmonkey.agentspaces.runtime.PropertiesLoader;
import ai.badmonkey.agentspaces.social.GroupSecret;
import ai.badmonkey.agentspaces.social.InviteKey;
import ai.badmonkey.agentspaces.social.SocialBeaconClient;
import ai.badmonkey.agentspaces.social.SocialGroups;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A group for the TestKit builds to join, in the test JVM (GP-Q-TEST-01): a seed peer listening on loopback TCP
 * with the {@code dev-local} profile, holding an open, signed group {@code builds} and its space {@code builds},
 * and a {@link BeaconServer} serving a signed beacon document that names the group by id and the seed's address.
 * The TestKit build's daemon joins it over loopback, as a CI build would join a real group.
 *
 * <p>{@link #serve} starts further beacons with documents a test chooses: unsigned, badly signed, naming another
 * group, or a PWS's {@code home} group (GP-Q-SEC-01, SEC-02, GP-J-04). {@link #startInvite()} founds an invite group
 * instead, whose seed is its founder and mints {@code aspace-inv1} keys with {@code agentspaces-bootstrap-social}
 * (GP-J-05). {@link #startSocial()} adds an in-JVM social beacon on loopback that serves the invite group by its
 * lookup code, for keys that carry no delegation.
 *
 * <p>For the file tasks (phase 3) the seed runs the content swarm and the persistent trees, follows the
 * {@code file-share} map from the start, and holds a second space, {@code quarantine}, for hostile keys. Its keeper
 * fetches and holds the blob of every {@code SharedFile} notice that arrives, so {@code keep { holders(1) }} finds a
 * holder; it runs as a content store only so it advertises PDT level 2 and answers possession challenges. It takes no
 * pins: the content store of {@code store(copies)} joins the fixture in phase 4.
 */
final class GroupFixture implements AutoCloseable {

    static final String GROUP = "builds";

    /** A second space of the group, where tests write hostile keys. */
    static final String QUARANTINE = "quarantine";

    private final FleetRuntime seed;
    private final PeerIdentity founder;
    private final String seedAddress;
    private final BeaconServer beacon;
    private final String groupId;
    private final AtomicInteger beaconRequests;
    private final List<BeaconServer> extra = new ArrayList<>();
    private final SignedGroupAdvertisement founding;
    private final ExecutorService keeper = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "fixture-keeper");
        t.setDaemon(true);
        return t;
    });
    private final AtomicInteger fetchesStarted = new AtomicInteger();
    private volatile boolean keeping = true;
    private Subscription keeperSubscription;
    private FleetRuntime socialNode;
    private SocialBeacon social;
    private SocialBeaconServer socialServer;

    private GroupFixture(FleetRuntime seed, PeerIdentity founder, SignedGroupAdvertisement founding,
                         String seedAddress, BeaconServer beacon, String groupId, AtomicInteger beaconRequests) {
        this.seed = seed;
        this.founder = founder;
        this.founding = founding;
        this.seedAddress = seedAddress;
        this.beacon = beacon;
        this.groupId = groupId;
        this.beaconRequests = beaconRequests;
    }

    /** An open group whose founder is a throwaway identity. */
    static GroupFixture start() throws IOException {
        return start(GroupAdvertisement.MembershipPolicy.OPEN);
    }

    /** An invite group whose seed is its founder, so it can delegate to invite keys. */
    static GroupFixture startInvite() throws IOException {
        return start(GroupAdvertisement.MembershipPolicy.INVITE);
    }

    private static GroupFixture start(GroupAdvertisement.MembershipPolicy policy) throws IOException {
        PeerIdentity founder = PeerIdentity.generate();
        SignedGroupAdvertisement founding = GroupFounding.found(founder, GROUP, policy, ConflictStrategyType.LEASE_RACE,
                GroupAdvertisement.GossipParameters.defaults(), Instant.now(), Duration.ofDays(1));
        String encoded = Base64.getEncoder().encodeToString(CborCodec.defaultCodec().toBytes(founding));
        int port = freePort();
        boolean invite = policy == GroupAdvertisement.MembershipPolicy.INVITE;
        Map<String, Object> group = new HashMap<>(Map.of(
                "name", GROUP,
                "founding-document", encoded,
                "membership", invite ? "invite" : "open",
                "spaces", List.of(Map.of("name", GROUP), Map.of("name", QUARANTINE))));
        // The content swarm and the persistent trees, as every file-share member runs them (srad/fileshare.md §3.3).
        FleetRuntime.Builder builder = FleetRuntime.builder(PropertiesLoader.map(Map.of(
                "bind", "127.0.0.1:" + port,
                "security", Map.of("profile", "dev-local"),
                "content", Map.of("enabled", true, "store", Map.of("backends", List.of("memory"))),
                "pdt", Map.of("enabled", true, "store", Map.of("kind", "memory")),
                // A content store advertises PDT level 2, the only level that answers a possession challenge
                // (Content.challenge, GP-K-03); this one takes no pins, since it has no authorizer.
                "store", Map.of("enabled", true, "capacity", "1GiB"),
                "groups", List.of(group))));
        if (invite) {
            builder.identity(founder);
        }
        FleetRuntime seed = builder.start();
        String id = founding.advertisement().id();
        String address = "127.0.0.1:" + port;
        BeaconDocument document = document(seed.identity(), GROUP, id, address);
        AtomicInteger requests = new AtomicInteger();
        BeaconServer server = new BeaconServer(() -> {
            requests.incrementAndGet();
            return document;
        }, 1000, null);
        server.start(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
        GroupFixture fixture = new GroupFixture(seed, founder, founding, address, server, id, requests);
        fixture.startKeeper();
        return fixture;
    }

    /**
     * The keeper (GP-K-01, GP-K-03): when a {@code SharedFile} notice arrives in the space, the seed fetches the
     * blob's tree from the notice's writer through the content swarm, verifying every node, and so holds it, writes
     * its {@code Holding} and answers challenges for it. A build that shares with {@code keep { holders(1) }} then
     * finds its holder. {@link #keeping(boolean)} turns it off, so a test can watch a wait time out.
     */
    private void startKeeper() {
        // Follow the file-share map from the start, as a console or a PWS that shows shared files does: the seed then
        // fetches each new head's tree while its writer is still in the group, and rewrites the head when it lapses.
        map();
        Content content = seed.context().content().orElseThrow();
        keeperSubscription = seed.context().group().space(GROUP).notify(Template.of(SharedFile.class), event -> {
            if (event.kind() != SpaceEvent.Kind.WRITTEN || event.entry() == null || !keeping) {
                return;
            }
            String root = event.entry().root();
            Set<PeerId> prefer = event.issuer() == null ? Set.of() : Set.of(event.issuer().peer());
            keeper.execute(() -> {
                fetchesStarted.incrementAndGet();
                TreeFetch fetch = content.fetchTree(root, List.of(), new ai.badmonkey.agentspaces.content.FetchOptions(
                        Duration.ofSeconds(60), prefer, Set.of()));
                // a fetched tree is held but not pinned, so pin it, or the node collector sweeps it (PdtSwarm.hold)
                fetch.whenDone(() -> {
                    if (fetch.complete()) {
                        seed.context().requiredPdt().swarm().hold(root);
                    }
                });
            });
        }, Lease.of(Duration.ofDays(1)));
    }

    /**
     * Turns the keeper on or off.
     *
     * @param on whether the seed fetches and holds what builds share
     */
    void keeping(boolean on) {
        keeping = on;
    }

    /** @return how many fetches the keeper started */
    int keeperFetches() {
        return fetchesStarted.get();
    }

    /** @return the Groovy library's file API over the seed, for sharing fixtures and reading the map */
    FileShare files() {
        return FileShare.over(seed.context());
    }

    /** @return the seed's {@code file-share} map */
    Ref<PMap<String, FileEntry>> map() {
        return seed.context().requiredPdt().treeRef(FileShareLimits.MAP_NAME);
    }

    /** @return the root the seed's merged map names for a key, or null */
    String rootOf(String key) {
        return map().deref().get(key).map(FileEntry::root).orElse(null);
    }

    /**
     * The seed's view of the {@code file-share} ref, for a failure message: the heads a read answers, every
     * {@code PRef} entry of the ref in the seed's replica of the persistent trees' space, with whether the seed's node
     * store holds its root complete, and the frames the seed received and dropped (a frame that arrived whole but did
     * not decode counts as dropped).
     *
     * @return the view, one line per head and entry
     */
    String mapState() {
        Pdt pdt = seed.context().requiredPdt();
        StringBuilder b = new StringBuilder("seed ").append(seedPeerId()).append(" view of ")
                .append(FileShareLimits.MAP_NAME).append(":\n  heads:");
        for (Heads.Head head : pdt.refs().heads(FileShareLimits.MAP_NAME).heads()) {
            b.append("\n    ").append(head.root()).append(" seq ").append(head.seq()).append(" by ")
                    .append(head.issuer().peer()).append(" base ").append(head.base());
        }
        b.append("\n  entries:");
        for (Space.Entry<PRef> e
                : pdt.refSpace().readAllEntries(Template.of(PRef.class), 1000)) {
            PRef r = e.value();
            if (!FileShareLimits.MAP_NAME.equals(r.name())) {
                continue;
            }
            b.append("\n    ").append(e.entryId()).append(" ").append(r.root()).append(" seq ").append(r.seq())
                    .append(" by ").append(e.issuer().peer()).append(" base ").append(r.base()).append(" inline ")
                    .append(r.nodes() == null ? "none" : r.nodes().size() + " node(s)").append(" held ")
                    .append(pdt.store().complete(r.root()));
        }
        PeerNode.Traffic traffic = seed.node().traffic();
        b.append("\n  received: ").append(traffic.receivedByKind()).append(", ").append(traffic.bytesReceived())
                .append(" bytes, ").append(seed.node().framesDropped()).append(" frame(s) dropped");
        b.append("\n  stats: ").append(pdt.stats()).append("\n  late: ").append(pdt.refs().headsLate());
        return b.toString();
    }

    /** @return whether the seed holds a tree root complete */
    boolean holds(String root) {
        return seed.context().content().orElseThrow().treeRoots().contains(root);
    }

    /** @return the seed's context */
    FleetContext context() {
        return seed.context();
    }

    /**
     * A blob of these bytes in the seed's node store, pinned and held, so members can fetch it.
     *
     * @param bytes the bytes
     * @param mode  the entry's mode
     * @return the map entry naming the blob, its true size and the mode
     */
    FileEntry blob(byte[] bytes, String mode) {
        Pdt pdt = seed.context().requiredPdt();
        PBlob blob = PBlob.of(new ByteArrayInputStream(bytes), pdt.store());
        pdt.swarm().hold(blob.root());
        return new FileEntry(blob.root(), blob.size(), mode, "application/octet-stream");
    }

    /**
     * Writes entries straight into the {@code file-share} map with one swap, as a member that ignores the rules could,
     * and a {@code SharedFile} notice for each key in its space, so a fetch can name the writer.
     *
     * @param space   the space the keys belong to
     * @param entries the keys and their entries
     */
    void writeEntries(String space, Map<String, FileEntry> entries) {
        map().swap(m -> {
            PMap<String, FileEntry> next = m;
            for (Map.Entry<String, FileEntry> e : entries.entrySet()) {
                next = next.assoc(e.getKey(), e.getValue());
            }
            return next;
        });
        Space target = seed.context().group().space(space);
        for (Map.Entry<String, FileEntry> e : entries.entrySet()) {
            FileEntry entry = e.getValue();
            String name = e.getKey().substring(e.getKey().lastIndexOf('/') + 1);
            target.write(new SharedFile(FileShareLimits.LOCATION, e.getKey(), name, entry.root(), entry.size(),
                    entry.mediaType(), System.currentTimeMillis()), Lease.of(FileShareLimits.NOTICE_LEASE),
                    Map.of("location", FileShareLimits.LOCATION, "key", e.getKey()));
        }
    }

    /**
     * An invite group with a social beacon (agentspaces-beacon-social) in this JVM: a dev-local peer on loopback TCP
     * that joins each group registered with it, and its HTTP server on loopback that serves the group's document,
     * with its seeds and public delegation, under the invite's lookup code. {@link #registerSocialInvite()} registers
     * a key with it.
     */
    static GroupFixture startSocial() throws IOException {
        GroupFixture fixture = start(GroupAdvertisement.MembershipPolicy.INVITE);
        try {
            int port = freePort();
            fixture.socialNode = FleetRuntime.builder(PropertiesLoader.map(Map.of(
                    "bind", "127.0.0.1:" + port,
                    "roles", List.of("rendezvous", "relay"),
                    "security", Map.of("profile", "dev-local"),
                    "groups", List.of()))).start();
            fixture.social = new SocialBeacon(fixture.socialNode.node(), fixture.socialNode.identity(),
                    InstantSource.system(), new GroupRegistry(null, 100, 100), Duration.ofDays(1),
                    Duration.ofMinutes(5));
            fixture.socialServer = new SocialBeaconServer(fixture.social, 1000, null);
            fixture.socialServer.start(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            return fixture;
        } catch (IOException | RuntimeException e) {
            fixture.close();
            throw e;
        }
    }

    /**
     * Registers a new invite of this group with the social beacon, as a founder's client does: a fresh group secret,
     * the founder's delegation to its invite key, and the beacon's own credential under that delegation.
     *
     * @return the key in its compact form, naming the social beacon's loopback address and carrying no delegation
     */
    String registerSocialInvite() throws IOException {
        GroupSecret secret = GroupSecret.random();
        String delegation = delegation(secret);
        InviteKey key = InviteKey.of(socialHost(), secret, delegation);
        String beaconCredential = SocialGroups.hintsFor(key, delegation, socialNode.identity().peerId())
                .get(JoinCredentials.HINT_KEY);
        social.register(new SocialBeaconClient.Registration(SocialGroups.encode(founding), secret.code(), GROUP,
                beaconCredential, delegation), "127.0.0.1");
        return key.withDelegation(null).compact();
    }

    /**
     * The same invite with its delegation in the key, still naming the social beacon.
     *
     * @param key a key from {@link #registerSocialInvite()}
     * @return the key carrying the delegation the beacon serves for it
     */
    String withDelegation(String key) {
        InviteKey parsed = InviteKey.parse(key);
        return parsed.withDelegation(social.registry().get(parsed.code()).orElseThrow().delegation()).compact();
    }

    /**
     * Forgets an invite at the social beacon, which then serves nothing under its code.
     *
     * @param key a key from {@link #registerSocialInvite()}
     */
    void forgetSocialInvite(String key) throws IOException {
        social.delete(InviteKey.parse(key).code());
    }

    /** @return the social beacon's HTTP address, {@code 127.0.0.1:<port>} */
    String socialHost() {
        return "127.0.0.1:" + socialServer.port();
    }

    /** @return the social beacon's PeerId */
    String socialPeerId() {
        return socialNode.identity().peerId().value();
    }

    /** A beacon document signed by {@code signer} that names one group and the seed's address. */
    static BeaconDocument document(PeerIdentity signer, String name, String id, String address) {
        return BeaconDocument.signed(signer, Instant.now(), Duration.ofMinutes(10),
                List.of(new BeaconDocument.Group(name, id, null,
                        List.of(new BeaconDocument.Seed("tcp", address, 0)), null, null, null, null)));
    }

    /** @return a beacon document the seed signs, naming the group {@code name} with the id {@code id} */
    BeaconDocument document(String name, String id) {
        return document(seed.identity(), name, id, seedAddress);
    }

    /**
     * Serves a document from another beacon on loopback.
     *
     * @param document the document
     * @return the beacon's base URL, {@code http://127.0.0.1:<port>}
     */
    String serve(BeaconDocument document) throws IOException {
        BeaconServer server = new BeaconServer(() -> document, 1000, null);
        server.start(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
        extra.add(server);
        return "http://127.0.0.1:" + server.port();
    }

    /**
     * An {@code aspace-inv1} key for this invite group that carries its delegation, as the PWS mints one: a random
     * group secret and the founder's delegation to its invite key.
     *
     * @return the key in its compact form, naming the default social beacon
     */
    String mintInvite() {
        GroupSecret secret = GroupSecret.random();
        return InviteKey.of(secret, delegation(secret)).compact();
    }

    private String delegation(GroupSecret secret) {
        return SocialGroups.delegate(founder, founding, secret, "gradle plugin test", Duration.ofDays(1));
    }

    /** @return the beacon document's URL, plain HTTP on loopback */
    String beaconUrl() {
        return "http://127.0.0.1:" + beacon.port() + BeaconDocument.WELL_KNOWN;
    }

    /** @return the group's aspace:// id */
    String groupId() {
        return groupId;
    }

    /** @return the seed's PeerId */
    String seedPeerId() {
        return seed.identity().peerId().value();
    }

    /** @return how many times the beacon served its document */
    int beaconRequests() {
        return beaconRequests.get();
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }

    /** @return the seed's identity */
    PeerIdentity seedIdentity() {
        return seed.identity();
    }

    @Override
    public void close() {
        if (socialServer != null) {
            socialServer.close();
        }
        if (socialNode != null) {
            socialNode.close();
        }
        if (keeperSubscription != null) {
            keeperSubscription.close();
        }
        keeper.shutdownNow();
        extra.forEach(BeaconServer::close);
        beacon.close();
        seed.close();
    }
}
