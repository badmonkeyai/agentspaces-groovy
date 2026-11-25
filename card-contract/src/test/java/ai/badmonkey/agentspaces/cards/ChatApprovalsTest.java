package ai.badmonkey.agentspaces.cards;

import static org.assertj.core.api.Assertions.*;

import ai.badmonkey.agentspaces.common.id.PeerId;
import java.util.*;
import org.junit.jupiter.api.Test;

class ChatApprovalsTest {
  @Test
  void proofBindsArgumentsThreadAndAuthenticatedWritersAndCannotBeReplayed() {
    var card = AssetCallsTest.card(Map.of("hitl.write", "chat", "input-schema", "{}"));
    var args =
        AssetCalls.decode(card.access(), Map.of("arguments", "{\"x\":2}", "approval", "yes"));
    String question = ChatApprovals.questionId(card.asset(), "write", args.json());
    List<ChatApprovals.Line> lines = new ArrayList<>();
    lines.add(
        new ChatApprovals.Line(
            Map.of("id", question, "key", "thread", "at", "2026-11-24T10:00:00Z"), "caller"));
    lines.add(
        new ChatApprovals.Line(
            Map.of(
                "id",
                "yes",
                "key",
                "thread",
                "at",
                "2026-11-24T10:00:01Z",
                "from",
                Map.of("kind", "person"),
                "text",
                "yes"),
            "human-host"));
    var verifier = new ChatApprovals(() -> lines);
    var request = new AssetCalls.ApprovalRequest(card, "write", args, "i", new PeerId("caller"));
    assertThatThrownBy(
            () ->
                verifier.authorize(
                    new AssetCalls.ApprovalRequest(card, "write", args, "i", new PeerId("forged"))))
        .isInstanceOf(AssetCalls.ConfirmationRequired.class);
    var changed =
        AssetCalls.decode(card.access(), Map.of("arguments", "{\"x\":3}", "approval", "yes"));
    assertThatThrownBy(
            () ->
                verifier.authorize(
                    new AssetCalls.ApprovalRequest(
                        card, "write", changed, "i", new PeerId("caller"))))
        .isInstanceOf(AssetCalls.ConfirmationRequired.class);
    var permit = verifier.authorize(request);
    assertThatThrownBy(() -> verifier.authorize(request))
        .isInstanceOf(AssetCalls.ConfirmationRequired.class);
    permit.close(); // failed operation releases the reservation
    permit = verifier.authorize(request);
    permit.commit();
    permit.close();
    assertThatThrownBy(() -> verifier.authorize(request))
        .isInstanceOf(AssetCalls.ConfirmationRequired.class);
    lines.set(1, new ChatApprovals.Line(lines.get(1).fields(), "caller"));
    assertThatThrownBy(() -> new ChatApprovals(() -> lines).authorize(request))
        .isInstanceOf(AssetCalls.ConfirmationRequired.class);
  }
}
