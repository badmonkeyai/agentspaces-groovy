package ai.badmonkey.agentspaces.cards;

import static org.assertj.core.api.Assertions.*;

import ai.badmonkey.agentspaces.api.ad.AssetCard;
import ai.badmonkey.agentspaces.common.id.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class AssetCallsTest {
  static AssetCard card(Map<String, String> access) {
    return new AssetCard(
        "id",
        new PeerId("server"),
        new GroupId("group"),
        Instant.EPOCH,
        Duration.ofMinutes(1),
        "asset",
        "uri",
        "desc",
        "query:test",
        "PT1S",
        Map.of(),
        access);
  }

  @Test
  void platformOperationsRoutesAndEffectsNeedNoConsoleHints() {
    assertThat(AssetCalls.invocable(Map.of("mode", "invoke", "invoke-ops", "call"))).isTrue();
    assertThat(AssetCalls.operations(Map.of("invoke-ops", " call, update,call ")))
        .containsExactly("call", "update");
    assertThat(AssetCalls.invocable(Map.of("mode", "read-only", "invoke-ops", "call"))).isFalse();
    assertThat(AssetCalls.space(Map.of(), null)).isEqualTo("data");
    assertThat(AssetCalls.space(Map.of("space", "declared"), "configured")).isEqualTo("configured");
    assertThat(AssetCalls.effects("writes, destructive,open-world,writes"))
        .isEqualTo("writes,destructive,open-world");
    assertThatThrownBy(() -> AssetCalls.effects("writes,unknown"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void envelopesKeepTypesAndRejectAmbiguousInputs() {
    var access = Map.of("input-schema", "{}");
    var decoded =
        AssetCalls.decode(
            access,
            Map.of(
                "arguments",
                "{\"x\":2,\"rows\":[{\"a\":true}]}",
                "x",
                "2",
                "rows",
                "[{\"a\":true}]",
                "approval",
                "yes-id"));
    assertThat(decoded.values().get("x")).isEqualTo(2);
    assertThat(decoded.values().get("rows")).isInstanceOf(List.class);
    assertThat(decoded.values()).doesNotContainKey("approval");
    assertThat(decoded.approval()).isEqualTo("yes-id");
    for (String bad : List.of("[]", "null", "{", "{\"x\":1,\"x\":2}"))
      assertThatThrownBy(() -> AssetCalls.decode(access, Map.of("arguments", bad)))
          .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> AssetCalls.decode(access, Map.of("arguments", "{\"x\":2}", "x", "3")))
        .hasMessageContaining("Conflicting");
    assertThat(AssetCalls.decode(access, Map.of("x", "2")).values()).containsEntry("x", "2");
    assertThat(AssetCalls.encode(card(access), Map.of("x", 2), "proof"))
        .containsExactlyInAnyOrderEntriesOf(Map.of("arguments", "{\"x\":2}", "approval", "proof"));
  }

  @Test
  void canonicalQueryWinsAndConfirmationFailsClosed() {
    assertThat(AssetCalls.readable(Map.of("query", AssetCalls.QUERY))).isTrue();
    assertThat(AssetCalls.readable(Map.of("protocol", AssetCalls.QUERY))).isTrue();
    assertThat(AssetCalls.readable(Map.of("query", "other", "protocol", AssetCalls.QUERY)))
        .isFalse();
    var c = card(Map.of("hitl.write", "chat"));
    assertThatThrownBy(
            () ->
                AssetCalls.authorize(
                    c,
                    "write",
                    AssetCalls.decode(Map.of(), Map.of()),
                    "i",
                    new PeerId("caller"),
                    null))
        .isInstanceOf(AssetCalls.ConfirmationRequired.class);
    assertThatThrownBy(
            () ->
                AssetCalls.authorize(
                    c,
                    "write",
                    AssetCalls.decode(Map.of(), Map.of("approval", "fake")),
                    "i",
                    new PeerId("caller"),
                    null))
        .isInstanceOf(AssetCalls.ConfirmationRequired.class);
  }
}
