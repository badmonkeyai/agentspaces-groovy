/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console.agents;

public final class AgentProtocols {
  private AgentProtocols() {}

  public record PromptTask(String requestId, String agent, String question) {}

  public record PromptAnswer(
      String requestId, String agent, String answer, String model, String error) {}

  public record FlowInput(String requestId, int value) {}

  public record FlowOutput(String requestId, int value) {}

  public record Batch(
      String requestId, String job, String sourceHash, int offset, int pageSize, double total) {}

  public record Checkpoint(
      String requestId,
      String job,
      String sourceHash,
      int offset,
      int nextOffset,
      int count,
      double total) {}
}
