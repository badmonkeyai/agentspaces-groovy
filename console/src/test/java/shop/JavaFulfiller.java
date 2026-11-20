/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package shop;
import ai.badmonkey.agentspaces.agent.annotation.AgentSpec;
import ai.badmonkey.agentspaces.agent.annotation.SpaceTake;
@AgentSpec(name = "java-fulfiller")
public class JavaFulfiller {
    @SpaceTake(space = "orders", lease = "30s")
    public Shipment ship(Order order) {
        return new Shipment(order.orderId(), order.item(), "java");
    }
}
