# The fleet DSL

Written for: Groovy developers who build with agentspaces-groovy.

Every keyword is the camel-case name of a starter property under
`agentspaces.*`; a block is a nested group; a repeated keyword appends to a
list; a boolean keyword with no argument means true. Two aliases, and no other
sugar: a millis property takes a duration string under its name without the
suffix (`tick '250ms'` for `tickMillis`), and the singular of a list property
adds one element (`group('research') { }`, `space 'tasks'`). The DSL emits the
kebab-case tree the runtime's loader binds, so an unknown keyword fails naming
the level, the nearest keywords, and the known ones, and the DSL cannot drift
from the starter (a reflective test walks every property). Script variables
and methods resolve inside a block; a local named like a keyword shadows it,
as Groovy scoping has it. `Fleet.start(Path)`, `Fleet.start(String yaml)`, and
`Fleet.start(Map)` take the other forms.

Every form takes a second, optional block over the runtime's own options,
which delegates to `FleetRuntime.Builder`: `participant` (a `FleetParticipant`
started after the node ticks and stopped on close), `clock`, `scheduler`,
`embedder`, `schemaRegistry`, and `identity`. In a script, `fleet({ }) { }`
is the same pair.

```groovy
def runtime = Fleet.start({
    bind '127.0.0.1:7591'
    group('research') { seeds '127.0.0.1:7590'; space 'tasks' }
}) {
    participant modelServer                 // FleetRuntime.Builder.participant
    clock InstantSource.system()            // FleetRuntime.Builder.clock
}
```

The runtime builds the peer from the Spring Boot starter's own build methods
with no Spring context, so three starter features have no hook in the DSL.
`capabilities { orderedLog() }` is a keyword the starter refuses
(`ordered-log=true`), because the ordered log runs over a fixed member set
the starter cannot infer; the hand-wired form is `OrderedTakes.over(...)` and
`group.ordered(name, ordered)`, as `AnnotationPassthroughTest.wireOrdered`
shows. `console { enabled }` and `a2a { enabled }` are keywords `Fleet.start`
refuses, naming the starter: the runtime does not serve the fleet console or
the A2A gateway, the starter's auto-configurations do. `BeaconLocator` instances can be supplied through the runtime options block with
`locator(instance)`. The runtime composes global and per-group `bootstrap` blocks
through the shared bootstrap library; `bootstrapChainFactory(factory)` overrides
property composition, and `dnsResolver(resolver)` replaces its DNS resolver. `capabilities { gossipLearn() }` gives the same learner the
starter builds, pure averaging with no metrics space.

The replication settings are two map-valued blocks, the starter's strict
`agentspaces.gossip.*` and `agentspaces.space.*` (srad/replication-by-entry.md
appendix D). A key may be written camel-case or quoted kebab-case. Most fleets
leave both out:

```groovy
gossip { audit true; auditSessions 4; auditBudget 1048576; probeHashStreams 32 }
space { horizon 'per-entry'; renewShorteningLog true }
```

- `gossip.audit` (on by default) advertises `wire.ae=2`. Toward a member that
  advertises it too, a space is compared by its fingerprinted trie and only
  the entries that differ are fetched (SPEC annex I.6). `auditBudget` is in
  bytes, from 4096 to 4194304.
- `space.horizon 'per-entry'` (the default) advertises `wire.horizon=1`. Once
  every member of a space's view advertises it, a withdrawn entry is forgotten
  by its own lease (SPEC section 7.3). `'legacy'` keeps 2 x maxLease. Set it
  on a peer that renews for an identity another peer renews at the same time.
- `space.renewShorteningLog` logs the first renewal that asks for less than its
  lease has left. Such a renewal changes nothing, since a renewal never
  shortens a lease.
- An unknown key in either block refuses at start, naming the keys the block
  takes.


## Bootstrap through a beacon

The runtime includes the framework-free bootstrap chain. Global `bootstrap` settings
supply defaults; a group's settings override them. DSL keywords mirror
`BootstrapSettings`, including URL, file, DNS, Kubernetes, ordering, deadlines,
signer pinning, and refresh policy. YAML uses the same kebab-case keys as the
Java and Micronaut bootstrap adapters.

```groovy
Fleet.start {
    security { profile 'dev-local' }
    transport { tls { enabled false } }
    group('workspace') {
        join 'aspace://REPLACE_WITH_TRUSTED_GROUP_ID'
        bootstrap {
            url 'http://127.0.0.1:7780/.well-known/agentspaces/beacon.json'
            urlAllowPlain()
            urlAllowPrivate()
        }
        space 'tasks'
    }
}
```

The two URL permissions enable a local PWS beacon. Production configurations use
HTTPS and explicitly authorize private targets when necessary. Documents require
valid signatures by default; `beaconPeer` optionally pins the publisher. The core
retains the locator and re-resolves during recovery when the peer loses contact.
Keep the beacon URL reachable when moving a P2P listener. Existing seed-only
configurations keep their normal bootstrap behavior.
