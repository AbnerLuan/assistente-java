package br.com.confirmia.assistente.arquitetura;

import static com.tngtech.archunit.lang.SimpleConditionEvent.violated;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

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
 * Regra 1 (spec 22b D3): os módulos (fatias {@code br.com.confirmia.assistente.(*)..}) não formam ciclo.
 * <p>
 * Não usa {@code slices().beFreeOfCycles()}: ele congela o texto de cada ciclo inteiro, que muda de ordem e de conteúdo a cada execução e
 * não é estável como linha de base (a mesma base reprovava a si mesma). Aqui a violação é uma linha por dependência de classe que fecha
 * ciclo: "A usa B, e o módulo de B alcança o módulo de A". Não depende da ordem e some quando a dependência some.
 */
@AnalyzeClasses(packages = Modulos.RAIZ, importOptions = ImportOption.DoNotIncludeTests.class)
class Regra1SemCicloEntreModulosTest {

	@ArchTest
	static final ArchRule semCicloEntreModulos = FreezingArchRule.freeze(classes().should(naoFecharCicloEntreModulos()).allowEmptyShould(true));

	static ArchCondition<JavaClass> naoFecharCicloEntreModulos() {
		return new ArchCondition<>("não fechar ciclo entre os módulos (fatias " + Modulos.RAIZ + ".(*)..)") {

			private Map<String, Set<String>> alcance = Map.of();

			@Override
			public void init(Collection<JavaClass> todas) {
				Map<String, Set<String>> direto = new HashMap<>();
				for (JavaClass classe : todas) {
					for (Dependency d : classe.getDirectDependenciesFromSelf()) {
						String de = Modulos.modulo(d.getOriginClass());
						String para = Modulos.modulo(d.getTargetClass());
						if (!de.isEmpty() && !para.isEmpty() && !de.equals(para)) {
							direto.computeIfAbsent(de, k -> new HashSet<>()).add(para);
						}
					}
				}
				alcance = fechamento(direto);
			}

			@Override
			public void check(JavaClass classe, ConditionEvents eventos) {
				String de = Modulos.modulo(classe);
				Set<String> jaRelatadas = new HashSet<>();
				for (Dependency d : classe.getDirectDependenciesFromSelf()) {
					String para = Modulos.modulo(d.getTargetClass());
					if (!de.isEmpty() && !para.isEmpty() && !de.equals(para) && alcance.getOrDefault(para, Set.of()).contains(de)
							&& jaRelatadas.add(d.getTargetClass().getName())) {
						eventos.add(violated(d, d.getOriginClass().getName() + " (módulo " + de + ") usa " + d.getTargetClass().getName()
								+ " (módulo " + para + "), e " + para + " também alcança " + de));
					}
				}
			}
		};
	}

	/** Para cada módulo, todos os módulos que ele alcança por uma ou mais dependências. */
	static Map<String, Set<String>> fechamento(Map<String, Set<String>> direto) {
		Map<String, Set<String>> alcance = new HashMap<>();
		for (String inicio : direto.keySet()) {
			Set<String> vistos = new HashSet<>();
			var pendentes = new java.util.ArrayDeque<>(direto.get(inicio));
			while (!pendentes.isEmpty()) {
				String atual = pendentes.poll();
				if (vistos.add(atual)) {
					pendentes.addAll(direto.getOrDefault(atual, Set.of()));
				}
			}
			alcance.put(inicio, vistos);
		}
		return alcance;
	}
}
