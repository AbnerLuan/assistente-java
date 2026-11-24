package br.com.confirmia.assistente.arquitetura;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RestController;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.freeze.FreezingArchRule;

/** Regra 5 (spec 22b D3): classe anotada com {@code @RestController} ou {@code @Controller} não depende de {@code JdbcClient}. */
@AnalyzeClasses(packages = Modulos.RAIZ, importOptions = ImportOption.DoNotIncludeTests.class)
class Regra5ControllerSemJdbcTest {

	@ArchTest
	static final ArchRule controllerSemJdbc = FreezingArchRule.freeze(noClasses().that().areAnnotatedWith(RestController.class).or()
			.areAnnotatedWith(Controller.class).should().dependOnClassesThat().areAssignableTo(JdbcClient.class).allowEmptyShould(true));
}
