# AgentSpaces Gradle plugin

Written for: Gradle build authors who want a build to take part in an AgentSpaces group.

The plugin `ai.badmonkey.agentspaces` lets a Gradle build join an AgentSpaces group through a beacon and work
with the group's spaces. The design is `docs/systems-engineering/srad/agentspaces-gradle.md` in the AgentSpaces
workspace.

**Status: phase 3, files.** A build can declare connections, join a group through a signed beacon, seeds or the
personal workspace (PWS) on this machine, carry an invite and a kept identity, print what it sees with
`agentspacesStatus`, share, fetch and remove files with `ShareFiles`, `FetchFiles` and `RemoveFiles`, and find a
receipt of each run under `build/agentspaces/receipts/`. Artifact and entry tasks come in later phases.

## Use

```groovy
plugins {
    id 'ai.badmonkey.agentspaces' version '0.8.0'
}

agentspaces {
    connections {
        team {
            beacon = 'https://beacon.example.com/.well-known/agentspaces/beacon.json'
            join = 'aspace://zB7k...'      // required with a beacon that is not on loopback
            spaces = ['builds']
            joinTimeout '60s'
        }
    }
}
```

Join the PWS on this machine instead:

```groovy
agentspaces {
    connections {
        home {
            pws()                          // reads ~/.agentspaces/pws.json when a task runs
            spaces = ['harness-notes']
        }
    }
}
```

An invite group, with an identity the build keeps:

```groovy
agentspaces {
    connections {
        team {
            beacon = 'https://beacon.example.com/.well-known/agentspaces/beacon.json'
            join = 'aspace://zB7k...'
            inviteEnv = 'AGENTSPACES_INVITE'   // the variable's name; its value is read when the peer starts
            keystore = file("${System.getProperty('user.home')}/.agentspaces/keys/ci")
        }
    }
}
```

An invite key alone also names a group. The key's social beacon tells the build where to dial:

```groovy
agentspaces {
    connections {
        friends {
            inviteEnv = 'AGENTSPACES_INVITE'   // an aspace-inv1 key
            spaces = ['builds']
            keystore = file("${System.getProperty('user.home')}/.agentspaces/keys/ci")
        }
    }
}
```

```sh
./gradlew agentspacesStatus
```

Each connection gets one build peer per build, shared by every task that uses it. The peer starts when the first
such task runs and leaves when the build ends. Configuring the build opens no socket.

Rules a connection keeps:

- it names its group with exactly one of `join` (an `aspace://` id), `founding` (a founding text) and `pws()`, or
  with an `aspace-inv1` invite key;
- it has a `beacon` or `seeds` to dial, unless it uses `pws()` or an invite key, which set neither;
- a beacon uses `https://`, except on loopback, where `http://` is accepted;
- a beacon that is not on loopback needs `join`, so a substituted beacon cannot move the build into another group;
- `profile` is the starter's security profile, `mtls` by default and `dev-local` with `pws()`; `dev-local` on a
  connection that dials off loopback logs a warning on every run;
- `pws()` reads `AGENTSPACES_PWS` (a URL, `off`, or the path of `pws.json` or its directory), else
  `~/.agentspaces/pws.json`, and checks that the file is yours alone, that the beacon is signed by its `peer`, that
  the beacon's `home` group has its `home` id, and that plain HTTP goes only to loopback. `AGENTSPACES_PWS_GROUP`
  picks a group other than `home`;
- `inviteEnv` and `inviteProperty` name an environment variable or a Gradle property that holds an `aspace-inv1`
  invite key or a join credential; the value never enters the build file, the configuration cache, a log or a
  receipt;
- the plugin passes a join credential to the group as it is. It redeems an invite key with
  `agentspaces-bootstrap-social`, which gives the group's id, a credential for the build peer and the group's
  content key, so the build reads the group's sealed content. The content key stays out of the configuration
  cache, the logs and the receipts too;
- an invite key carries its delegation, or the plugin reads the delegation pinned in the keystore, or asks the key's
  social beacon for it; the plugin dials that social beacon too when the connection has no `beacon`. The plugin
  reaches a social beacon over plain HTTP only on loopback;
- with a `keystore`, the plugin pins the invite's delegation at `<keystore>/invites/<code>.delegation`, so later
  builds present the same credential after the key's window ends;
- with an invite key, `join` pins the group: the plugin stops the build when the invite admits to another group,
  and names both ids. An invite key with `founding` or `seeds` also stops the build;
- `keystore` keeps the build peer's PeerId across builds; a keystore inside the project directory fails unless
  `allowKeystoreInProject = true`;
- the build peer dials only, unless `listen` gives it an address to listen on;
- `joinTimeout` bounds how long a task waits for the group (60 s by default);
- `optional = true` makes its tasks skip with a warning when the group cannot be reached, for example under
  `--offline`.

## Files

The file tasks use the group's `file-share` map, the same map the Groovy console, the desktop and spacewalk read.

```groovy
import ai.badmonkey.agentspaces.gradle.*

tasks.register('shareReports', ShareFiles) {
    connection = 'team'
    space = 'builds'
    from(layout.buildDirectory.dir('reports/tests/test'))
    prefix = "reports/${project.name}/${version}"   // keys: builds/reports/app/1.4.0/...
    keep { holders(1) }                            // wait until another member holds every file
}

tasks.register('fetchFixtures', FetchFiles) {
    connection = 'team'
    space = 'builds'
    include 'fixtures/**'
    destination = layout.buildDirectory.dir('fixtures')
}

tasks.register('removeOldReports', RemoveFiles) {
    connection = 'team'
    space = 'builds'
    prefix = 'reports/app/1.3.0'
}
```

- `ShareFiles` keys a file by its path relative to the project, or by `<prefix>/<path relative to the collection's
  root>`. It refuses a symbolic link, a file outside the project and a file above 64 MiB. A run with nothing changed
  changes nothing in the group.
- `keep { none() }` is the default: the task completes at once, and the build's end prints the roots no other
  member held when the build peer left. `keep { holders(n) }` waits, up to `keep { timeout = '2m' }` (120 s by
  default), until `n` other members prove they hold every file. A member proves it by answering a possession
  challenge, which today only members at PDT level 2, such as content store peers, can answer.
- `FetchFiles` writes each file through a temporary file and an atomic move, and leaves a file that already holds
  the shared bytes as it is, so the tasks that read the destination stay up to date. It refuses a key that would
  land outside the destination, with a warning that names the member that wrote it. A size past 64 MiB, a size
  unlike the entry's, and `maxBytes` (1 GiB by default) fail the task. `sync = true` deletes the files the task
  wrote earlier whose keys are gone from the map, and no other file.
- `RemoveFiles` removes the keys under `prefix` that `include` selects (every key by default).

## Requirements

- Gradle 9.0 or later, with the daemon on Java 21 or later. On an older daemon the plugin stops with a message that
  names `gradle/gradle-daemon-jvm.properties`.

## Build

This directory is a self-contained Gradle build. It uses the published AgentSpaces and `agentspaces-groovy`
artifacts (from `mavenLocal()` while 0.8.0 is unreleased) and nothing else from the surrounding Maven build.

```sh
./gradlew check     # unit tests and TestKit functional tests
```

The functional tests start a seed peer and a beacon server in the test JVM and run real Gradle builds that join
them over loopback.

## Licence

Apache License 2.0. See `LICENSE`.
