/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.models;

import ai.badmonkey.examples.cards.Rows;
import java.util.*;
import org.tribuo.*;
import org.tribuo.classification.*;
import org.tribuo.classification.dtree.*;
import org.tribuo.classification.dtree.impurity.GiniIndex;
import org.tribuo.impl.ArrayExample;
import org.tribuo.provenance.SimpleDataSourceProvenance;

/**
 * Explicitly fitted CART classifier; deterministic every-fourth-row holdout, no remote model
 * loading.
 */
public final class TribuoClassifierModel implements CatalogModel {
  public record PredictionRequest(String requestId, String model, Map<String, String> features) {}

  public record PredictionResult(
      String requestId, String model, String version, String label, String error) {}

  private final Model<Label> model;
  public final String name, version;
  private final String[] features;
  public final List<String> featureNames;
  public final Map<String, String> evaluations;

  public TribuoClassifierModel(Map<String, ?> config, List<Map<String, String>> rows) {
    name = Rows.text(config, "name", "classifier");
    version = Rows.text(config, "version", "1");
    Object fields = config.get("features");
    if (!(fields instanceof List<?> list) || list.isEmpty() || list.size() > 32)
      throw new IllegalArgumentException("features must contain 1–32 column names");
    features = list.stream().map(Object::toString).toArray(String[]::new);
    featureNames = List.of(features);
    if (new HashSet<>(List.of(features)).size() != features.length)
      throw new IllegalArgumentException("Duplicate features");
    String target = Rows.text(config, "label", "label");
    if (List.of(features).contains(target))
      throw new IllegalArgumentException("Label must not be an input feature");
    if (rows.size() < 8)
      throw new IllegalArgumentException("At least eight labeled rows are required");
    var factory = new LabelFactory();
    var dataset =
        new MutableDataset<Label>(
            new SimpleDataSourceProvenance("Catalog synthetic training split", factory), factory);
    List<Map<String, String>> holdout = new ArrayList<>();
    Set<String> classes = new HashSet<>();
    for (int i = 0; i < rows.size(); i++) {
      var row = rows.get(i);
      String label = Objects.requireNonNull(row.get(target), "Missing label");
      double[] values = values(row);
      if (i % 4 == 0) holdout.add(row);
      else {
        classes.add(label);
        dataset.add(new ArrayExample<>(new Label(label), features, values));
      }
    }
    if (classes.size() < 2)
      throw new IllegalArgumentException("Training split needs at least two classes");
    model =
        new CARTClassificationTrainer(4, 1f, 0f, 1f, false, new GiniIndex(), 42L).train(dataset);
    long correct = holdout.stream().filter(r -> label(r).equals(r.get(target))).count();
    evaluations =
        Map.of(
            "trainingRows",
            String.valueOf(dataset.size()),
            "holdoutRows",
            String.valueOf(holdout.size()),
            "accuracy",
            Double.toString(correct / (double) holdout.size()),
            "split",
            "input row index modulo four; source order matters",
            "limitation",
            "Small supplied dataset; not production validation");
  }

  private double[] values(Map<String, String> row) {
    double[] result = new double[features.length];
    for (int i = 0; i < features.length; i++)
      result[i] =
          Rows.number(
              Objects.requireNonNull(row.get(features[i]), "Missing feature " + features[i]));
    return result;
  }

  private String label(Map<String, String> row) {
    return model
        .predict(new ArrayExample<>(LabelFactory.UNKNOWN_LABEL, features, values(row)))
        .getOutput()
        .getLabel();
  }

  public PredictionResult predict(PredictionRequest request) {
    if (!name.equals(request.model())) throw new IllegalArgumentException("Wrong model");
    if (request.features() == null) throw new IllegalArgumentException("features required");
    if (!request.features().keySet().equals(Set.of(features)))
      throw new IllegalArgumentException("Expected exact feature set " + Arrays.toString(features));
    return new PredictionResult(
        request.requestId(), name, version, label(request.features()), null);
  }

  public String name() {
    return name;
  }

  public String version() {
    return version;
  }

  public List<String> features() {
    return featureNames;
  }

  public Map<String, String> evaluations() {
    return evaluations;
  }

  public String task() {
    return "classify";
  }

  public Map<String, String> infer(Map<String, String> values) {
    return Map.of("label", predict(new PredictionRequest("tool", name, values)).label());
  }
}
