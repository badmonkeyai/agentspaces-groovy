/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.cards;

import ai.badmonkey.agentspaces.api.ad.AssetCard;
import ai.badmonkey.agentspaces.common.id.PeerId;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import java.util.*;

/**
 * SPEC 6.1a conventions, with no new wire entries. JSON schemas remain provider-owned validation.
 */
public final class AssetCalls {
  private AssetCalls() {}

  private static final ObjectMapper JSON =
      new ObjectMapper()
          .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
          .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
          .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
  public static final String QUERY = "aspace:cap/data-query";

  public static boolean readable(AssetCard card) {
    return readable(card.access());
  }

  public static boolean readable(Map<String, String> access) {
    String token = access.containsKey("query") ? access.get("query") : access.get("protocol");
    return QUERY.equals(token)
        && (!access.containsKey("mode") || access.get("mode").contains("read"));
  }

  /** Operation names, rather than a console-specific protocol hint, are the call contract. */
  public static List<String> operations(Map<String, String> access) {
    return Arrays.stream(access.getOrDefault("invoke-ops", "").split(","))
        .map(String::trim)
        .filter(s -> !s.isEmpty())
        .distinct()
        .toList();
  }

  public static boolean invocable(Map<String, String> access) {
    return !operations(access).isEmpty()
        && (!access.containsKey("mode") || access.get("mode").contains("invoke"));
  }

  public static String space(Map<String, String> access, String configured) {
    String value =
        configured != null && !configured.isBlank()
            ? configured
            : access.getOrDefault("space", "data");
    if (value.isBlank() || value.length() > 128 || value.chars().anyMatch(Character::isWhitespace))
      throw new IllegalArgumentException("Choose a valid data space");
    return value;
  }

  public static String effects(Object raw) {
    List<String> flags =
        Arrays.stream(Objects.toString(raw, "").split(",", -1)).map(String::trim).toList();
    if (flags.isEmpty()
        || !Set.of("reads", "writes", "destructive", "open-world").containsAll(flags))
      throw new IllegalArgumentException(
          "Effects must list reads, writes, destructive or open-world");
    return String.join(",", new LinkedHashSet<>(flags));
  }

  public record Arguments(Map<String, Object> values, String json, String approval) {
    public Map<String, String> strings() {
      return flatten(values);
    }
  }

  public static Arguments decode(Map<String, String> access, Map<String, String> raw) {
    Map<String, Object> values = new LinkedHashMap<>();
    if (access.containsKey("input-schema") && raw.containsKey("arguments")) {
      String json = raw.get("arguments");
      if (json == null || json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 262144)
        throw new IllegalArgumentException("arguments exceeds 256 KiB");
      try {
        JsonNode node = JSON.readTree(json);
        if (node == null || !node.isObject())
          throw new IllegalArgumentException("arguments must be a JSON object");
        values = JSON.convertValue(node, Map.class);
      } catch (java.io.IOException e) {
        throw new IllegalArgumentException("Invalid arguments JSON: " + e.getMessage(), e);
      }
      for (var entry : raw.entrySet()) {
        if (Set.of("arguments", "approval").contains(entry.getKey())) continue;
        if (!values.containsKey(entry.getKey())
            || !equivalent(values.get(entry.getKey()), entry.getValue()))
          throw new IllegalArgumentException(
              "Conflicting flat/enveloped argument: " + entry.getKey());
      }
    } else
      for (var entry : raw.entrySet())
        if (!entry.getKey().equals("approval")) values.put(entry.getKey(), entry.getValue());
    return new Arguments(Collections.unmodifiableMap(values), json(values), raw.get("approval"));
  }

  private static boolean equivalent(Object value, String flat) {
    if (value instanceof Map || value instanceof List) {
      try {
        return JSON.valueToTree(value).equals(JSON.readTree(flat));
      } catch (Exception e) {
        return false;
      }
    }
    return Objects.equals(value == null ? "null" : value.toString(), flat);
  }

  public static Map<String, String> encode(AssetCard card, Map<String, ?> values, String approval) {
    Map<String, String> result = new LinkedHashMap<>();
    if (card.access().containsKey("input-schema")) result.put("arguments", json(values));
    else {
      if (values.containsKey("approval"))
        throw new IllegalArgumentException("approval is reserved transport metadata");
      result.putAll(flatten(values));
    }
    if (approval != null && !approval.isBlank()) result.put("approval", approval);
    return result;
  }

  public static String json(Object value) {
    try {
      return JSON.writeValueAsString(value);
    } catch (Exception e) {
      throw new IllegalArgumentException("Arguments must be JSON data", e);
    }
  }

  private static Map<String, String> flatten(Map<String, ?> values) {
    Map<String, String> result = new LinkedHashMap<>();
    values.forEach(
        (key, value) -> {
          if (value == null) throw new IllegalArgumentException("Null scalar parameter: " + key);
          result.put(
              key, value instanceof Map || value instanceof List ? json(value) : value.toString());
        });
    return result;
  }

  public record ApprovalRequest(
      AssetCard card,
      String operation,
      Arguments arguments,
      String invocationId,
      PeerId requester) {}

  public interface Permit extends AutoCloseable {
    void commit();

    void close();
  }

  public interface ApprovalVerifier {
    Permit authorize(ApprovalRequest request);
  }

  public static final class ConfirmationRequired extends IllegalArgumentException {
    public ConfirmationRequired(String message) {
      super(message);
    }
  }

  private static final Permit NONE =
      new Permit() {
        public void commit() {}

        public void close() {}
      };

  public static Permit authorize(
      AssetCard card,
      String operation,
      Arguments arguments,
      String invocationId,
      PeerId requester,
      ApprovalVerifier verifier) {
    String policy = card.access().get("hitl." + operation);
    if (policy == null || policy.isBlank()) return NONE;
    if (arguments.approval() == null || arguments.approval().isBlank())
      throw new ConfirmationRequired(
          "Operation needs " + policy + " confirmation; supply an authenticated approval proof");
    if (verifier == null)
      throw new ConfirmationRequired("No verifier configured for " + policy + " confirmation");
    Permit permit =
        verifier.authorize(
            new ApprovalRequest(card, operation, arguments, invocationId, requester));
    if (permit == null) throw new ConfirmationRequired("Confirmation was not verified");
    return permit;
  }
}
