/*
 * Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0.
 */
package ai.badmonkey.agentspaces.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.function.LongUnaryOperator;
import org.junit.jupiter.api.Test;

/**
 * The wait before the build peer leaves, on a fake clock that the wait's own parking advances. The root cause it
 * answers: a task's last write waits in the node's outbox for one coalescing window, and a peer that closed inside the
 * window flushed it as it closed its links, so the member dropped it (FileTasksTest's remove, about half the runs).
 */
class OutboundQuietTest {

    private static final long MS = 1_000_000L;

    /** A clock that only parking moves, and a byte counter that is a function of it. */
    private static final class Fake {
        long now;
        final LongUnaryOperator bytesAt;

        Fake(LongUnaryOperator bytesAt) {
            this.bytesAt = bytesAt;
        }

        OutboundQuiet.Outcome await(Duration quiet, Duration max) {
            return OutboundQuiet.await(() -> bytesAt.applyAsLong(now), quiet, max, () -> now, nanos -> now += nanos);
        }
    }

    @Test
    void aWriteStillInTheOutboxIsFlushedBeforeTheQuietPeriodStarts() {
        // the last task's batch leaves at 20 ms, one coalescing window after the wait starts
        Fake fake = new Fake(t -> t < 20 * MS ? 1_000 : 6_000);

        OutboundQuiet.Outcome outcome = fake.await(Duration.ofMillis(250), Duration.ofSeconds(3));

        assertThat(outcome.quiet()).isTrue();
        assertThat(outcome.waited()).isGreaterThanOrEqualTo(Duration.ofMillis(270)).isLessThan(Duration.ofMillis(290));
    }

    @Test
    void linksAlreadyQuietWaitOneQuietPeriod() {
        Fake fake = new Fake(t -> 1_000);

        OutboundQuiet.Outcome outcome = fake.await(Duration.ofMillis(250), Duration.ofSeconds(3));

        assertThat(outcome.quiet()).isTrue();
        assertThat(outcome.waited()).isEqualTo(Duration.ofMillis(250));
    }

    @Test
    void trafficThatNeverStopsEndsTheWaitAtItsBound() {
        // a frame every 100 ms, so 250 ms of quiet never comes
        Fake fake = new Fake(t -> t / (100 * MS));

        OutboundQuiet.Outcome outcome = fake.await(Duration.ofMillis(250), Duration.ofSeconds(3));

        assertThat(outcome.quiet()).isFalse();
        assertThat(outcome.waited()).isGreaterThanOrEqualTo(Duration.ofSeconds(3))
                .isLessThan(Duration.ofMillis(3_020));
    }

    @Test
    void anInterruptedCloseDoesNotWait() {
        Fake fake = new Fake(t -> 1_000);
        Thread.currentThread().interrupt();
        try {
            OutboundQuiet.Outcome outcome = fake.await(Duration.ofMillis(250), Duration.ofSeconds(3));
            assertThat(outcome.quiet()).isFalse();
            assertThat(outcome.waited()).isEqualTo(Duration.ZERO);
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void theQuietPeriodOutlastsTheCoalescingWindow() {
        assertThat(OutboundQuiet.quietFor(20)).isEqualTo(Duration.ofMillis(250));
        assertThat(OutboundQuiet.quietFor(0)).isEqualTo(Duration.ofMillis(250));
        assertThat(OutboundQuiet.quietFor(-1)).isEqualTo(Duration.ofMillis(250));
        assertThat(OutboundQuiet.quietFor(100)).isEqualTo(Duration.ofMillis(400));
        assertThat(OutboundQuiet.maxFor(Duration.ofMillis(250))).isEqualTo(Duration.ofSeconds(3));
        assertThat(OutboundQuiet.maxFor(Duration.ofSeconds(1))).isEqualTo(Duration.ofSeconds(4));
    }
}
