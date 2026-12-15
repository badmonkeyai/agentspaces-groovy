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
package ai.badmonkey.agentspaces.gradle;

import ai.badmonkey.agentspaces.api.space.Space;
import ai.badmonkey.agentspaces.api.space.Template;
import ai.badmonkey.agentspaces.api.spi.BeaconHint;
import ai.badmonkey.agentspaces.api.spi.BeaconRequest;
import ai.badmonkey.agentspaces.bootstrap.UrlLocator;
import ai.badmonkey.agentspaces.common.id.GroupId;
import ai.badmonkey.agentspaces.common.id.PeerId;
import ai.badmonkey.agentspaces.content.Content;
import ai.badmonkey.agentspaces.groovy.files.FileShare;
import ai.badmonkey.agentspaces.groovy.files.FileShareLimits;
import ai.badmonkey.agentspaces.groovy.files.FileShareUnavailableException;
import ai.badmonkey.agentspaces.identity.FileKeystore;
import ai.badmonkey.agentspaces.identity.PeerIdentity;
import ai.badmonkey.agentspaces.peering.bootstrap.BootstrapChain;
import ai.badmonkey.agentspaces.peering.membership.GroupMembership;
import ai.badmonkey.agentspaces.runtime.FleetContext;
import ai.badmonkey.agentspaces.runtime.FleetRuntime;
import ai.badmonkey.agentspaces.runtime.PropertiesLoader;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import javax.inject.Inject;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.services.BuildService;
import org.gradle.api.services.BuildServiceParameters;

/**
 * The build peer of one connection (srad/agentspaces-gradle.md §3.2): a {@link FleetRuntime} that starts the first
 * time a task asks for the group, waits until an admitted member is in view (GP-J-08), serves every task of every
 * project in the build (GP-J-10), and leaves when Gradle closes the service at the end of the build.
 *
 * <p>Readiness waits for any admitted member, and not for one that holds the task's space: the core gives no
 * public way to learn which members hold a space. A {@code SpaceAdvertisement} has one id per space
 * ({@code aspace://<group>/<space>}) whoever issues it, the ad cache keeps one advertisement per id (the newest,
 * which is the build peer's own once it opens the space), and a peer advertisement lists no spaces.
 *
 * <p>The parameters carry only non-secret settings, since Gradle keeps them in the configuration cache. The PWS
 * address file, the invite and the keystore are read here when the peer starts, and only by the names and paths the
 * parameters hold (GP-J-04 to GP-J-06, GP-Q-SEC-04). An invite key is redeemed by {@link SocialInvite}; the
 * invite, the credential and the content key it gives stay in memory and are redacted from every message.
 */
public abstract class AgentSpacesBuildService implements BuildService<AgentSpacesBuildService.Params>, AutoCloseable {

    private static final Logger LOG = Logging.getLogger(AgentSpacesBuildService.class);
    private static final long READY_CHECK_NANOS = TimeUnit.MILLISECONDS.toNanos(50);
    private static final int COUNT_LIMIT = 10_000;
    /** How long the replicas must stay unchanged before a file task reads them (see {@link #settle}). */
    static final Duration SETTLE_QUIET = Duration.ofSeconds(1);
    /** The longest the settle wait lasts. */
    static final Duration SETTLE_MAX = Duration.ofSeconds(5);
    private static final String ADVICE = " Check that a member is running and reachable and admits this peer (an invite"
            + " group needs inviteEnv or inviteProperty), or raise joinTimeout.";

    private FleetRuntime runtime;
    private FleetContext context;
    private FileShare files;
    /** The spaces whose replicas went quiet once since the peer joined (see {@link #settle}). */
    private final Map<String, SettleOnce> settled = new ConcurrentHashMap<>();
    /** The replicas' change counters when the peer started, by space name (see {@link #settle}). */
    private final Map<String, Long> baseline = new ConcurrentHashMap<>();
    /** The roots tasks shared under {@code keep { none() }}, for the line at the end of the build (GP-K-04). */
    private final Set<String> unkept = new LinkedHashSet<>();
    private ConnectionSpec spec;
    private RuntimeException failure;
    private final List<String> secrets = new ArrayList<>();
    private volatile boolean ready;
    /** The social beacon of the connection's invite key when the build dials through it, else null. */
    private volatile String socialHost;
    /** When the join must be done by: the peer's start plus {@code joinTimeout}, so start and wait share one budget. */
    private volatile long joinDeadline;

