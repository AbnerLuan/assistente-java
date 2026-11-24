package br.com.confirmia.assistente.arquitetura;

import static com.tngtech.archunit.lang.SimpleConditionEvent.violated;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.library.freeze.FreezingArchRule;

/**
 * Regra 7 (spec 22b D3): teste não estende classe base de outro módulo. Olha {@code src/test}; as bases na raiz do pacote
 * ({@code TesteDeIntegracao}) são de todos.
 */
@AnalyzeClasses(packages = Modulos.RAIZ, importOptions = ImportOption.OnlyIncludeTests.class)
class Regra7TesteSemBaseDeOutroModuloTest {

	@ArchTest
	static final ArchRule testeSemBaseDeOutroModulo = FreezingArchRule
			.freeze(classes().should(naoEstenderBaseDeOutroModulo()).allowEmptyShould(true));

	static ArchCondition<JavaClass> naoEstenderBaseDeOutroModulo() {
		return new ArchCondition<>("não estender classe base de outro módulo") {
			@Override
			public void check(JavaClass classe, ConditionEvents eventos) {
				classe.getRawSuperclass().ifPresent(base -> {
					String dela = Modulos.modulo(classe);
					String daBase = Modulos.modulo(base);
					if (!dela.isEmpty() && !daBase.isEmpty() && !dela.equals(daBase) && !Modulos.COMPARTILHADOS.contains(daBase)) {
						eventos.add(violated(classe,
								classe.getName() + " estende " + base.getName() + " (módulo " + daBase + ") e é do módulo " + dela));
					}
				});
			}
		};
	}
}
