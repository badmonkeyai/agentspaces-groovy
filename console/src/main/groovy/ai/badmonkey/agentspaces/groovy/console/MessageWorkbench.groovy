/*
 * Copyright 2026 Bad Monkey, Inc.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may obtain a copy at https://www.apache.org/licenses/LICENSE-2.0
 */
package ai.badmonkey.agentspaces.groovy.console


import ai.badmonkey.agentspaces.api.space.Lease
import ai.badmonkey.agentspaces.groovy.Coercions
import java.time.Instant

/** Drafts are inert; submit performs exactly one leased write and never retries. */
class MessageWorkbench {
    final SessionKernel kernel
    final ObservationAdapter observations
    MessageWorkbench(SessionKernel kernel, ObservationAdapter observations) { this.kernel=kernel; this.observations=observations }
    Map draft(String group, String space, String type, String payload, String lease = '60s', String tagsJson = '{}') {
        if (kernel.runtime == null) throw new IllegalStateException('Start Session first')
        def target = kernel.runtime.context(group).group().space(space)
        def value = kernel.schemas.decode(type, payload)
        def duration = Coercions.duration(lease)
        if (duration.zero || duration.negative) throw new IllegalArgumentException('Write lease must be positive')
        if (tagsJson.getBytes('UTF-8').length > 65536) throw new IllegalArgumentException('Tags exceed 64 KiB')
        Map tags = WorkspaceStore.JSON.readValue(tagsJson, Map)
        if (!tags.every { k,v -> k instanceof String && v instanceof String }) throw new IllegalArgumentException('Tags must map strings to strings')
        [operationId:UUID.randomUUID().toString(), group:group, space:space, type:type, payload:payload,
         lease:lease, tags:tags, value:value, target:target, duration:duration, generation:kernel.generation]
    }
    Map submit(Map draft) {
        if (kernel.closed || kernel.runtime == null) throw new IllegalStateException('Session is stopped')
        if (draft.generation != kernel.generation) throw new IllegalStateException('Draft belongs to an old context; create it again')
        synchronized (draft) {
            if (draft.submitted) throw new IllegalStateException('Draft already submitted; Replay creates a new draft')
            draft.submitted = true
        }
        Map event = [operationId:draft.operationId, group:draft.group, space:draft.space, type:draft.type]
        try {
            def handle = draft.target.write(draft.value, Lease.of(draft.duration), draft.tags)
            event.kind = 'LOCAL_ACCEPTED'
            event.entryId = handle.entryId().toString()
            observations.record(event)
        } catch (Throwable e) {
            event.kind = 'OUTCOME_UNCERTAIN'
            observations.record(event)
            throw e
        }
    }
}