    /** The settings of one connection, as the configuration cache keeps them. None of them is a secret. */
    public interface Params extends BuildServiceParameters {
        /** @return the connection's name */
        Property<String> getConnectionName();

        /** @return the group's local name */
        Property<String> getGroup();

        /** @return the beacon URL */
        Property<String> getBeacon();

        /** @return the group id */
        Property<String> getJoin();

        /** @return the founding text */
        Property<String> getFounding();

        /** @return the seeds */
        ListProperty<String> getSeeds();

        /** @return the spaces: the connection's own and the ones its tasks name */
        ListProperty<String> getSpaces();

        /** @return the security profile */
        Property<String> getProfile();

        /** @return whether a private beacon is accepted */
        Property<Boolean> getAllowPrivate();

        /** @return whether the connection joins the personal workspace */
        Property<Boolean> getPws();

        /** @return the name of the environment variable that holds the invite */
        Property<String> getInviteEnv();

        /** @return the name of the Gradle property that holds the invite */
        Property<String> getInviteProperty();

        /** @return the keystore directory */
        DirectoryProperty getKeystore();

        /** @return whether the keystore may sit inside the project directory */
        Property<Boolean> getAllowKeystoreInProject();

        /** @return the root project's directory, which a keystore stays out of */
        Property<String> getProjectDirectory();

        /** @return the address the build peer listens on */
        Property<String> getListen();

        /** @return whether tasks skip when the group cannot be reached */
        Property<Boolean> getOptional();

        /** @return how long to wait for a member */
        Property<Long> getJoinTimeoutMillis();

        /** @return whether Gradle runs with {@code --offline} */
        Property<Boolean> getOffline();

        /** @return whether a task of the connection works with files, so the peer runs content and trees (§3.2) */
        Property<Boolean> getFiles();

        /** @return the connection's directory under the build, {@code build/tmp/agentspaces/<connection>} */
        Property<String> getWorkDirectory();
    }

    /** @return Gradle's providers, which read an invite's Gradle property when the peer starts */
    @Inject
    protected abstract ProviderFactory getProviders();

    /**
     * The service name for a connection.
     *
     * @param connection the connection's name
     * @return the shared service's name
     */
    public static String serviceName(String connection) {
        return "agentspaces-" + connection;
    }

    /** @return whether tasks of this connection skip when the group cannot be reached */
    public boolean optional() {
        return getParameters().getOptional().getOrElse(false);
    }

    /** @return the connection's name */
    public String connectionName() {
        return getParameters().getConnectionName().get();
    }

    /** @return the spaces the build peer opens: the connection's own and the ones its tasks name (GP-J-12) */
    public List<String> spaces() {
        return getParameters().getSpaces().getOrElse(List.of()).stream().distinct().toList();
    }

    /**
     * The group, joined, with any admitted member in view.
     *
     * @return the group's context
     * @throws ConnectionUnavailableException when the group cannot be reached in time
     */
    public FleetContext context() {
        return context(List.of());
    }

    /**
     * The group, joined, with an admitted member in view, for a task that works in {@code space} (GP-J-08).
     *
     * @param space the task's space, which the connection declares
     * @return the group's context
     * @throws ConnectionUnavailableException when the group cannot be reached in time
     */
    public FleetContext context(String space) {
        return context(List.of(space));
    }

    /**
     * The group, joined, with an admitted member in view, for a task that works in {@code spaces} (GP-J-08). The
     * peer starts on the first call; the wait lasts up to {@code joinTimeout}, measured in time, while the bootstrap
     * chain retries on its own backoff.
     *
     * @param spaces the task's spaces, each declared by the connection
     * @return the group's context
     * @throws ConnectionUnavailableException when the build runs offline, there is no PWS, the peer cannot start, or
     *                                        no member appears within the join timeout
     * @throws InvalidUserDataException       when the connection does not declare one of the spaces
     */
    public FleetContext context(Collection<String> spaces) {
        FleetContext c = start();
        String name = connectionName();
        Set<String> wanted = new LinkedHashSet<>(spaces);
        for (String space : wanted) {
            if (!c.group().spaceNames().contains(space)) {
                throw new InvalidUserDataException("Connection '" + name + "' does not declare the space '" + space
                        + "'; its spaces are " + spaces() + ". Add it to " + Messages.where(name) + ".spaces."
                        + Messages.see(Messages.SPACES));
            }
        }
        if (ready) {
            return c;
        }
        Duration timeout = Duration.ofMillis(getParameters().getJoinTimeoutMillis().get());
        while (others(c).isEmpty()) {
            if (System.nanoTime() - joinDeadline > 0) {
                throw new ConnectionUnavailableException(notReady(c, timeout), null);
            }
            LockSupport.parkNanos(READY_CHECK_NANOS);
        }
        ready = true;
        return c;
    }

