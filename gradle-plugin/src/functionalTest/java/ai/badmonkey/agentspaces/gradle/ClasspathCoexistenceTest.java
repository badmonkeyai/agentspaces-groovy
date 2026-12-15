/*
 * Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0.
 */
package ai.badmonkey.agentspaces.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * GP-B-07: the plugin's dependencies (Jackson, Netty, BouncyCastle, the runtime) share one build class loader with
 * the Spring Boot 4.2 and Grails 9 Gradle plugins, and the build still joins the group.
 */
class ClasspathCoexistenceTest {

    private static GroupFixture group;

    @TempDir
    Path dir;

    @BeforeAll
    static void startGroup() throws Exception {
        group = GroupFixture.start();
    }

    @AfterAll
    static void stopGroup() {
        group.close();
    }

    @Test
    void joinsBesideSpringBootAndGrails() {
        new TestBuild(dir)
                .settings("""
                        pluginManagement {
                            repositories {
                                mavenLocal()
                                mavenCentral()
                                gradlePluginPortal()
                            }
                        }
                        rootProject.name = 'coexist'
                        """)
                .write("gradle.properties", "grailsVersion=9.0.0-M1\n")
                .build("""
                        plugins {
                            id 'java'
                            id 'org.springframework.boot' version '4.2.0'
                            id 'org.apache.grails.gradle.grails-plugin' version '9.0.0-M1'
                            id 'ai.badmonkey.agentspaces'
                        }
                        repositories { mavenLocal(); mavenCentral() }
                        """ + TestBuild.connection(group, ""));

        BuildResult result = new TestBuild(dir).runner("agentspacesStatus").build();

        assertThat(result.getOutput())
                .contains("Connection 'team': joined group 'team'")
                .contains(group.seedPeerId());
    }
}
