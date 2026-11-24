package br.com.confirmia.assistente.arquitetura;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.freeze.FreezingArchRule;

/** Regra 3 (spec 22b D3): {@code ..domain..} não depende de Spring, JDBC nem HTTP. Hoje não há pacote {@code domain}: passa vazia. */
@AnalyzeClasses(packages = Modulos.RAIZ, importOptions = ImportOption.DoNotIncludeTests.class)
class Regra3DominioSemInfraestruturaTest {

	@ArchTest
	static final ArchRule dominioSemInfraestrutura = FreezingArchRule.freeze(noClasses().that().resideInAPackage("..domain..").should()
			.dependOnClassesThat().resideInAnyPackage("org.springframework..", "java.sql..", "javax.sql..", "java.net..", "org.apache.hc..",
					"jakarta.servlet..", "com.zaxxer..")
			.allowEmptyShould(true));
}
