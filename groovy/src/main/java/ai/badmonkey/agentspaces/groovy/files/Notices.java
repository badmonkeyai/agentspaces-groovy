/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.files;

import ai.badmonkey.agentspaces.api.space.EntryHandle;
import ai.badmonkey.agentspaces.api.space.Space;

import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The handles of the notices this process wrote, by space and key. The Space API cancels an entry only through
 * the handle its write returned, so a remove or a re-share can cancel only the notices this process wrote. A
 * handle is kept until its notice's lease ends, so a space that closed leaves at most one lease of handles.
 */
final class Notices {

    private record Held(EntryHandle handle, long until) {
    }

    private static final Map<Space, Map<String, Held>> HELD = Collections.synchronizedMap(new WeakHashMap<>());

    private Notices() {
    }

    /** Keeps the handle of a notice just written and returns the one it replaces, or null. */
    static EntryHandle put(Space space, String key, EntryHandle handle, long now) {
        long until = now + FileShareLimits.NOTICE_LEASE.toMillis();
        synchronized (HELD) {
            purge(now);
            Held previous = HELD.computeIfAbsent(space, s -> new HashMap<>()).put(key, new Held(handle, until));
            return previous == null || previous.until <= now ? null : previous.handle;
        }
    }

    /** Takes the handle of this process's live notice for a key, or null. */
    static EntryHandle take(Space space, String key, long now) {
        synchronized (HELD) {
            purge(now);
            Map<String, Held> keys = HELD.get(space);
            Held held = keys == null ? null : keys.remove(key);
            return held == null || held.until <= now ? null : held.handle;
        }
    }

    private static void purge(long now) {
        Iterator<Map<String, Held>> spaces = HELD.values().iterator();
        while (spaces.hasNext()) {
            Map<String, Held> keys = spaces.next();
            keys.values().removeIf(h -> h.until <= now);
            if (keys.isEmpty()) {
                spaces.remove();
            }
        }
    }
}
