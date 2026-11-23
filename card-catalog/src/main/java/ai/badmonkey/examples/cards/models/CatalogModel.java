/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.models;

import java.util.*;

/** Language-neutral inference service. Classifier retains its original typed records. */
public interface CatalogModel {
  record Input(String requestId, String model, Map<String, String> features) {}

  record Output(
      String requestId, String model, String version, Map<String, String> result, String error) {}

  String name();

  String version();

  List<String> features();

  Map<String, String> evaluations();

  String task();

  default String operation() {
    return "predict";
  }

  default String preprocessing() {
    return "none";
  }

  Map<String, String> infer(Map<String, String> features);

  default Output predict(Input input) {
    if (!name().equals(input.model())) throw new IllegalArgumentException("Wrong model");
    return new Output(input.requestId(), name(), version(), infer(input.features()), null);
  }
}
