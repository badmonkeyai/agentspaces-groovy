/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.models;

import ai.badmonkey.examples.cards.Rows;
import java.util.*;
import org.tribuo.*;
import org.tribuo.anomaly.*;
import org.tribuo.anomaly.libsvm.*;
import org.tribuo.common.libsvm.*;
import org.tribuo.impl.ArrayExample;
import org.tribuo.provenance.SimpleDataSourceProvenance;

/** One-class SVM fitted to expected observations; scaling is fitted only on training rows. */
public final class TribuoAnomalyModel extends NumericModel {
  private final Model<Event> model;
  private final double[] means, scales;
  private final Map<String, String> evaluations;

  public TribuoAnomalyModel(Map<String, ?> config, List<Map<String, String>> rows) {
    super(config);
    if (rows.size() < 8)
      throw new IllegalArgumentException(
          "Anomaly model needs at least eight expected observations");
    double nu = Rows.number(Rows.text(config, "nu", "0.1"));
    if (nu <= 0 || nu >= 1) throw new IllegalArgumentException("nu must be between zero and one");
    List<double[]> train = new ArrayList<>(), test = new ArrayList<>();
    for (int i = 0; i < rows.size(); i++)
      (i % 4 == 0 ? test : train).add(values(rows.get(i), false));
    means = new double[names.length];
    scales = new double[names.length];
    for (int j = 0; j < names.length; j++) {
      final int col = j;
      means[j] = train.stream().mapToDouble(x -> x[col]).average().orElseThrow();
      double variance =
          train.stream()
              .mapToDouble(x -> (x[col] - means[col]) * (x[col] - means[col]))
              .average()
              .orElseThrow();
      scales[j] = variance == 0 ? 1 : Math.sqrt(variance);
      if (!Double.isFinite(means[j]) || !Double.isFinite(scales[j]))
        throw new IllegalArgumentException("Scaling overflow");
    }
    var factory = new AnomalyFactory();
    var dataset =
        new MutableDataset<Event>(
            new SimpleDataSourceProvenance(
                "Catalog expected observations, training-only scaling", factory),
            factory);
    for (var row : train)
      dataset.add(new ArrayExample<>(AnomalyFactory.EXPECTED_EVENT, names, scale(row)));
    var parameters =
        new SVMParameters<Event>(
            new SVMAnomalyType(SVMAnomalyType.SVMMode.ONE_CLASS), KernelType.RBF);
    parameters.setNu(nu);
    parameters.setGamma(1d / names.length);
    parameters.setCacheSize(32);
    model = new LibSVMAnomalyTrainer(parameters, 42L).train(dataset);
    long flagged =
        test.stream().filter(row -> event(row).getType() == Event.EventType.ANOMALOUS).count();
    evaluations =
        Map.of(
            "trainingRows",
            String.valueOf(train.size()),
            "holdoutRows",
            String.valueOf(test.size()),
            "normalHoldoutFlagRate",
            Double.toString(flagged / (double) test.size()),
            "nu",
            Double.toString(nu),
            "scaling",
            "training mean/std; constant feature scale=1",
            "split",
            "row index modulo four",
            "limitation",
            "All supplied rows are treated as expected; no anomaly recall or accuracy claim");
  }

  private double[] scale(double[] raw) {
    double[] result = raw.clone();
    for (int i = 0; i < result.length; i++) {
      result[i] = (result[i] - means[i]) / scales[i];
      if (!Double.isFinite(result[i]))
        throw new IllegalArgumentException("Feature scaling overflow");
    }
    return result;
  }

  private Event event(double[] row) {
    return model
        .predict(new ArrayExample<>(AnomalyFactory.UNKNOWN_EVENT, names, scale(row)))
        .getOutput();
  }

  public Map<String, String> infer(Map<String, String> row) {
    var event = event(values(row, true));
    if (!Double.isFinite(event.getScore()))
      throw new IllegalArgumentException("Non-finite anomaly score");
    return Map.of(
        "label",
        event.getType().toString(),
        "score",
        Double.toString(event.getScore()),
        "anomalous",
        String.valueOf(event.getType() == Event.EventType.ANOMALOUS),
        "scoreMeaning",
        "SVM decision value; negative is anomalous, not a probability");
  }

  public Map<String, String> evaluations() {
    return evaluations;
  }

  public String task() {
    return "anomaly-detection";
  }

  public String operation() {
    return "score";
  }

  public String preprocessing() {
    return "training mean/std";
  }
}
