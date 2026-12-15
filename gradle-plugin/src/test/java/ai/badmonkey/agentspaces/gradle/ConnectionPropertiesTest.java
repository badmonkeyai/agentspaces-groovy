/*
 * Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0.
 */
package ai.badmonkey.agentspaces.gradle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ai.badmonkey.agentspaces.runtime.PropertiesLoader;
import ai.badmonkey.agentspaces.runtime.RuntimeProperties;
import ai.badmonkey.agentspaces.spring.AgentSpacesProperties;
import java.util.List;
import java.util.Map;
import org.gradle.api.InvalidUserDataException;
import org.junit.jupiter.api.Test;

/** The connection rules of srad/agentspaces-gradle.md §3.1, GP-J-01 to GP-J-03. */
class ConnectionPropertiesTest {

    private static final String ID = "aspace://zDmRCrAo7RyyXqZJbkKLbvy6Uv51GEBPpyi2GLa5mX729";

    private static ConnectionSpec spec(String beacon, String join, String founding, List<String> seeds) {
        return new ConnectionSpec("team", "team", beacon, join, founding, seeds, List.of("builds"), "mtls", false);
    }

    @Test
    void aPinnedHttpsBeaconBindsToTheStartersProperties() {
        Map<String, Object> tree = ConnectionProperties.tree(
                spec("https://beacon.example.com/.well-known/agentspaces/beacon.json", ID, null, List.of()));

        AgentSpacesProperties bound = PropertiesLoader.map(tree);

        assertThat(bound.getSecurity().getProfile()).isEqualTo("mtls");
        AgentSpacesProperties.Group group = bound.getGroups().getFirst();
        assertThat(group.getName()).isEqualTo("team");
        assertThat(group.getJoin()).isEqualTo(ID);
        assertThat(group.getSpaces()).extracting(AgentSpacesProperties.SpaceDef::getName).containsExactly("builds");
        var bootstrap = ((RuntimeProperties.Group) group).getBootstrap();
        assertThat(bootstrap.getUrl()).isEqualTo("https://beacon.example.com/.well-known/agentspaces/beacon.json");
        assertThat(bootstrap.getOrder()).containsExactly("seeds", "url");
        assertThat(bootstrap.getUrlAllowPlain()).isFalse();
        assertThat(bootstrap.getUrlAllowPrivate()).isFalse();
    }

    @Test
    void aConnectionWithFileTasksRunsContentAndTreesWithTheirStoresInTheBuild() {
        Map<String, Object> tree = ConnectionProperties.withFiles(ConnectionProperties.tree(
                spec("https://beacon.example.com/.well-known/agentspaces/beacon.json", ID, null, List.of())),
                "/work/app/build/tmp/agentspaces/team/content");

        AgentSpacesProperties bound = PropertiesLoader.map(tree);

        assertThat(bound.getContent().isEnabled()).isTrue();
        assertThat(bound.getContent().getStore().getBackends()).containsExactly("file");
        assertThat(bound.getContent().getStore().getPath()).isEqualTo("/work/app/build/tmp/agentspaces/team/content");
        assertThat(bound.getPdt().isEnabled()).isTrue();
        assertThat(bound.getPdt().getStore().getKind()).isEqualTo("memory");
    }

    @Test
    void aConnectionWithoutFileTasksLeavesContentAndTreesOff() {
        AgentSpacesProperties bound = PropertiesLoader.map(ConnectionProperties.tree(
                spec("https://beacon.example.com/.well-known/agentspaces/beacon.json", ID, null, List.of())));

        assertThat(bound.getContent().isEnabled()).isFalse();
        assertThat(bound.getPdt().isEnabled()).isFalse();
    }

    @Test
    void aLoopbackBeaconMayUsePlainHttpAndNeedsNoPin() {
        Map<String, Object> tree = ConnectionProperties.tree(
                spec("http://127.0.0.1:7670/.well-known/agentspaces/beacon.json", null, "builds-v1", List.of()));

        var bootstrap = ((RuntimeProperties.Group) PropertiesLoader.map(tree).getGroups().getFirst()).getBootstrap();
        assertThat(bootstrap.getUrlAllowPlain()).isTrue();
        assertThat(bootstrap.getUrlAllowPrivate()).isTrue();
    }

