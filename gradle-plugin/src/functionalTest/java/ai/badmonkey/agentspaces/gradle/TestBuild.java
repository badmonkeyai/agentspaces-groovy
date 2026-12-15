/*
 * Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0.
 */
package ai.badmonkey.agentspaces.gradle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.gradle.testkit.runner.GradleRunner;

/** A consumer build in a temporary directory, run with the plugin under test on its class path. */
final class TestBuild {

    private final Path dir;

    TestBuild(Path dir) {
        this.dir = dir;
    }

    TestBuild settings(String text) {
        return write("settings.gradle", text);
    }

    TestBuild build(String text) {
        return write("build.gradle", text);
    }

    TestBuild write(String name, String text) {
        try {
            Files.writeString(dir.resolve(name), text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return this;
    }

    GradleRunner runner(String... arguments) {
        List<String> args = new ArrayList<>(List.of(arguments));
        args.add("--stacktrace");
        return GradleRunner.create()
                .withProjectDir(dir.toFile())
                .withPluginClasspath()
                .withArguments(args)
                .forwardOutput();
    }

    /**
     * A runner whose daemon sees the test JVM's environment plus {@code extra}. TestKit's {@code withEnvironment}
     * replaces the whole environment, so this copies it first.
     */
    GradleRunner runner(Map<String, String> extra, String... arguments) {
        Map<String, String> env = new HashMap<>(System.getenv());
        env.keySet().removeIf(k -> k.startsWith("AGENTSPACES_PWS"));
        env.putAll(extra);
        return runner(arguments).withEnvironment(env);
    }

    /** @return the build's directory */
    Path dir() {
        return dir;
    }

    /** @return the text of a file under the build's directory */
    String read(String name) {
        try {
            return Files.readString(dir.resolve(name));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A Groovy DSL connection block for the fixture's group, through its loopback beacon. */
    static String connection(GroupFixture group, String extra) {
        return """
                agentspaces {
                    connections {
                        team {
                            beacon = '%s'
                            join = '%s'
                            profile = 'dev-local'
                            spaces = ['%s']
                            joinTimeout '30s'
                %s
                        }
                    }
                }
                """.formatted(group.beaconUrl(), group.groupId(), GroupFixture.GROUP, extra);
    }
}
