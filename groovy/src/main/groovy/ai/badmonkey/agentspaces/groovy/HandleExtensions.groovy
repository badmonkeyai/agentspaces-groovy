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
package ai.badmonkey.agentspaces.groovy

import ai.badmonkey.agentspaces.api.space.EntryHandle
import ai.badmonkey.agentspaces.api.space.Subscription
import ai.badmonkey.agentspaces.api.space.TakenEntry
import groovy.transform.CompileStatic

/**
 * {@code handle.renew('10m')}, {@code taken.renew('30s')}, {@code subscription.renew('1h')}: the core's
 * {@code renew(Duration)} with a duration string, a number of milliseconds, or a {@code Duration}.
 *
 * <p>Each renewal extends its lease to at least the given time from now and never shortens it (SPEC
 * section 7.2): the new expiry is the later of the current one and now plus the extension, so renewing for
 * less than the lease has left succeeds and changes nothing. These methods pass the caller's duration
 * through unchanged, so that rule is the core's, the same in every language. A caller that wants an entry
 * gone sooner cancels it, and writes it again for the shorter lease if it should stay; a take is given back
 * early by letting its lease lapse; a subscription ends sooner by {@code close()}.
 */
@CompileStatic
final class HandleExtensions {

    private HandleExtensions() {
    }

    /**
     * Extends a written entry's lease to at least {@code extension} from now; never shortens it. Only the
     * entry's issuer renews it, while it is present and unexpired.
     *
     * @throws ai.badmonkey.agentspaces.api.error.LeaseExpiredException if the entry is gone or lapsed
     * @throws IllegalStateException if the caller is not the entry's issuer
     */
    static void renew(EntryHandle self, Object extension) {
        self.renew(Coercions.duration(extension))
    }

    /** Extends a take's lease to at least {@code extension} from now; never shortens it. */
    static void renew(TakenEntry<?> self, Object extension) {
        self.renew(Coercions.duration(extension))
    }

    /** Extends a subscription's lease to at least {@code extension} from now; never shortens it. */
    static void renew(Subscription self, Object extension) {
        self.renew(Coercions.duration(extension))
    }
}
