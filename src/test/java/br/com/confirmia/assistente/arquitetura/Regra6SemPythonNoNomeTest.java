package br.com.confirmia.assistente.arquitetura;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.freeze.FreezingArchRule;

/**
 * Regra 6 (spec 22b D3): classe de produção não tem {@code Python}, {@code Py}, {@code Pydantic} nem {@code Jiter} no nome (fora de
 * {@code ..compat..}). {@code Py} só conta como palavra do nome (seguido de maiúscula ou fim), para não pegar {@code Pyramid}.
 */
@AnalyzeClasses(packages = Modulos.RAIZ, importOptions = ImportOption.DoNotIncludeTests.class)
class Regra6SemPythonNoNomeTest {

	@ArchTest
	static final ArchRule semPythonNoNome = FreezingArchRule.freeze(classes().that().resideOutsideOfPackage("..compat..").should()
			.haveNameNotMatching(".*[.][^.]*(Python|Pydantic|Jiter|Py([A-Z0-9_$][^.]*)?)").allowEmptyShould(true));
}
