package com.bombus.architecture

import com.tngtech.archunit.base.DescribedPredicate.not
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import kotlin.test.Test

/**
 * Package-boundary guard. Scans main classes only (tests excluded).
 *
 * Rules are deny-lists on purpose: Kotlin bytecode references kotlin.jvm.internal.* and
 * org.jetbrains.annotations.* everywhere, so allow-list rules would be noisy.
 */
class ArchitectureTest {

    private companion object {
        // Imported once per test class (JUnit creates an instance per test method).
        val classes = ClassFileImporter()
            .withImportOption(ImportOption.DoNotIncludeTests())
            .importPackages("com.bombus")
    }

    @Test
    fun `R1 domain stays free of frameworks and adapters`() {
        noClasses()
            .that().resideInAPackage("com.bombus..domain..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "org.springframework..",
                "jakarta..",
                "javax.persistence..",
                "org.hibernate..",
                "com.fasterxml.jackson..",
                "com.bombus..adapter..",
                "com.bombus.config..",
            )
            .because("domain must stay framework-free (hexagonal-arch.mdc)")
            .check(classes)
    }

    // Spring and Jackson are deliberately allowed in application: use cases carry
    // @Service/@Transactional at the use-case boundary (kotlin-springboot.mdc).
    @Test
    fun `R2 application does not depend on adapter or config`() {
        noClasses()
            .that().resideInAPackage("com.bombus..application..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "com.bombus..adapter..",
                "com.bombus.config..",
            )
            .because("application depends on ports, never on adapters or the composition root (hexagonal-arch.mdc)")
            .check(classes)
    }

    @Test
    fun `R3 chatbot reaches colmeia only through inbound ports and domain`() {
        noClasses()
            .that().resideInAPackage("com.bombus.chatbot..")
            .should().dependOnClassesThat(
                resideInAnyPackage("com.bombus.colmeia..").and(
                    not(
                        resideInAnyPackage(
                            "com.bombus.colmeia.application.port.inbound..",
                            "com.bombus.colmeia.domain..",
                        ),
                    ),
                ),
            )
            .because("chatbot may use colmeia only via its inbound ports and domain types (hexagonal-arch.mdc)")
            .check(classes)
    }

    @Test
    fun `R4 colmeia does not depend on chatbot`() {
        noClasses()
            .that().resideInAPackage("com.bombus.colmeia..")
            .should().dependOnClassesThat().resideInAPackage("com.bombus.chatbot..")
            .because("colmeia is the core context; chatbot is a consumer of it (hexagonal-arch.mdc)")
            .check(classes)
    }

    @Test
    fun `R5 shared depends on no context`() {
        noClasses()
            .that().resideInAPackage("com.bombus.shared..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "com.bombus.colmeia..",
                "com.bombus.chatbot..",
            )
            .because("shared is a leaf: contexts depend on it, never the reverse (hexagonal-arch.mdc)")
            .check(classes)
    }

    // Deliberately no `that()` clause: with the legacy packages gone, a `that()` filter would match
    // nothing and trip ArchUnit's failOnEmptyShould. Scanning all classes keeps the rule non-vacuous
    // without allowEmptyShould.
    @Test
    fun `R6 no classes live in legacy top-level packages`() {
        noClasses()
            .should().resideInAnyPackage(
                "com.bombus.adapter..",
                "com.bombus.application..",
                "com.bombus.domain..",
            )
            .because("code lives under a bounded context or shared; the layer-first layout is retired")
            .check(classes)
    }
}
