package br.com.confirmia.assistente.arquitetura;

import static com.tngtech.archunit.lang.SimpleConditionEvent.violated;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import java.util.Set;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;

/**
 * CAG1.10 (a) e CAG1.20 (spec AG1): o caminho do atendimento não chama a agenda. Só {@code Retencao} (retenção e exclusão do titular, que valem com a agenda desligada), {@code SugestaoDeServicosDaBase} (a sugestão da AG2), {@code ContatosParaAAgendaDoAtendimento} e {@code AvisoAoContatoPeloPainel} (as portas da AG3, DAG3.7 e DAG3.11), as três em {@code atendimento.agenda} e
 * {@code DadosIniciaisParaAAgenda} (a porta da agenda padrão) do {@code atendimento} dependem do pacote {@code agenda}, e só da raiz dele; a AG4 acrescenta o ponto de entrada pelo portão.
 * A agenda não depende do atendimento: só de {@code base}, dela mesma e da raiz de {@code numeros}. Regras diretas, sem congelar nada no {@code archunit_store}.
 */
@AnalyzeClasses(packages = Modulos.RAIZ, importOptions = ImportOption.DoNotIncludeTests.class)
class AgendaForaDoCaminhoDoAtendimentoTest {

	private static final String AGENDA = Modulos.RAIZ + ".agenda";
	private static final Set<String> AUTORIZADAS = Set.of("Retencao", "DadosIniciaisParaAAgenda", "SugestaoDeServicosDaBase",
			"ContatosParaAAgendaDoAtendimento", "AvisoAoContatoPeloPainel");
	/** A cola da AG4 (DG4.1): tudo o que liga a agenda ao atendimento mora neste subpacote; {@code IaNaNuvem} e {@code RecuperacaoNaSubida} só falam com ele. */
	private static final String COLA = Modulos.RAIZ + ".atendimento.agenda";

	@ArchTest
	static final ArchRule so_a_retencao_e_a_porta_do_atendimento_dependem_da_agenda = noClasses().that().resideInAPackage(Modulos.RAIZ + ".atendimento..")
			.and(new com.tngtech.archunit.base.DescribedPredicate<JavaClass>("não são as autorizadas") {
				@Override
				public boolean test(JavaClass classe) {
					return !classe.getPackageName().equals(COLA)
							&& !AUTORIZADAS.contains(classe.getName().substring(classe.getName().lastIndexOf('.') + 1).split("[$]")[0]);
				}
			}).should().dependOnClassesThat().resideInAPackage(AGENDA + "..").allowEmptyShould(true);

	@ArchTest
	static final ArchRule as_autorizadas_so_usam_a_raiz_da_agenda = noClasses().that().resideInAPackage(COLA).or()
			.resideInAPackage(Modulos.RAIZ + ".atendimento").and()
			.haveSimpleName("Retencao").or()
			.haveSimpleName("DadosIniciaisParaAAgenda").or().haveSimpleName("SugestaoDeServicosDaBase").or().haveSimpleName("ContatosParaAAgendaDoAtendimento")
			.or()
			.haveSimpleName("AvisoAoContatoPeloPainel").should().dependOnClassesThat()
			.resideInAnyPackage(AGENDA + ".application..", AGENDA + ".domain..", AGENDA + ".infra..")
			.allowEmptyShould(true);

	@ArchTest
	static final ArchRule a_agenda_nao_depende_do_atendimento_so_de_base_e_da_raiz_de_numeros = classes().that().resideInAPackage(AGENDA + "..")
			.should(soDependerDoPermitido())
			.allowEmptyShould(true);

	private static ArchCondition<JavaClass> soDependerDoPermitido() {
		return new ArchCondition<>("depender só de base, da própria agenda e da raiz de numeros") {
			@Override
			public void check(JavaClass classe, ConditionEvents eventos) {
				for (var dependencia : classe.getDirectDependenciesFromSelf()) {
					JavaClass alvo = dependencia.getTargetClass();
					String modulo = Modulos.modulo(alvo);
					boolean permitido = modulo.isEmpty() || modulo.equals("agenda") || Modulos.COMPARTILHADOS.contains(modulo)
							|| modulo.equals("numeros") && alvo.getPackageName().equals(Modulos.RAIZ + ".numeros");
					if (!permitido) {
						eventos.add(violated(classe, classe.getName() + " depende de " + alvo.getName()));
					}
				}
			}
		};
	}
}
