/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.cards;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;

/**
 * Authenticated space-writer chat proof. A person field is an assertion by the chat-host peer, not
 * a user signature.
 */
public final class ChatApprovals implements AssetCalls.ApprovalVerifier {
  public record Line(Map<String, Object> fields, String peer) {}

  private final Supplier<List<Line>> lines;
  // Fail closed at capacity; never evict spent proofs and silently permit their replay.
  private final Map<String, String> reserved = new HashMap<>();

  public ChatApprovals(Supplier<List<Line>> lines) {
    this.lines = Objects.requireNonNull(lines);
  }

  public static String questionId(String asset, String operation, String arguments) {
    try {
      Object parsed =
          new com.fasterxml.jackson.databind.ObjectMapper().readValue(arguments, Object.class);
      byte[] hash =
          MessageDigest.getInstance("SHA-256")
              .digest(
                  (asset + "#" + operation + "#" + AssetCalls.json(parsed))
                      .getBytes(StandardCharsets.UTF_8));
      return "confirm-" + HexFormat.of().formatHex(hash, 0, 12);
    } catch (Exception e) {
      throw new IllegalArgumentException("Cannot canonicalize confirmation", e);
    }
  }

  @Override
  public synchronized AssetCalls.Permit authorize(AssetCalls.ApprovalRequest request) {
    if (!"chat".equals(request.card().access().get("hitl." + request.operation())))
      throw refused("This verifier supports chat only; configure an alert/desk verifier");
    if (request.requester() == null) throw refused("No authenticated requester");
    String approval = request.arguments().approval();
    if (reserved.containsKey(approval)) throw refused("Approval already reserved or spent");
    if (reserved.size() >= 4096) throw refused("Approval ledger full; refusing proof reuse");
    String question =
        questionId(request.card().asset(), request.operation(), request.arguments().json());
    List<Line> all = lines.get();
    List<Line> yes = all.stream().filter(l -> approval.equals(l.fields().get("id"))).toList();
    if (yes.size() != 1) throw refused("One unambiguous approval line is required");
    Line said = yes.getFirst();
    Map<String, Object> answer = said.fields();
    Object from = answer.get("from");
    if (!(from instanceof Map<?, ?> person) || !"person".equals(person.get("kind")))
      throw refused("A person must approve");
    String text =
        Objects.toString(answer.get("text"), "")
            .strip()
            .toLowerCase(Locale.ROOT)
            .replaceAll("[.!,]+$", "");
    if (!text.matches(
        "^(yes|y|yep|yeah|ok|okay|sure|confirm|confirmed|approve|approved|go ahead|do it|please"
            + " do|proceed)\\b.*")) throw refused("Approval must say yes");
    boolean valid =
        all.stream()
            .anyMatch(
                line ->
                    question.equals(line.fields().get("id"))
                        && request.requester().value().equals(line.peer())
                        && !line.peer().equals(said.peer())
                        && line.fields().get("key") != null
                        && Objects.equals(line.fields().get("key"), answer.get("key"))
                        && after(answer.get("at"), line.fields().get("at")));
    if (!valid)
      throw refused(
          "Approval must follow this caller's question in the same thread, from another peer");
    reserved.put(approval, request.invocationId());
    return new AssetCalls.Permit() {
      boolean committed;

      public void commit() {
        synchronized (ChatApprovals.this) {
          committed = true;
        }
      }

      public void close() {
        synchronized (ChatApprovals.this) {
          if (!committed) reserved.remove(approval, request.invocationId());
        }
      }
    };
  }

  private static boolean after(Object a, Object b) {
    try {
      return instant(a).isAfter(instant(b));
    } catch (Exception e) {
      return false;
    }
  }

  private static Instant instant(Object value) {
    if (value instanceof Instant i) return i;
    if (value instanceof Number n) {
      var d = new java.math.BigDecimal(n.toString());
      return Instant.ofEpochSecond(
          d.longValue(), d.remainder(java.math.BigDecimal.ONE).movePointRight(9).intValue());
    }
    return Instant.parse(value.toString());
  }

  private static AssetCalls.ConfirmationRequired refused(String why) {
    return new AssetCalls.ConfirmationRequired(why);
  }
}
