/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console.market;
public final class MarketProtocol {
    private MarketProtocol() {}
    public record Bar(String symbol, int day, double close, long volume) {}
    public record Feature(String symbol, int day, double momentum, double volatility, double volumeRatio, int up) {}
    public record AssetQuery(String requestId, String asset) {}
    public record AssetResult(String requestId, String asset, String rowsJson) {}
    public record PredictionRequest(String requestId, String model, double momentum, double volatility, double volumeRatio) {}
    public record PredictionResult(String requestId, String model, int up, String label) {}
    public record Evaluation(String symbol, int day, int actual, int predicted, boolean correct) {}
}
