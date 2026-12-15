/*
 * Copyright 2026 Bad Monkey, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package ai.badmonkey.agentspaces.gradle;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;

/**
 * The wait before the build peer leaves (see {@code AgentSpacesBuildService.close()}): until the peer's links have
 * carried no byte for a quiet period longer than the node's coalescing window, or a bound.
 *
 * <p>Why: the node holds batchable frames (rumors, digests) in a per-member outbox for one coalescing window
 * ({@code agentspaces.coalesce-millis}, 20 ms by default) before it sends them as one {@code BATCH}. A task's last
 * write, such as the {@code PRef} head of a {@code RemoveFiles} swap and its notice cancels, is still in that outbox
 * when Gradle closes the service at once after the task. {@code PeerNode.close()} then flushes the outbox and closes the
 * links in the same instant, and the member receives the batch's bytes but drops the frame unread, so the write
 * never reaches the group. The core has no acknowledgement that a write reached a member, so the wait reads the node's
 * outbound byte counter: an outbox flushes within one window of its first frame, so a quiet period longer than the
 * window means every frame written before the wait went out on a live link, and the member had the quiet period to
 * take it before the link closes. It does not prove the member applied it.
 */
final class OutboundQuiet {

    /** The quiet period at least. */
    static final Duration QUIET_MIN = Duration.ofMillis(250);
    /** The quiet period in coalescing windows, when that is longer. */
    static final int QUIET_WINDOWS = 4;
    /** The longest the wait lasts at least. */
    static final Duration MAX_MIN = Duration.ofSeconds(3);
    /** How often the counter is read. */
    static final Duration STEP = Duration.ofMillis(10);

    private OutboundQuiet() {
    }

    /**
     * How a wait ended.
     *
     * @param quiet  whether the links went quiet; false when the bound ended it
     * @param waited how long it waited
     * @param quietFor the quiet period it asked for
     */
    record Outcome(boolean quiet, Duration waited, Duration quietFor) {
    }

    /**
     * The quiet period for a coalescing window: {@link #QUIET_WINDOWS} windows, and at least {@link #QUIET_MIN}.
     *
     * @param coalesceMillis the node's coalescing window, 0 or less when it sends at once
     * @return the quiet period
     */
    static Duration quietFor(long coalesceMillis) {
        Duration windows = Duration.ofMillis(Math.max(0, coalesceMillis) * QUIET_WINDOWS);
        return windows.compareTo(QUIET_MIN) > 0 ? windows : QUIET_MIN;
    }

    /**
     * The bound for a quiet period: four quiet periods, and at least {@link #MAX_MIN}.
     *
     * @param quiet the quiet period
     * @return the bound
     */
    static Duration maxFor(Duration quiet) {
        Duration four = quiet.multipliedBy(4);
        return four.compareTo(MAX_MIN) > 0 ? four : MAX_MIN;
    }

    /**
     * Waits on the system clock until the counter has not moved for {@code quiet}, or {@code max} has passed.
     *
     * @param sent  the node's outbound byte counter
     * @param quiet the quiet period
     * @param max   the bound
     * @return how it ended
     */
    static Outcome await(LongSupplier sent, Duration quiet, Duration max) {
        return await(sent, quiet, max, System::nanoTime, nanos -> LockSupport.parkNanos(nanos));
    }

    /**
     * Waits until the counter has not moved for {@code quiet}, counted from the wait's start or the counter's last
     * move, or until {@code max} has passed since the start, reading the counter every {@link #STEP}.
     *
     * @param sent  the node's outbound byte counter
     * @param quiet the quiet period
     * @param max   the bound
     * @param clock a monotonic clock in nanoseconds
     * @param park  parks the caller for at most the nanoseconds given
     * @return how it ended
     */
    static Outcome await(LongSupplier sent, Duration quiet, Duration max, LongSupplier clock, LongConsumer park) {
        long quietNanos = quiet.toNanos();
        long maxNanos = max.toNanos();
        long start = clock.getAsLong();
        long seen = sent.getAsLong();
        long since = start;
        while (true) {
            long now = clock.getAsLong();
            long current = sent.getAsLong();
            if (current != seen) {
                seen = current;
                since = now;
            }
            if (now - since >= quietNanos) {
                return new Outcome(true, Duration.ofNanos(now - start), quiet);
            }
            if (now - start >= maxNanos) {
                return new Outcome(false, Duration.ofNanos(now - start), quiet);
            }
            if (Thread.currentThread().isInterrupted()) {
                return new Outcome(false, Duration.ofNanos(now - start), quiet);
            }
            long left = Math.min(quietNanos - (now - since), maxNanos - (now - start));
            park.accept(Math.min(left, TimeUnit.MILLISECONDS.toNanos(STEP.toMillis())));
        }
    }
}
