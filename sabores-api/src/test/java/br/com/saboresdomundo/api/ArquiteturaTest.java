package br.com.saboresdomundo.api;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** Regras de arquitetura que quebram o build se alguém as violar. */
@AnalyzeClasses(packages = "br.com.saboresdomundo.api", importOptions = ImportOption.DoNotIncludeTests.class)
class ArquiteturaTest {

    @ArchTest
    static final ArchRule controllerNaoUsaRepositorio = noClasses()
            .that().haveSimpleNameEndingWith("Controller")
            .should().dependOnClassesThat().haveSimpleNameEndingWith("Repository");

    @ArchTest
    static final ArchRule servicoNaoConheceAnotacoesWeb = noClasses()
            .that().haveSimpleNameEndingWith("Service")
            .should().dependOnClassesThat().resideInAPackage("org.springframework.web..");

    @ArchTest
    static final ArchRule soOArmazenamentoFalaComOBucket = noClasses()
            .that().doNotHaveSimpleName("Armazenamento")
            .should().dependOnClassesThat().resideInAPackage("software.amazon..");

    @ArchTest
    static final ArchRule soOsEnviadoresFalamComSmtp = noClasses()
            .that().resideOutsideOfPackage("..email..")
            .should().dependOnClassesThat().resideInAPackage("org.springframework.mail..");

    @ArchTest
    static final ArchRule entidadeNaoSaiPeloController = noClasses()
            .that().haveSimpleNameEndingWith("Controller")
            .should().dependOnClassesThat().areAnnotatedWith(jakarta.persistence.Entity.class);
}