    private synchronized FleetContext start() {
        if (context != null) {
            return context;
        }
        if (failure != null) {
            throw failure;
        }
        try {
            context = open();
            return context;
        } catch (RuntimeException e) {
            closeRuntime();
            failure = e;
            throw e;
        }
    }

    private FleetContext open() {
        Params p = getParameters();
        String name = p.getConnectionName().get();
        joinDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(p.getJoinTimeoutMillis().get());
        if (p.getOffline().getOrElse(false)) {
            throw new ConnectionUnavailableException("Connection '" + name + "' cannot reach its group while Gradle"
                    + " runs with --offline. Run without --offline, or set " + Messages.where(name)
                    + ".optional = true to skip its tasks." + Messages.see(Messages.OFFLINE), null);
        }
        ConnectionSpec raw = rawSpec();
        ConnectionSpec resolved = raw;
        if (raw.pws()) {
            ConnectionProperties.checkPws(raw);
            Map<String, String> env = System.getenv();
            PwsConnection.Target target = PwsConnection.target(name, env, Path.of(System.getProperty("user.home")));
            resolved = PwsConnection.resolve(raw, target, env);
        }
        Invites.Invite invite = Invites.read(name, p.getInviteEnv().getOrNull(), p.getInviteProperty().getOrNull(),
                System::getenv, property -> getProviders().gradleProperty(property).getOrNull());
        if (invite != null) {
            secrets.add(invite.value());
        }
        String inviteKey = invite != null && Invites.isKey(invite.value()) ? invite.setting() : null;
        // The rules first, so a bad beacon fails before the invite's social beacon is asked (GP-J-02, GP-J-03).
        ConnectionProperties.check(resolved, inviteKey);
        spec = resolved;
        List<String> offLoopback = ConnectionProperties.devLocalOffLoopback(resolved);
        if (!offLoopback.isEmpty()) {
            LOG.warn("Connection '{}' uses the dev-local profile and dials {} off loopback. dev-local is meant for"
                    + " groups on this machine; set {}.profile to 'mtls' (the default) for a group on the network.{}",
                    name, offLoopback, Messages.where(name), Messages.see(Messages.PROFILES));
        }
        // The identity before the credential: an invite's credential is issued for this peer's PeerId (GP-J-06).
        Path keystore = keystore();
        PeerIdentity identity;
        try {
            identity = keystore == null ? PeerIdentity.generate() : FileKeystore.loadOrCreate(keystore);
        } catch (RuntimeException e) {
            throw new InvalidUserDataException(Messages.where(name) + ".keystore " + keystore + " cannot be read: "
                    + e.getMessage() + ". Fix or remove the directory." + Messages.see(Messages.KEYSTORE), e);
        }
        SocialInvite.Redeemed redeemed = null;
        if (invite != null) {
            redeemed = SocialInvite.redeem(resolved, invite.setting(), invite.value(), identity.peerId(), keystore,
                    null);
            secrets.add(redeemed.credential());
            secrets.add(redeemed.contentKey());
            if (redeemed.join() != null) {
                resolved = resolved.withJoin(redeemed.join());
                spec = resolved;
            }
            socialHost = redeemed.host();
        }
        Map<String, Object> tree = ConnectionProperties.tree(resolved, keystore == null ? null : keystore.toString(),
                redeemed == null ? null : redeemed.credential(), redeemed == null ? null : redeemed.contentKey(),
                inviteKey);
        if (p.getFiles().getOrElse(false)) {
            ConnectionProperties.withFiles(tree, Path.of(p.getWorkDirectory().get()).resolve("content").toString());
        }
        var properties = bind(name, tree);
        try {
            FleetRuntime.Builder builder = FleetRuntime.builder(properties).identity(identity);
            if (redeemed != null && redeemed.locator() != null) {
                // The invite's social beacon, asked after the connection's own seeds and beacon (case c, GP-J-05).
                builder.locator(redeemed.locator());
            }
            runtime = builder.start();
        } catch (RuntimeException e) {
            String message = String.valueOf(e.getMessage());
            String redacted = redact(message);
            throw new ConnectionUnavailableException(notStarted(resolved, redacted), redacted.equals(message) ? e : null);
        }
        FleetContext opened = runtime.context(resolved.group());
        if (p.getFiles().getOrElse(false) && opened.pdt().isPresent()) {
            // Follow the file-share map before the first anti-entropy round lands. A tree ref accepts a head's inline
            // nodes only when the head arrives as a space event; a ref opened later must fetch the version from the
            // head's writer, which may have left (a build that finished), and fails to load it.
            opened.pdt().get().treeRef(FileShareLimits.MAP_NAME);
            readBaseline(opened);
        }
        LOG.info("AgentSpaces connection '{}' started build peer {} for {} ({})", name, opened.peerId(),
                resolved.join() == null ? resolved.group() : resolved.join(), dialed(resolved));
        return opened;
    }

