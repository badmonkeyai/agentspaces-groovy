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

import ai.badmonkey.agentspaces.agent.content.Holding;
import ai.badmonkey.agentspaces.content.Content;
import ai.badmonkey.agentspaces.pdt.Pdt;
import ai.badmonkey.agentspaces.runtime.FleetContext;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * The wait of {@code keep { holders(n) }} (GP-K-01 to GP-K-03): it completes when {@code n} admitted members other
 * than the build peer hold every root, where a member counts for a root only after it answers one possession
 * challenge for it. Candidates come from the group's {@code Holding} entries; the challenge is the shipped
 * {@link Pdt#challenge(String, ai.badmonkey.agentspaces.common.id.PeerId)}, which picks random nodes of the tree this
 * peer holds and asks the member to send them back within the challenge deadline. A {@code Holding} alone never
 * counts.
 *
 * <p>The wait wakes on a change to the content space and on each challenge's answer, and looks again at least once a
 * second, so a member that joins or leaves is seen. A failed challenge is asked again a second later.
 */
final class Holders {

    private static final long RECHECK_NANOS = TimeUnit.SECONDS.toNanos(1);
    private static final long RETRY_NANOS = TimeUnit.SECONDS.toNanos(1);
    private static final int MAX_REASONS = 3;

    private Holders() {
    }

    /**
     * What the wait saw.
     *
     * @param wanted how many holders the policy wanted
     * @param by     the members that proved every root, in the order they did
     * @param seen   every member that claimed a root, with what it proved or why its last challenge failed
     * @param met    whether {@code by} reached {@code wanted} in time
     */
    record Outcome(int wanted, List<String> by, Map<String, String> seen, boolean met) {
    }

    /**
     * Waits for the holders.
     *
     * @param c       the group's context, with the content swarm and the persistent trees
     * @param roots   the roots the task published
     * @param wanted  how many members other than this peer must hold every root
     * @param timeout how long to wait
     * @return what the wait saw; {@link Outcome#met()} is false on timeout
     * @throws InterruptedException when the task is interrupted
     */
    static Outcome await(FleetContext c, Collection<String> roots, int wanted, Duration timeout) throws InterruptedException {
        Set<String> wantedRoots = new LinkedHashSet<>(roots);
        if (wantedRoots.isEmpty()) {
            return new Outcome(wanted, List.of(), Map.of(), true);
        }
        Content content = c.content().orElseThrow();
        Pdt pdt = c.requiredPdt();
        String self = c.peerId().value();
        Map<String, Set<String>> proven = new LinkedHashMap<>();
        Map<String, Set<String>> failures = new HashMap<>();
        Map<String, Pending> pending = new HashMap<>();
        Map<String, Long> retryAt = new HashMap<>();
        Set<String> claimed = new LinkedHashSet<>();
        List<String> by = new ArrayList<>();
        Semaphore wake = new Semaphore(0);
        long deadline = System.nanoTime() + timeout.toNanos();
        AutoCloseable signal = content.spaces().space().onChangeSignal(wake::release);
        try {
            while (true) {
                long now = System.nanoTime();
                // the answers that came in
                for (Iterator<Map.Entry<String, Pending>> it = pending.entrySet().iterator(); it.hasNext(); ) {
                    Map.Entry<String, Pending> e = it.next();
                    Pending p = e.getValue();
                    if (!p.future.isDone()) {
                        continue;
                    }
                    it.remove();
                    Content.ChallengeResult result = p.future.isCompletedExceptionally() ? null : p.future.getNow(null);
                    if (result != null && result.passed()) {
                        proven.computeIfAbsent(p.peer, k -> new LinkedHashSet<>()).add(p.root);
                    } else {
                        fail(failures, p.peer, result == null ? "the challenge failed" : String.valueOf(result.reason()));
                        retryAt.put(e.getKey(), now + RETRY_NANOS);
                    }
                }
                // the members to count now, and challenges for the roots they claim and have not proved
                Set<String> members = new LinkedHashSet<>(AgentSpacesBuildService.others(c));
                for (String root : wantedRoots) {
                    for (Holding h : content.spaces().holdings(root)) {
                        String peer = h.holder().value();
                        if (!h.complete() || peer.equals(self) || !members.contains(peer)) {
                            continue;
                        }
                        claimed.add(peer);
                        if (proven.getOrDefault(peer, Set.of()).contains(root)) {
                            continue;
                        }
                        String key = peer + "|" + root;
                        if (pending.containsKey(key) || retryAt.getOrDefault(key, now) - now > 0) {
                            continue;
                        }
                        try {
                            CompletableFuture<Content.ChallengeResult> future = pdt.challenge(root, h.holder());
                            future.whenComplete((r, error) -> wake.release());
                            pending.put(key, new Pending(peer, root, future));
                        } catch (RuntimeException refused) {
                            fail(failures, peer, String.valueOf(refused.getMessage()));
                            retryAt.put(key, now + RETRY_NANOS);
                        }
                    }
                }
                for (Map.Entry<String, Set<String>> e : proven.entrySet()) {
                    if (members.contains(e.getKey()) && e.getValue().containsAll(wantedRoots) && !by.contains(e.getKey())) {
                        by.add(e.getKey());
                    }
                }
                by.removeIf(peer -> !members.contains(peer));
                if (by.size() >= wanted) {
                    return new Outcome(wanted, List.copyOf(by), seen(claimed, proven, failures, wantedRoots.size()), true);
                }
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    return new Outcome(wanted, List.copyOf(by), seen(claimed, proven, failures, wantedRoots.size()), false);
                }
                if (wake.tryAcquire(Math.min(remaining, RECHECK_NANOS), TimeUnit.NANOSECONDS)) {
                    wake.drainPermits();
                }
            }
        } finally {
            try {
                signal.close();
            } catch (Exception ignored) {
                // the signal ends with the space in any case
            }
            pending.values().forEach(p -> p.future.cancel(false));
        }
    }

    /** Keeps the first few distinct reasons a member's challenges failed for. */
    private static void fail(Map<String, Set<String>> failures, String peer, String reason) {
        Set<String> reasons = failures.computeIfAbsent(peer, k -> new LinkedHashSet<>());
        if (reasons.size() < MAX_REASONS) {
            reasons.add(reason);
        }
    }

    private static Map<String, String> seen(Set<String> claimed, Map<String, Set<String>> proven,
                                            Map<String, Set<String>> failures, int roots) {
        Map<String, String> out = new TreeMap<>();
        for (String peer : claimed) {
            int n = proven.getOrDefault(peer, Set.of()).size();
            Set<String> reasons = failures.getOrDefault(peer, Set.of());
            out.put(peer, "proved " + n + " of " + roots + " root(s)"
                    + (reasons.isEmpty() ? "" : "; challenges failed: " + String.join("; ", reasons)));
        }
        return out;
    }

    private record Pending(String peer, String root, CompletableFuture<Content.ChallengeResult> future) {
    }
}
