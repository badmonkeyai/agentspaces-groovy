/*
 * Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0.
 */
package ai.badmonkey.agentspaces.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * GP-B-09: the {@code agentspaces-groovy} jar on the plugin's class path registers Groovy 6 extension classes in
 * {@code META-INF/groovy}. Build scripts run on Gradle's Groovy 4.0.33 must behave the same with the plugin
 * applied, both dynamically and under {@code @CompileStatic}, where the compiler looks extension methods up
 * through the script's class loader.
 */
class ExtensionDescriptorTest {

    @TempDir
    Path dir;

    @Test
    void buildScriptsKeepTheirGdkWithThePluginApplied() {
        new TestBuild(dir)
                .settings("rootProject.name = 'gdk'\n")
                .build("""
                        plugins { id 'ai.badmonkey.agentspaces' }

                        @groovy.transform.CompileStatic
                        class Sums {
                            static String of(List<Integer> values) {
                                values.sort().collect { Integer it -> it * 2 }.join(',') + ' ' + 'abc'.reverse() +
                                        ' ' + 'x'.padLeft(3, '.')
                            }
                        }

                        def dynamic = [3, 1, 2].sort().collect { it * 2 }.join(',') + ' ' + [a: 1].collectEntries { k, v -> [k, v + 1] }
                        tasks.register('gdk') {
                            def statically = Sums.of([3, 1, 2])
                            doLast {
                                println "dynamic ${dynamic}"
                                println "static ${statically}"
                                println "groovy ${GroovySystem.version}"
                            }
                        }
                        """);

        BuildResult result = new TestBuild(dir).runner("gdk").build();

        assertThat(result.getOutput())
                .contains("dynamic 2,4,6 [a:2]")
                .contains("static 2,4,6 cba ..x")
                .contains("groovy 4.")
                .doesNotContain("ExtensionModule")
                .doesNotContain("agentspaces-groovy");
    }
}
