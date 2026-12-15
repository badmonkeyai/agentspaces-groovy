/*
 * Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0.
 *
 * agentspaces-gradle: a self-contained Gradle build (srad/agentspaces-gradle.md, GP-B-01). It is not part
 * of the agentspaces-groovy Maven reactor and includes no other build; it consumes the published
 * AgentSpaces and agentspaces-groovy artifacts from mavenLocal() or Maven Central.
 */
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenLocal()
        mavenCentral()
    }
}

rootProject.name = "agentspaces-gradle"
