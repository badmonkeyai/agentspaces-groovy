/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.models;

import ai.badmonkey.examples.cards.Rows;
import java.util.*;
import org.tribuo.*;
import org.tribuo.impl.ArrayExample;
import org.tribuo.provenance.SimpleDataSourceProvenance;
import org.tribuo.regression.*;
import org.tribuo.regression.rtree.CARTRegressionTrainer;
import org.tribuo.regression.rtree.impurity.MeanSquaredError;

public final class TribuoRegressorModel extends NumericModel {
  private final Model<Regressor> model;
  private final Map<String, String> evaluations;
  private final String target;

  public TribuoRegressorModel(Map<String, ?> config, List<Map<String, String>> rows) {
    super(config);
    target = Rows.text(config, "target", "target");
    if (features().contains(target))
      throw new IllegalArgumentException("Target must not be a feature");
    if (rows.size() < 8)
      throw new IllegalArgumentException("Regression needs at least eight labeled rows");
    var factory = new RegressionFactory();
    var dataset =
        new MutableDataset<Regressor>(
            new SimpleDataSourceProvenance("Catalog supplied regression training split", factory),
            factory);
    List<Map<String, String>> test = new ArrayList<>();
    double trainingSum = 0;
    for (int i = 0; i < rows.size(); i++) {
      var row = rows.get(i);
      double y = Rows.number(Objects.requireNonNull(row.get(target), "Missing target"));
      double[] x = values(row, false);
      if (i % 4 == 0) test.add(row);
      else {
        dataset.add(new ArrayExample<>(new Regressor(target, y), names, x));
        trainingSum += y;
      }
    }
    model =
        new CARTRegressionTrainer(4, 1f, 0f, 1f, false, new MeanSquaredError(), 42L).train(dataset);
    double baseline = trainingSum / dataset.size(), squared = 0, absolute = 0, baselineSquared = 0;
    for (var row : test) {
      double truth = Rows.number(row.get(target)), error = estimate(row, false) - truth;
      squared += error * error;
      absolute += Math.abs(error);
      baselineSquared += (baseline - truth) * (baseline - truth);
    }
    double rmse = Math.sqrt(squared / test.size());
    if (!Double.isFinite(rmse)) throw new IllegalArgumentException("Regression metric overflow");
    evaluations =
        Map.of(
            "trainingRows",
            String.valueOf(dataset.size()),
            "holdoutRows",
            String.valueOf(test.size()),
            "rmse",
            Double.toString(rmse),
            "mae",
            Double.toString(absolute / test.size()),
            "meanBaselineRmse",
            Double.toString(Math.sqrt(baselineSquared / test.size())),
            "split",
            "row index modulo four; input ordering matters",
            "limitation",
            "Small supplied-data holdout; not production validation");
  }

  private double estimate(Map<String, String> row, boolean exact) {
    double result =
        model
            .predict(
                new ArrayExample<>(RegressionFactory.UNKNOWN_REGRESSOR, names, values(row, exact)))
            .getOutput()
            .getValues()[0];
    if (!Double.isFinite(result))
      throw new IllegalArgumentException("Non-finite regression prediction");
    return result;
  }

  public Map<String, String> infer(Map<String, String> row) {
    return Map.of("prediction", Double.toString(estimate(row, true)), "target", target);
  }

  public Map<String, String> evaluations() {
    return evaluations;
  }

  public String task() {
    return "regress";
  }
}
