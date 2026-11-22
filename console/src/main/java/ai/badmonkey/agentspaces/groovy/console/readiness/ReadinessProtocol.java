/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console.readiness;

/** Demo wire records shared by all three notebooks; see examples/readiness/README.md. */
public final class ReadinessProtocol {
    private ReadinessProtocol() {}
    public record Shipment(String id, double utilization, double distanceKm, double slackHours, int late) {}
    public record AssetQuery(String requestId, String asset) {}
    public record AssetResult(String requestId, String asset, String rowsJson) {}
    public record EvaluationResult(String shipmentId, String model, int actual, int predicted, boolean correct, double utilization, double distanceKm, double slackHours) {}
    public record PredictionRequest(String requestId, String model, double utilization, double distanceKm, double slackHours) {}
    public record PredictionResult(String requestId, String model, String version, int late, String label) {}
}
