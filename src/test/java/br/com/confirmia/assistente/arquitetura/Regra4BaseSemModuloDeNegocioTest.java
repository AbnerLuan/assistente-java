package br.com.confirmia.assistente.arquitetura;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.freeze.FreezingArchRule;

/** Regra 4 (spec 22b D3): {@code ..base..} não depende de módulo de negócio. Hoje não há pacote {@code base}: passa vazia. */
@AnalyzeClasses(packages = Modulos.RAIZ, importOptions = ImportOption.DoNotIncludeTests.class)
class Regra4BaseSemModuloDeNegocioTest {

	/** Tudo abaixo da raiz que não é {@code compat} nem {@code base}, nem a própria raiz. */
	private static final String[] NEGOCIO = {Modulos.RAIZ + ".admins..", Modulos.RAIZ + ".agentes..", Modulos.RAIZ + ".atendimento..",
			Modulos.RAIZ + ".auditoria..", Modulos.RAIZ + ".canal..", Modulos.RAIZ + ".central..", Modulos.RAIZ + ".conversas..",
			Modulos.RAIZ + ".custos..", Modulos.RAIZ + ".ia..", Modulos.RAIZ + ".logs..", Modulos.RAIZ + ".nucleo..", Modulos.RAIZ + ".numeros..",
			Modulos.RAIZ + ".painel..", Modulos.RAIZ + ".servicos..", Modulos.RAIZ + ".sessao..", Modulos.RAIZ + ".webhook.."};

	@ArchTest
	static final ArchRule baseSemModuloDeNegocio = FreezingArchRule.freeze(noClasses().that().resideInAPackage(Modulos.RAIZ + ".base..")
			.should().dependOnClassesThat().resideInAnyPackage(NEGOCIO).allowEmptyShould(true));
}
