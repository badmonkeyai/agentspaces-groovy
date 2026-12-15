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

import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;

/**
 * The plugin {@code ai.badmonkey.agentspaces} (srad/agentspaces-gradle.md). This class compiles for Java 17, the
 * oldest JVM Gradle 9 runs on, so it loads on any daemon: it refuses a daemon older than Java 21 with a message
 * that says how to fix it (GP-B-03), then hands over to {@code AgentSpacesPluginSupport}, which needs Java 21.
 */
public class AgentSpacesPlugin implements Plugin<Project> {

    /** The oldest Java feature release the plugin runs on. */
    public static final int MIN_JAVA = 21;

    private static final String SUPPORT = "ai.badmonkey.agentspaces.gradle.AgentSpacesPluginSupport";

    @Override
    @SuppressWarnings("unchecked")
    public void apply(Project project) {
        requireJava(Runtime.version().feature());
        Plugin<Project> support;
        try {
            support = (Plugin<Project>) Class.forName(SUPPORT, true, AgentSpacesPlugin.class.getClassLoader())
                    .getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new GradleException("The AgentSpaces plugin is incomplete: " + SUPPORT + " did not load", e);
        }
        support.apply(project);
    }

    /**
     * Refuses a JVM older than {@link #MIN_JAVA}.
     *
     * @param feature the daemon JVM's feature release
     * @throws GradleException when it is older than 21
     */
    public static void requireJava(int feature) {
        if (feature < MIN_JAVA) {
            throw new GradleException("The AgentSpaces plugin needs the Gradle daemon to run on Java " + MIN_JAVA
                    + " or later, and it runs on Java " + feature + ". Add toolchainVersion=" + MIN_JAVA
                    + " to gradle/gradle-daemon-jvm.properties, or point JAVA_HOME at a JDK " + MIN_JAVA
                    + " or later.");
        }
    }
}