    @Test
    void plainHttpOffLoopbackIsRefused() {
        assertThatThrownBy(() -> ConnectionProperties.tree(spec("http://beacon.example.com/b.json", ID, null,
                List.of()))).isInstanceOf(InvalidUserDataException.class)
                .hasMessageContaining("agentspaces.connections.team.beacon").hasMessageContaining("plain http://");
    }

    @Test
    void aNetworkBeaconWithoutAPinnedGroupIsRefused() {
        assertThatThrownBy(() -> ConnectionProperties.tree(spec("https://beacon.example.com/b.json", null,
                "builds-v1", List.of()))).isInstanceOf(InvalidUserDataException.class)
                .hasMessageContaining("must pin the group with 'join'");
    }

    @Test
    void exactlyOneOfJoinAndFoundingNamesTheGroup() {
        assertThatThrownBy(() -> ConnectionProperties.tree(spec(null, null, null, List.of("127.0.0.1:7500"))))
                .hasMessageContaining("exactly one of 'join'");
        assertThatThrownBy(() -> ConnectionProperties.tree(spec(null, ID, "builds-v1", List.of("127.0.0.1:7500"))))
                .hasMessageContaining("exactly one of 'join'");
    }

    @Test
    void aConnectionNeedsSomewhereToDial() {
        assertThatThrownBy(() -> ConnectionProperties.tree(spec(null, ID, null, List.of())))
                .hasMessageContaining("set 'beacon' or 'seeds'");
    }

    @Test
    void joinMustBeAnAspaceId() {
        assertThatThrownBy(() -> ConnectionProperties.tree(spec(null, "zDmR", null, List.of("127.0.0.1:7500"))))
                .hasMessageContaining("aspace:// group id");
    }

    @Test
    void loopbackIsJudgedByLiteralWithoutResolving() {
        assertThat(ConnectionProperties.loopback("localhost")).isTrue();
        assertThat(ConnectionProperties.loopback("127.0.0.1")).isTrue();
        assertThat(ConnectionProperties.loopback("[::1]")).isTrue();
        assertThat(ConnectionProperties.loopback("127.example.com")).isFalse();
        assertThat(ConnectionProperties.loopback("10.0.0.1")).isFalse();
    }

    private static ConnectionSpec full(String beacon, String join, List<String> seeds, String profile,
                                       boolean allowPrivate, boolean pws, String beaconPeer, String listen) {
        return new ConnectionSpec("team", "team", beacon, join, null, seeds, List.of("builds"), profile, allowPrivate,
                pws, beaconPeer, listen, 30_000);
    }

    @Test
    void theKeystoreListenSignerJoinTimeoutAndCredentialBindToTheStartersKeys() {
        Map<String, Object> tree = ConnectionProperties.tree(full("http://127.0.0.1:7670/b.json", ID, List.of(),
                "dev-local", false, true, "zFfQg1SMCMtix7vW8gK8fVM9kHEBJAs2JBzZ4xFcQX313", "0.0.0.0:7700"),
                "/keys/build", "d1:credential");

        AgentSpacesProperties bound = PropertiesLoader.map(tree);

        assertThat(bound.getKeystore()).isEqualTo("/keys/build");
        assertThat(bound.getBind()).isEqualTo("0.0.0.0:7700");
        assertThat(bound.getSecurity().getProfile()).isEqualTo("dev-local");
        AgentSpacesProperties.Group group = bound.getGroups().getFirst();
        assertThat(group.getJoinCredential()).isEqualTo("d1:credential");
        assertThat(group.getJoinTimeoutMillis()).isEqualTo(30_000);
        var bootstrap = ((RuntimeProperties.Group) group).getBootstrap();
        assertThat(bootstrap.getBeaconPeer()).isEqualTo("zFfQg1SMCMtix7vW8gK8fVM9kHEBJAs2JBzZ4xFcQX313");
    }

