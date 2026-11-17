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
package ai.badmonkey.agentspaces.groovy.concurrent

import ai.badmonkey.agentspaces.api.space.Subscription
import ai.badmonkey.agentspaces.groovy.Coercions
import groovy.concurrent.AsyncChannel
import groovy.concurrent.Awaitable
import groovy.transform.CompileStatic
import org.apache.groovy.runtime.async.AsyncSupport

import java.time.Duration
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * An {@code AsyncChannel} fed by one space subscription (SRAD section 3.6,
 * GR-C-05, GR-Q-REL-03): closing either side closes both, and the channel
 * closes itself when the subscription's lease would lapse unless
 * {@link #renew} extends it (never shorter, as the subscription's own lease). Groovy marks {@code groovy.concurrent}
 * incubating; this artifact is where that dependency lives.
 */
@CompileStatic
final class SubscribedChannel<T> implements AsyncChannel<T> {

    private final AsyncChannel<T> inner
    private volatile Subscription subscription
    private volatile ScheduledFuture<?> expiry
    /** When the scheduled close fires, in nanoTime; a renewal only ever moves it later. */
    private long closesAt

    SubscribedChannel(int buffer) {
        this.inner = buffer > 0 ? AsyncChannel.<T> create(buffer) : AsyncChannel.<T> create()
    }

    /** Attaches the subscription that feeds this channel and schedules the close at its lease. */
    void attach(Subscription subscription, Duration lease) {
        this.subscription = subscription
        schedule(lease)
    }

    /**
     * Moves the close to {@code lease} from now when that is later than the close already scheduled. The
     * subscription's own renewal never shortens its lease (SPEC section 7.2), so a channel that closed
     * sooner would stop delivering while its subscription still ran.
     */
    private synchronized void schedule(Duration lease) {
        long at = System.nanoTime() + lease.toNanos()
        ScheduledFuture<?> previous = expiry
        if (previous != null) {
            if (at - closesAt <= 0) {
                return
            }
            previous.cancel(false)
        }
        closesAt = at
        expiry = AsyncSupport.scheduler.schedule({ -> close() } as Runnable, lease.toMillis(), TimeUnit.MILLISECONDS)
    }

    /**
     * Extends the subscription's lease and the channel's life with it, to at least {@code extension} from
     * now. Like every renewal it never shortens either; {@link #close()} ends both sooner.
     */
    void renew(Object extension) {
        Duration more = Coercions.duration(extension)
        subscription?.renew(more)
        schedule(more)
    }

    /** Delivers one event from the subscription's listener; blocks the listener when the buffer is full. */
    void deliver(T event) {
        if (inner.isClosed()) {
            return
        }
        try {
            AsyncSupport.await(inner.send(event))
        } catch (groovy.concurrent.ChannelClosedException ignored) {
            // closed between the check and the send
        }
    }

    @Override
    boolean close() {
        Subscription s = subscription
        subscription = null
        if (s != null) {
            s.close()
        }
        ScheduledFuture<?> e = expiry
        if (e != null) {
            e.cancel(false)
        }
        inner.close()
    }

    @Override
    int getCapacity() { inner.capacity }

    @Override
    int getBufferedSize() { inner.bufferedSize }

    @Override
    boolean isClosed() { inner.closed }

    @Override
    Awaitable<Void> send(T value) { inner.send(value) }

    @Override
    Awaitable<T> receive() { inner.receive() }

    @Override
    Iterator<T> iterator() { inner.iterator() }
}
