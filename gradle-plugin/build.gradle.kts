/*
 * Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0.
 *
 * The AgentSpaces Gradle plugin (srad/agentspaces-gradle.md). Java only: Gradle runs build logic on its
 * bundled Groovy 4, so the plugin carries no Groovy and keeps Groovy 6 off its class path (GP-B-02).
 */
plugins {
    `java-gradle-plugin`
}

val agentspacesVersion = providers.gradleProperty("agentspacesVersion").get()
val junitVersion = providers.gradleProperty("junitVersion").get()
val assertjVersion = providers.gradleProperty("assertjVersion").get()

// The plugin's entry class compiles for Java 17, the oldest JVM Gradle 9 runs on, so it can load on any daemon
// and refuse one older than 21 with a message (GP-B-03) before the Java 21 classes load.
val entry: SourceSet = sourceSets.create("entry")

java {
    withSourcesJar()
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = 21
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-serial,-options,-classfile", "-Werror"))
}
tasks.named<JavaCompile>(entry.compileJavaTaskName) {
    options.release = 17
}

dependencies {
    "entryCompileOnly"(gradleApi())

    implementation("ai.badmonkey.agentspaces:agentspaces-runtime:$agentspacesVersion")
    // The Groovy library's file API is Java (§3.8); Groovy 6 itself never reaches the plugin (GP-B-02, GP-B-09).
    implementation("ai.badmonkey.agentspaces:agentspaces-groovy:$agentspacesVersion") {
        exclude(group = "org.apache.groovy")
    }
    // Invite keys: parsing, the group secret's derivations, the delegated credential and the social locator
    // (AS-030). The plugin keeps no copy of the aspace-inv1 derivation (GP-J-05).
    implementation("ai.badmonkey.agentspaces:agentspaces-bootstrap-social:$agentspacesVersion")

    testImplementation(entry.output)
    testImplementation("org.assertj:assertj-core:$assertjVersion")
}

tasks.jar {
    from(entry.output)
}
tasks.named<Jar>("sourcesJar") {
    from(entry.allSource)
}

testing {
    suites {
        val test = named<JvmTestSuite>("test") {
            useJUnitJupiter(junitVersion)
            dependencies {
                implementation(platform("org.junit:junit-bom:$junitVersion"))
                implementation(gradleApi())
            }
        }
        register<JvmTestSuite>("functionalTest") {
            useJUnitJupiter(junitVersion)
            dependencies {
                implementation(platform("org.junit:junit-bom:$junitVersion"))
                implementation(project())
                implementation(gradleTestKit())
                implementation("org.assertj:assertj-core:$assertjVersion")
                implementation("ai.badmonkey.agentspaces:agentspaces-runtime:$agentspacesVersion")
                implementation("ai.badmonkey.agentspaces:agentspaces-beacon:$agentspacesVersion")
                // An in-JVM social beacon that serves an invite group by its lookup code (GP-J-05, case c).
                implementation("ai.badmonkey.agentspaces:agentspaces-beacon-social:$agentspacesVersion")
                // The fixture shares, reads and holds files through the same file API the plugin uses.
                implementation("ai.badmonkey.agentspaces:agentspaces-groovy:$agentspacesVersion") {
                    exclude(group = "org.apache.groovy")
                }
            }
            targets.all {
                testTask.configure {
                    shouldRunAfter(test)
                    // TestKit builds run in their own daemons, one at a time.
                    maxParallelForks = 1
                }
            }
        }
    }
}

gradlePlugin {
    plugins {
        create("agentspaces") {
            id = "ai.badmonkey.agentspaces"
            implementationClass = "ai.badmonkey.agentspaces.gradle.AgentSpacesPlugin"
            displayName = "AgentSpaces"
            description = "Joins an AgentSpaces group through a beacon and shares files, artifacts and entries with it."
        }
    }
    testSourceSets(sourceSets["functionalTest"])
}

tasks.pluginUnderTestMetadata {
    pluginClasspath.from(entry.output)
}

tasks.named("check") {
    dependsOn(testing.suites.named("functionalTest"))
}