    /** Binds the starter's properties; a key or value the starter refuses fails here and names the key. */
    private ai.badmonkey.agentspaces.spring.AgentSpacesProperties bind(String name, Map<String, Object> tree) {
        try {
            return PropertiesLoader.map(tree);
        } catch (RuntimeException e) {
            throw new InvalidUserDataException(redact("Connection '" + name + "' has a setting the AgentSpaces"
                    + " starter refuses: " + e.getMessage()) + Messages.see(Messages.CONNECTIONS));
        }
    }

    /**
     * Why the peer did not start. Joining by id, the starter waits up to {@code joinTimeout} for the group's verified
     * founding as it starts, so this is usually a join that found no member; the beacon is asked once more to say why.
     */
    private String notStarted(ConnectionSpec s, String reason) {
        StringBuilder b = new StringBuilder("Connection '").append(s.name()).append("' could not start its build peer");
        if (s.join() != null) {
            Duration timeout = Duration.ofMillis(s.joinTimeoutMillis());
            b.append(" in group ").append(s.join()).append(" within ").append(seconds(timeout)).append(" (")
                    .append(Messages.where(s.name())).append(".joinTimeout)");
        }
        b.append(". It dialed ").append(dialed(s)).append(". The starter said: ").append(reason.strip());
        if (!reason.strip().endsWith(".")) {
            b.append('.');
        }
        String anchor = s.join() != null ? Messages.JOIN_TIMEOUT : Messages.CONNECTIONS;
        if (s.beacon() != null) {
            Diagnosis d = diagnose(s);
            if (d != null) {
                b.append(' ').append(d.text());
                anchor = d.anchor();
            }
        }
        if (anchor.equals(Messages.JOIN_TIMEOUT)) {
            b.append(ADVICE);
        }
        return redact(b.append(Messages.see(anchor)).toString());
    }

    private static String seconds(Duration timeout) {
        return timeout.toMillis() >= 1000 ? timeout.toSeconds() + " s" : timeout.toMillis() + " ms";
    }

    /** The keystore directory, checked against the project directory (GP-J-06); null for an ephemeral identity. */
    private Path keystore() {
        Params p = getParameters();
        if (!p.getKeystore().isPresent()) {
            return null;
        }
        Path keystore = p.getKeystore().get().getAsFile().toPath().toAbsolutePath().normalize();
        String name = p.getConnectionName().get();
        if (p.getProjectDirectory().isPresent() && !p.getAllowKeystoreInProject().getOrElse(false)) {
            Path project = real(Path.of(p.getProjectDirectory().get()).toAbsolutePath().normalize());
            if (real(keystore).startsWith(project)) {
                throw new InvalidUserDataException(Messages.where(name) + ".keystore is " + keystore + ", inside the"
                        + " project directory " + project + ", where it could be committed with the project. Move it"
                        + " out of the project (for example under ~/.agentspaces/keys), or set "
                        + Messages.where(name) + ".allowKeystoreInProject = true." + Messages.see(Messages.KEYSTORE));
            }
        }
        return keystore;
    }

