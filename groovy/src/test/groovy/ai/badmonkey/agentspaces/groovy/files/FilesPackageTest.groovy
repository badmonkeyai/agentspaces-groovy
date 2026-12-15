/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.files

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import org.junit.jupiter.api.Test

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import static org.assertj.core.api.Assertions.assertThat
import static org.assertj.core.api.Assertions.assertThatThrownBy

/**
 * GP-L-02: the file API package is plain Java. It refers to no Groovy type and to no other package of the
 * library except the {@code SharedFile} record's, so a Gradle plugin on Gradle's Groovy 4, or any JVM host
 * without Groovy 6, loads it. Its signatures carry no Gradle, Swing or console type (GP-L-01).
 */
class FilesPackageTest {

    private static final String FILES = 'ai.badmonkey.agentspaces.groovy.files..'
    private static final String NOTICE = 'ai.badmonkey.agentspaces.groovy.console.files..'

    /** A package of the library other than the file API's and the notice record's. */
    private static final DescribedPredicate<JavaClass> OTHER_LIBRARY_PACKAGES =
            new DescribedPredicate<JavaClass>('reside in another package of the library') {
                @Override
                boolean test(JavaClass c) {
                    String p = c.packageName
                    within(p, 'ai.badmonkey.agentspaces.groovy') && !within(p, 'ai.badmonkey.agentspaces.groovy.files') &&
                            !within(p, 'ai.badmonkey.agentspaces.groovy.console.files')
                }
            }

    private static boolean within(String name, String root) {
        name == root || name.startsWith(root + '.')
    }

    private static JavaClasses imported() {
        JavaClasses classes = new ClassFileImporter()
                .withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages('ai.badmonkey.agentspaces.groovy.files', 'ai.badmonkey.agentspaces.groovy.console.files')
        assertThat(classes.collect { it.name }).contains(FileShare.name, SafePaths.name, FileShareLimits.name,
                'ai.badmonkey.agentspaces.groovy.console.files.SharedFile')
        classes
    }

    @Test
    void thePackageRefersToNoGroovyType() {
        noClasses().that().resideInAnyPackage(FILES, NOTICE)
                .should().dependOnClassesThat().resideInAnyPackage('groovy..', 'org.codehaus.groovy..', 'org.apache.groovy..')
                .because('a Gradle plugin loads the file API on Gradle\'s Groovy 4 (GP-L-02)')
                .check(imported())
    }

    @Test
    void thePackageRefersToNoOtherPackageOfTheLibrary() {
        noClasses().that().resideInAPackage(FILES)
                .should().dependOnClassesThat(OTHER_LIBRARY_PACKAGES)
                .because('the file API stands alone inside the library (GP-L-02)')
                .check(imported())
    }

    @Test
    void thePackageCarriesNoGradleSwingOrConsoleType() {
        noClasses().that().resideInAnyPackage(FILES, NOTICE)
                .should().dependOnClassesThat().resideInAnyPackage('org.gradle..', 'javax.swing..', 'java.awt..',
                        'ai.badmonkey.agentspaces.console..')
                .because('the console, the plugin, a Maven plugin or a CLI can use the file API (GP-L-01)')
                .check(imported())
    }

    @Test
    void theRuleCatchesAGroovyClass() {
        JavaClasses groovyClass = new ClassFileImporter().importClasses(ai.badmonkey.agentspaces.groovy.FilesExtensions)
        assertThatThrownBy {
            noClasses().should().dependOnClassesThat().resideInAnyPackage('groovy..', 'org.codehaus.groovy..').check(groovyClass)
        }.isInstanceOf(AssertionError)
    }

    @Test
    void theClassesAreCompiledFromJava() {
        imported().each { c ->
            assertThat(c.source.map { it.fileName.orElse('') }.orElse('')).as(c.name).endsWith('.java')
        }
    }
}
