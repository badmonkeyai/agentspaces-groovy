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
import javax.inject.Inject;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;

/**
 * How long published content must outlive the build peer (srad/agentspaces-gradle.md §3.5, GP-K-01):
 *
 * <pre>
 * keep { none() }          // complete at once (the default, §6.8 decision 5)
 * keep { holders(1) }      // wait until 1 admitted member other than the build peer holds every root
 * keep { timeout = '2m' }  // how long holders(n) waits; 120 s by default
 * </pre>
 *
 * <p>A wait runs inside the task, so the task's success means the policy held (GP-K-02). {@code store(copies)}
 * arrives with phase 4.
 */
public abstract class KeepPolicy {

    /** The policy that completes at once. */
    public static final String NONE = "none";

    /** The policy that waits for members other than the build peer to hold every root. */
    public static final String HOLDERS = "holders";

    /** How long a wait lasts by default (GP-K-01). */
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(120);

    private final Property<Duration> timeout;

    /**
     * Sets the defaults: {@code none()}, and a 120 s timeout for a policy that waits.
     *
     * @param objects Gradle's object factory
     */
    @Inject
    @SuppressWarnings("this-escape") // Gradle's managed properties exist before the constructor runs
    public KeepPolicy(ObjectFactory objects) {
        // A property of its own rather than a managed one, so the Groovy DSL's timeout = '2m' finds setTimeout(String).
        timeout = objects.property(Duration.class).convention(DEFAULT_TIMEOUT);
        getPolicy().convention(NONE);
        getCopies().convention(0);
    }

    /** @return {@code none} or {@code holders} */
    @Input
    public abstract Property<String> getPolicy();

    /** @return how many holders {@code holders(n)} waits for; 0 for {@code none} */
    @Input
    public abstract Property<Integer> getCopies();

    /** @return how long {@code holders(n)} waits */
    @Input
    public Property<Duration> getTimeout() {
        return timeout;
    }

    /** Completes at once; the content leaves with the build peer unless another member fetched it. */
    public void none() {
        getPolicy().set(NONE);
        getCopies().set(0);
    }

    /**
     * Waits until {@code n} admitted members other than the build peer hold every root the task published, each
     * counted after it answers one possession challenge for each root (GP-K-03).
     *
     * @param n how many holders, at least 1
     */
    public void holders(int n) {
        if (n < 1) {
            throw new InvalidUserDataException("keep { holders(" + n + ") } needs at least one holder; use keep { none() }"
                    + " to wait for no one." + Messages.see(Messages.KEEP));
        }
        getPolicy().set(HOLDERS);
        getCopies().set(n);
    }

    /**
     * Sets the timeout from text such as {@code 30s}, {@code 2m} or an ISO-8601 duration, so the Groovy DSL can write
     * {@code timeout = '2m'}.
     *
     * @param text the duration
     */
    public void setTimeout(String text) {
        timeout(text);
    }

    /**
     * Sets the timeout.
     *
     * @param value the duration
     */
    public void setTimeout(Duration value) {
        timeout.set(value);
    }

    /**
     * Sets the timeout from text such as {@code 30s}, {@code 2m} or an ISO-8601 duration.
     *
     * @param text the duration
     */
    public void timeout(String text) {
        getTimeout().set(Durations.parse(text, "keep.timeout"));
    }
}