    /** The path with its longest existing prefix resolved through symbolic links. */
    private static Path real(Path path) {
        Path existing = path;
        while (existing != null && !Files.exists(existing)) {
            existing = existing.getParent();
        }
        if (existing == null) {
            return path;
        }
        try {
            return existing.toRealPath().resolve(existing.relativize(path));
        } catch (IOException e) {
            return path;
        }
    }

    private String redact(String text) {
        return Invites.redact(text, secrets);
    }

    /**
     * What the build peer sees now, waiting first as {@link #context(Collection)} does for the connection's spaces.
     *
     * @return the status
     */
    public Status status() {
        FleetContext c = context(spaces());
        List<SpaceState> states = new ArrayList<>();
        for (String space : spaces()) {
            states.add(new SpaceState(space, count(c, space)));
        }
        List<String> endpoints = runtime.node().advertisedEndpoints().stream()
                .map(e -> e.transport() + "://" + e.address())
                .toList();
        return new Status(connectionName(), c.groupName(), GroupId.URI_PREFIX + c.group().id().value(),
                c.peerId().value(), spec.profile(), dialed(spec), trace(), endpoints, others(c), states,
                c.content().isPresent(), c.pdt().isPresent());
    }

    /**
     * One connection's state (GP-J-13). It holds no secret.
     *
     * @param connection the connection's name
     * @param group      the group's local name
     * @param groupId    the group's id
     * @param peer       the build peer's PeerId
     * @param profile    the security profile
     * @param dialed     where the connection dialed
     * @param locator    the locator evidence: the last hint and the bootstrap chain's rows
     * @param listening  the endpoints the build peer advertises; empty for a dial-only peer
     * @param members    the PeerIds of the other members in view
     * @param spaces     the declared spaces
     * @param content    whether the content swarm runs
     * @param pdt        whether the persistent trees run
     */
    public record Status(String connection, String group, String groupId, String peer, String profile, String dialed,
                         List<String> locator, List<String> listening, List<String> members, List<SpaceState> spaces,
                         boolean content, boolean pdt) {
    }

    /**
     * A declared space.
     *
     * @param name    its name
     * @param entries the entries the build peer reads in it, or -1 when it cannot count them
     */
    public record SpaceState(String name, int entries) {
    }

    /**
     * The locator evidence of the group's last locate (GP-J-13): the hint's evidence and endpoints, then one line
     * per locator the bootstrap chain asked. Empty before the peer started.
     *
     * @return the lines
     */
    public synchronized List<String> trace() {
        if (runtime == null || context == null) {
            return List.of();
        }
        GroupId id = context.group().id();
        List<String> lines = new ArrayList<>();
        Optional<BeaconHint> hint = runtime.node().lastBeaconHint(id);
        hint.ifPresent(h -> lines.add("hint: " + (h.evidence().isBlank() ? "(no evidence)" : h.evidence())
                + " " + h.endpoints().stream().map(e -> e.transport() + "://" + e.address()).toList()));
        for (BootstrapChain.Trace row : runtime.node().lastBootstrapTrace(id)) {
            StringBuilder b = new StringBuilder(row.locator()).append(": ").append(row.endpoints())
                    .append(" endpoint(s) in ").append(row.millis()).append(" ms");
            if (row.evidence() != null && !row.evidence().isBlank()) {
                b.append(", ").append(row.evidence());
            }
            if (row.error() != null) {
                b.append(", error: ").append(row.error());
            }
            lines.add(redact(b.toString()));
        }
        return lines;
    }

    private String notReady(FleetContext c, Duration timeout) {
        String name = connectionName();
        StringBuilder b = new StringBuilder("Connection '").append(name).append("' found no member of group ")
                .append(GroupId.URI_PREFIX).append(c.group().id().value());
        b.append(" within ").append(seconds(timeout)).append(" (").append(Messages.where(name)).append(".joinTimeout). It dialed ")
                .append(dialed(spec)).append('.');
        List<String> trace = trace();
        if (!trace.isEmpty()) {
            b.append(" Locator: ").append(String.join("; ", trace)).append('.');
        }
        String anchor = Messages.JOIN_TIMEOUT;
        if (spec.beacon() != null) {
            Diagnosis d = diagnose(spec);
            if (d != null) {
                b.append(' ').append(d.text());
                anchor = d.anchor();
            }
        }
        if (anchor.equals(Messages.JOIN_TIMEOUT)) {
            b.append(ADVICE);
        }
        return redact(b.append(Messages.see(anchor)).toString());
    }

