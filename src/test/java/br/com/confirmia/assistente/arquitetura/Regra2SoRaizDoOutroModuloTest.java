package br.com.confirmia.assistente.arquitetura;

import static com.tngtech.archunit.lang.SimpleConditionEvent.violated;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.library.freeze.FreezingArchRule;

/**
 * Regra 2 (spec 22b D3): uma classe de um módulo só usa a raiz de outro módulo, não os subpacotes dele (salvo {@code compat} e {@code base.*}).
 */
@AnalyzeClasses(packages = Modulos.RAIZ, importOptions = ImportOption.DoNotIncludeTests.class)
class Regra2SoRaizDoOutroModuloTest {

	@ArchTest
	static final ArchRule soRaizDoOutroModulo = FreezingArchRule
			.freeze(classes().should(usarSoARaizDosOutrosModulos()).allowEmptyShould(true));

	static ArchCondition<JavaClass> usarSoARaizDosOutrosModulos() {
		return new ArchCondition<>("usar só a raiz dos outros módulos (nunca os subpacotes deles)") {
			@Override
			public void check(JavaClass classe, ConditionEvents eventos) {
				for (Dependency d : classe.getDirectDependenciesFromSelf()) {
					if (usaSubpacoteDeOutroModulo(d)) {
						eventos.add(violated(d, d.getDescription()));
					}
				}
			}
		};
	}

	static boolean usaSubpacoteDeOutroModulo(Dependency d) {
		String origem = Modulos.modulo(d.getOriginClass());
		String destinoPacote = d.getTargetClass().getPackageName();
		String destino = Modulos.modulo(destinoPacote);
		return !origem.isEmpty() && !destino.isEmpty() && !origem.equals(destino) && !Modulos.COMPARTILHADOS.contains(destino)
				&& Modulos.ehSubpacoteDeModulo(destinoPacote);
	}
}