    @Test
    void withoutAListenAddressThePeerIsDialOnlyAndNoSecretIsBound() {
        Map<String, Object> tree = ConnectionProperties.tree(spec("https://beacon.example.com/b.json", ID, null,
                List.of()));

        assertThat(tree).doesNotContainKeys("bind", "keystore");
        AgentSpacesProperties bound = PropertiesLoader.map(tree);
        assertThat(bound.getBind()).isNull();
        assertThat(bound.getGroups().getFirst().getJoinCredential()).isNull();
    }

    @Test
    void privateTargetsNeedAllowPrivate() {
        var refused = ((RuntimeProperties.Group) PropertiesLoader.map(ConnectionProperties.tree(full(
                "https://10.0.0.5/b.json", ID, List.of(), "mtls", false, false, null, null))).getGroups().getFirst())
                .getBootstrap();
        var allowed = ((RuntimeProperties.Group) PropertiesLoader.map(ConnectionProperties.tree(full(
                "https://10.0.0.5/b.json", ID, List.of(), "mtls", true, false, null, null))).getGroups().getFirst())
                .getBootstrap();

        assertThat(refused.getUrlAllowPrivate()).isFalse();
        assertThat(refused.getUrlAllowPlain()).isFalse();
        assertThat(allowed.getUrlAllowPrivate()).isTrue();
    }

    @Test
    void pwsExcludesBeaconSeedsJoinAndFounding() {
        ConnectionSpec raw = new ConnectionSpec("home", "home", "https://b.example.com/b.json", ID, "builds-v1",
                List.of("127.0.0.1:7500"), List.of(), "dev-local", true, true, null, null, 60_000);

        assertThatThrownBy(() -> ConnectionProperties.checkPws(raw)).isInstanceOf(InvalidUserDataException.class)
                .hasMessageContaining("agentspaces.connections.home uses pws()")
                .hasMessageContaining("must not also set beacon, seeds, join, founding")
                .hasMessageContaining("agentspaces-groovy/docs/gradle.md#pws");
        ConnectionProperties.checkPws(new ConnectionSpec("home", "home", null, null, null, List.of(), List.of(),
                "dev-local", true, true, null, null, 60_000));
    }

    @Test
    void aResolvedPwsConnectionNeedsItsSigner() {
        assertThatThrownBy(() -> ConnectionProperties.tree(full("http://127.0.0.1:7670/b.json", ID, List.of(),
                "dev-local", true, true, null, null))).hasMessageContaining("names no beacon signer");
    }

    @Test
    void devLocalOffLoopbackIsFoundInTheBeaconAndTheSeeds() {
        assertThat(ConnectionProperties.devLocalOffLoopback(full("https://beacon.example.com/b.json", ID,
                List.of("tcp://10.0.0.7:7500", "127.0.0.1:7501", "[::1]:7502"), "dev-local", false, false, null,
                null))).containsExactly("beacon.example.com", "10.0.0.7");
        assertThat(ConnectionProperties.devLocalOffLoopback(full("https://beacon.example.com/b.json", ID,
                List.of(), "mtls", false, false, null, null))).isEmpty();
        assertThat(ConnectionProperties.devLocalOffLoopback(full("http://127.0.0.1:7670/b.json", ID,
                List.of("localhost:7500"), "dev-local", false, false, null, null))).isEmpty();
    }

    @Test
    void failuresEndWithAGuideAnchor() {
        assertThatThrownBy(() -> ConnectionProperties.tree(spec("http://beacon.example.com/b.json", ID, null,
                List.of()))).hasMessageEndingWith("See agentspaces-groovy/docs/gradle.md#beacon.");
        assertThatThrownBy(() -> ConnectionProperties.tree(spec("https://beacon.example.com/b.json", null,
                "builds-v1", List.of()))).hasMessageEndingWith("See agentspaces-groovy/docs/gradle.md#join-pin.");
        assertThatThrownBy(() -> ConnectionProperties.tree(spec(null, ID, null, List.of())))
                .hasMessageEndingWith("See agentspaces-groovy/docs/gradle.md#connections.");
    }
}
