package br.com.confirmia.assistente.arquitetura;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

/**
 * A camada da equipe só é alcançada por quem tem motivo (spec F4, D3): {@code RepositorioDaEquipe} só é usado por {@code base.equipe}, {@code base.cliente},
 * {@code base.seguranca} e {@code sessao}. O {@code naCamadaDaEquipe} aceita o cliente provisório do pedido; esta regra é a trava contra um módulo de negócio usá-lo.
 */
class RepositorioDaEquipeSoDeQuemPrecisaTest {

	private static final String REPO = "br.com.confirmia.assistente.base.equipe.RepositorioDaEquipe";

	@Test
	void so_base_e_sessao_usam_o_repositorio_da_equipe() {
		var classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).importPackages("br.com.confirmia.assistente");
		noClasses().that().resideOutsideOfPackages("..base.equipe..", "..base.cliente..", "..base.seguranca..", "..sessao..").should().dependOnClassesThat()
				.haveFullyQualifiedName(REPO).check(classes);
	}

	@Test
	void a_regra_pega_uma_classe_de_fora() {
		var classes = new ClassFileImporter().importClasses(ForaDaLista.class, br.com.confirmia.assistente.base.equipe.RepositorioDaEquipe.class);
		boolean pegou = false;
		try {
			noClasses().that().resideOutsideOfPackages("..base.equipe..", "..base.cliente..", "..base.seguranca..", "..sessao..").should().dependOnClassesThat()
					.haveFullyQualifiedName(REPO).check(classes);
		}
		catch (AssertionError esperado) {
			pegou = true;
		}
		org.assertj.core.api.Assertions.assertThat(pegou).isTrue();
	}

	static class ForaDaLista {
		br.com.confirmia.assistente.base.equipe.RepositorioDaEquipe repositorio;
	}
}
