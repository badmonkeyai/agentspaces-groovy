/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.assets;

import ai.badmonkey.examples.cards.Rows;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Supplier;

public final class DataValidationAsset extends TableAsset {
  private final Map<String, Map<String, ?>> rules;

  public DataValidationAsset(Map<String, ?> config, Supplier<List<Map<String, String>>> input) {
    super(config, input);
    if (!(config.get("rules") instanceof Map<?, ?> raw) || raw.isEmpty())
      throw new IllegalArgumentException("Configure field rules");
    Map<String, Map<String, ?>> checked = new LinkedHashMap<>();
    raw.forEach(
        (k, v) -> {
          if (!(v instanceof Map<?, ?> rule))
            throw new IllegalArgumentException("Rule must be an object");
          Map<String, Object> copy = new LinkedHashMap<>();
          rule.forEach(
              (a, b) -> {
                if (!Set.of("required", "type", "min", "max", "values", "maxLength")
                    .contains(a.toString()))
                  throw new IllegalArgumentException("Unknown validation rule: " + a);
                copy.put(a.toString(), b);
              });
          String type = Rows.text(copy, "type", "string");
          if (!Set.of("string", "number", "date").contains(type))
            throw new IllegalArgumentException("Unknown validation type: " + type);
          if (copy.containsKey("required") && !(copy.get("required") instanceof Boolean))
            throw new IllegalArgumentException("required must be boolean");
          for (String limit : List.of("min", "max"))
            if (copy.containsKey(limit)) {
              if (!type.equals("number"))
                throw new IllegalArgumentException("Numeric bounds require number type");
              Rows.number(copy.get(limit).toString());
            }
          if (copy.containsKey("min")
              && copy.containsKey("max")
              && Rows.number(copy.get("min").toString()) > Rows.number(copy.get("max").toString()))
            throw new IllegalArgumentException("min must not exceed max");
          if (copy.containsKey("values") && !(copy.get("values") instanceof List<?>))
            throw new IllegalArgumentException("values must be a list");
          if (copy.containsKey("maxLength")
              && Integer.parseInt(copy.get("maxLength").toString()) < 0)
            throw new IllegalArgumentException("maxLength must be non-negative");
          checked.put(k.toString(), Map.copyOf(copy));
        });
    rules = Map.copyOf(checked);
  }

  protected String description() {
    return "Required/type/range/date/enum validation; query view=report, valid, or invalid";
  }

  protected Map<String, String> access() {
    return Map.of("parameters", "view");
  }

  protected List<Map<String, String>> execute(Map<String, String> p) {
    Rows.parameters(p, "view");
    String view = p.getOrDefault("view", "report");
    if (!Set.of("report", "valid", "invalid").contains(view))
      throw new IllegalArgumentException("view must be report, valid, or invalid");
    List<Map<String, String>> out = new ArrayList<>();
    for (var row : input.get()) {
      if (row.containsKey("_valid") || row.containsKey("_errors"))
        throw new IllegalArgumentException("Reserved validation columns in input");
      List<String> errors = new ArrayList<>();
      rules.forEach(
          (field, rule) -> {
            String value = row.get(field);
            if (value == null || value.isBlank()) {
              if (Boolean.TRUE.equals(rule.get("required"))) errors.add(field + ": required");
              return;
            }
            try {
              String type = Rows.text(rule, "type", "string");
              if (type.equals("number")) {
                double n = Rows.number(value);
                if (rule.containsKey("min") && n < Rows.number(rule.get("min").toString())
                    || rule.containsKey("max") && n > Rows.number(rule.get("max").toString()))
                  errors.add(field + ": out of range");
              } else if (type.equals("date")) LocalDate.parse(value);
              else if (!type.equals("string"))
                throw new IllegalArgumentException("Unknown type: " + type);
              if (rule.get("values") instanceof List<?> values
                  && !values.stream().map(Object::toString).toList().contains(value))
                errors.add(field + ": not an allowed value");
              if (rule.containsKey("maxLength")
                  && value.length() > Integer.parseInt(rule.get("maxLength").toString()))
                errors.add(field + ": too long");
            } catch (RuntimeException e) {
              errors.add(field + ": invalid " + Rows.text(rule, "type", "string"));
            }
          });
      boolean valid = errors.isEmpty();
      if (view.equals("valid") && !valid || view.equals("invalid") && valid) continue;
      Map<String, String> result = new LinkedHashMap<>(row);
      result.put("_valid", String.valueOf(valid));
      try {
        result.put("_errors", Rows.JSON.writeValueAsString(errors));
      } catch (Exception e) {
        throw new IllegalArgumentException(e);
      }
      out.add(result);
    }
    return out;
  }
}
