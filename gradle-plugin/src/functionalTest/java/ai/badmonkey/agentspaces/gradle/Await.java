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
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Waits on a condition with a deadline, checking it every 50 ms; a test never sleeps a fixed time. */
final class Await {

    private Await() {
    }

    /**
     * Waits until a condition holds.
     *
     * @param timeout   the deadline
     * @param what      what the test waits for, for the failure
     * @param condition the condition
     * @throws AssertionError when the deadline passes first
     */
    static void until(Duration timeout, String what, BooleanSupplier condition) {
        until(timeout, what, condition, () -> null);
    }

    /**
     * Waits until a condition holds, and on a timeout adds what {@code detail} says then to the failure.
     *
     * @param timeout   the deadline
     * @param what      what the test waits for, for the failure
     * @param condition the condition
     * @param detail    the state worth reading when the wait fails, or null
     * @throws AssertionError when the deadline passes first
     */
    static void until(Duration timeout, String what, BooleanSupplier condition, Supplier<String> detail) {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() - deadline > 0) {
                String more = detail.get();
                throw new AssertionError("timed out after " + timeout.toSeconds() + " s waiting for " + what
                        + (more == null ? "" : "\n" + more));
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(50));
        }
    }
}