    private record Diagnosis(String text, String anchor) {
    }

    /**
     * Why a beacon gave no seeds, asked once more through the shipped {@code UrlLocator} with the connection's
     * guards: a refused document (unsigned, a bad signature, another signer, plain HTTP, a private target), or a
     * document that does not list the group {@code join} names (GP-J-03, GP-Q-SEC-01 to SEC-03).
     */
    private static Diagnosis diagnose(ConnectionSpec s) {
        URI uri = URI.create(s.beacon());
        UrlLocator.Options options = UrlLocator.Options.defaults()
                .withAllowPlain("http".equalsIgnoreCase(uri.getScheme()))
                .withAllowPrivate(ConnectionProperties.loopback(uri.getHost()) || s.allowPrivate());
        if (s.beaconPeer() != null) {
            options = options.withBeaconPeer(PeerId.of(s.beaconPeer()));
        }
        UrlLocator locator = new UrlLocator(List.of(uri), options, null);
        Optional<GroupId> join = s.join() == null ? Optional.empty() : Optional.of(GroupId.ofUri(s.join()));
        String where = Messages.where(s.name());
        try {
            BeaconHint hint = locator.fetch(s.beacon(), new BeaconRequest(s.group(), join, "tcp", Set.of("tcp")));
            if (!hint.isEmpty() || join.isEmpty()) {
                return null;
            }
            String other = "";
            try {
                BeaconHint byName = locator.fetch(s.beacon(),
                        new BeaconRequest(s.group(), Optional.empty(), "tcp", Set.of("tcp")));
                if (byName.groupId().isPresent()) {
                    other = " Its group '" + s.group() + "' has the id " + GroupId.URI_PREFIX
                            + byName.groupId().get().value() + ".";
                }
            } catch (IOException e) {
                // the first fetch answered; the second only adds detail
            }
            return new Diagnosis("The beacon " + s.beacon() + " lists no group with the id " + s.join() + " that "
                    + where + ".join pins, so the build peer refuses it." + other + " Check join, or the beacon"
                    + " URL.", Messages.JOIN_PIN);
        } catch (IOException e) {
            String message = String.valueOf(e.getMessage());
            String anchor = message.contains("signature") || message.contains("signed by")
                    ? Messages.BEACON_SIGNATURE : message.contains("refusing") ? Messages.BEACON : Messages.JOIN_TIMEOUT;
            return new Diagnosis("The beacon was refused: " + message + ".", anchor);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String dialed(ConnectionSpec s) {
        StringBuilder b = new StringBuilder();
        if (s.beacon() != null) {
            b.append("the beacon ").append(s.beacon());
            if (s.beaconPeer() != null) {
                b.append(" (signer pinned to ").append(s.beaconPeer()).append(')');
            }
        }
        if (!s.seeds().isEmpty()) {
            b.append(b.isEmpty() ? "" : " and ").append("the seeds ").append(s.seeds());
        }
        if (socialHost != null) {
            b.append(b.isEmpty() ? "" : " and ").append("the invite's social beacon ").append(socialHost);
        }
        return b.toString();
    }

    ConnectionSpec rawSpec() {
        Params p = getParameters();
        return new ConnectionSpec(p.getConnectionName().get(), p.getGroup().get(), p.getBeacon().getOrNull(),
                p.getJoin().getOrNull(), p.getFounding().getOrNull(), p.getSeeds().getOrElse(List.of()), spaces(),
                p.getProfile().get(), p.getAllowPrivate().getOrElse(false), p.getPws().getOrElse(false), null,
                p.getListen().getOrNull(), p.getJoinTimeoutMillis().get());
    }

    /**
     * The other admitted members in the group's view, not suspected, by PeerId.
     *
     * @param c the group's context
     * @return the PeerIds, sorted
     */
    static List<String> others(FleetContext c) {
        String self = c.peerId().value();
        return c.group().runtime().membership().allMembers().stream()
                .filter(m -> !m.suspect())
                .map(GroupMembership.Member::id)
                .map(PeerId::value)
                .filter(id -> !id.equals(self))
                .sorted()
                .toList();
    }

    private static int count(FleetContext c, String space) {
        try {
            return c.group().space(space).readAllEntries(Template.of(Object.class), COUNT_LIMIT).size();
        } catch (RuntimeException e) {
            return -1;
        }
    }

    private void closeRuntime() {
        if (runtime != null) {
            try {
                runtime.close();
            } catch (RuntimeException e) {
                LOG.warn("AgentSpaces connection '{}' did not close cleanly: {}", connectionName(), redact(e.toString()));
            }
            runtime = null;
        }
    }

    /**
     * The Groovy library's file API over this connection's group (§3.2, §3.8), joined and ready for {@code space}.
     *
     * @param space the task's space, which the connection declares
     * @return the file API
     * @throws ConnectionUnavailableException when the group cannot be reached in time
     */
    public FileShare files(String space) {
        FleetContext c = context(space);
        settle(c, space);
        synchronized (this) {
            if (files == null) {
                try {
                    files = FileShare.over(c);
                } catch (FileShareUnavailableException e) {
                    throw new IllegalStateException("Connection '" + connectionName() + "' started its build peer"
                            + " without " + e.missing() + ", which file tasks need: " + e.getMessage(), e);
                }
            }
            return files;
        }
    }

    /**
     * Waits until this newcomer's replicas have taken the group's state, so a task reads the group's {@code file-share}
     * map and notices rather than empty replicas. The core gives no signal that a newcomer's first anti-entropy round
     * has landed, so the wait judges it from the replicas' change counters, read when the peer started: it ends once
     * the persistent trees' ref space, the content space or the task's space has changed since then and none has
     * changed for {@link #SETTLE_QUIET}, or at {@link #SETTLE_MAX} in a group with nothing to send. It wakes on each
     * change, through {@code Space.onChangeSignal}, and runs once per space per build.
     *
     * @param c     the group's context
     * @param space the task's space
     */
    void settle(FleetContext c, String space) {
        List<Space> waiting = new ArrayList<>();
        if (c.pdt().isPresent()) {
            waiting.add(c.pdt().get().refSpace());
        }
        c.content().ifPresent(content -> waiting.add(content.spaces().space()));
        waiting.add(c.group().space(space));
        // one wait per space; a task that asks while another task of the build waits for the same space waits with it
        SettleOnce once = settled.computeIfAbsent(space, k -> new SettleOnce());
        synchronized (once) {
            if (once.done) {
                return;
            }
            awaitQuiet(waiting);
            once.done = true;
        }
    }

    /** Whether a space's replicas have settled once in this build. */
    private static final class SettleOnce {
        private boolean done;
    }

    private void awaitQuiet(List<Space> waiting) {
        Semaphore wake = new Semaphore(0);
        List<AutoCloseable> signals = new ArrayList<>();
        try {
            for (Space replica : waiting) {
                signals.add(replica.onChangeSignal(wake::release));
            }
            long start = System.nanoTime();
            long[] seen = new long[waiting.size()];
            boolean changed = false;
            for (int i = 0; i < seen.length; i++) {
                seen[i] = waiting.get(i).changeSignals();
                changed |= seen[i] != baseline.getOrDefault(waiting.get(i).name(), seen[i]);
            }
            long quietSince = start;
            while (true) {
                long now = System.nanoTime();
                for (int i = 0; i < seen.length; i++) {
                    long current = waiting.get(i).changeSignals();
                    if (current != seen[i]) {
                        seen[i] = current;
                        quietSince = now;
                        changed = true;
                    }
                }
                long quietLeft = changed ? SETTLE_QUIET.toNanos() - (now - quietSince) : Long.MAX_VALUE;
                long maxLeft = SETTLE_MAX.toNanos() - (now - start);
                if (quietLeft <= 0 || maxLeft <= 0) {
                    LOG.debug("AgentSpaces connection '{}': replicas {} settled after {} ms ({})", connectionName(),
                            waiting.stream().map(Space::name).toList(), (now - start) / 1_000_000,
                            changed ? "quiet" : "nothing arrived");
                    return;
                }
                if (wake.tryAcquire(Math.min(quietLeft, maxLeft), TimeUnit.NANOSECONDS)) {
                    wake.drainPermits();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            for (AutoCloseable signal : signals) {
                try {
                    signal.close();
                } catch (Exception ignored) {
                    // the signal ends with the space
                }
            }
        }
    }

    /** Reads the replicas' change counters as the peer starts, for {@link #settle}. */
    private void readBaseline(FleetContext c) {
        c.pdt().ifPresent(pdt -> baseline.put(pdt.refSpace().name(), pdt.refSpace().changeSignals()));
        c.content().ifPresent(content -> baseline.put(content.spaces().space().name(),
                content.spaces().space().changeSignals()));
        for (String name : c.group().spaceNames()) {
            baseline.put(name, c.group().space(name).changeSignals());
        }
    }

    /**
     * Notes roots a task shared under {@code keep { none() }}, so the build's end can say which ones no other member
     * held (GP-K-04).
     *
     * @param roots the roots
     */
    public synchronized void sharedUnkept(Collection<String> roots) {
        unkept.addAll(roots);
    }

    /**
     * The roots shared under {@code keep { none() }} that no other admitted member holds complete now, by the
     * group's {@code Holding} entries.
     *
     * @return the roots, in the order they were shared
     */
    synchronized List<String> unheld() {
        if (unkept.isEmpty() || context == null || context.content().isEmpty()) {
            return List.of();
        }
        Content content = context.content().get();
        Set<String> members = new LinkedHashSet<>(others(context));
        List<String> out = new ArrayList<>();
        for (String root : unkept) {
            boolean held = content.spaces().holdings(root).stream()
                    .anyMatch(h -> h.complete() && members.contains(h.holder().value()));
            if (!held) {
                out.add(root);
            }
        }
        return out;
    }

    /** The line of GP-K-04. */
    static String unheldLine(String connection, List<String> roots) {
        return "AgentSpaces connection '" + connection + "': " + roots.size() + " root(s) shared with keep { none() } had"
                + " no other holder when the build peer left, so no member can fetch them until someone shares them"
                + " again: " + String.join(", ", roots) + ". Use keep { holders(1) } to wait for a copy."
                + Messages.see(Messages.KEEP);
    }

    /**
     * Waits, bounded, until the build peer's links have carried nothing for longer than its coalescing window, so the
     * writes of the build's last task leave the outbox on a live link before the peer leaves (see {@link OutboundQuiet}
     * for why: {@code PeerNode.close()} flushes the outbox as it closes the links, and the member drops that last
     * batch). Nothing to wait for when the peer never started.
     */
    private void awaitOutboundQuiet() {
        FleetRuntime r = runtime;
        if (r == null) {
            return;
        }
        Duration quiet = OutboundQuiet.quietFor(r.properties().getCoalesceMillis());
        Duration max = OutboundQuiet.maxFor(quiet);
        OutboundQuiet.Outcome outcome;
        try {
            outcome = OutboundQuiet.await(() -> r.node().traffic().bytesSent(), quiet, max);
        } catch (RuntimeException e) {
            LOG.debug("AgentSpaces connection '{}' could not read its traffic before leaving: {}", connectionName(),
                    e.toString());
            return;
        }
        if (outcome.quiet()) {
            LOG.info("AgentSpaces connection '{}': the build peer's links were quiet for {} ms after {} ms; leaving",
                    connectionName(), quiet.toMillis(), outcome.waited().toMillis());
        } else {
            LOG.lifecycle("AgentSpaces connection '{}': the build peer's links did not go quiet for {} ms within {} ms;"
                    + " it leaves now, and a write of the last task may not reach the group.", connectionName(),
                    quiet.toMillis(), outcome.waited().toMillis());
        }
    }

    /**
     * Leaves the group: Gradle calls this when the build finishes. The build peer first waits until its links have
     * gone quiet ({@link #awaitOutboundQuiet}), so the last task's writes leave the node's outbox on a live link.
     */
    @Override
    public synchronized void close() {
        try {
            List<String> left = unheld();
            if (!left.isEmpty()) {
                // GP-K-04: one line, and close() waits for no holder (GP-K-02).
                LOG.lifecycle(unheldLine(connectionName(), left));
            }
        } catch (RuntimeException e) {
            LOG.debug("AgentSpaces connection '{}' could not read the holders of its keep-none roots: {}",
                    connectionName(), e.toString());
        }
        unkept.clear();
        settled.clear();
        baseline.clear();
        files = null;
        context = null;
        awaitOutboundQuiet();
        closeRuntime();
        secrets.clear();
    }
}
