package br.com.confirmia.assistente.atendimento.relatorios;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

/**
 * CAR.1 e CAR.17 (spec R): com a chave dos relatórios desligada (o padrão) nenhum bean dos relatórios sobe, as rotas {@code /api/cliente/relatorios/**} dão 404 e o item
 * "Relatórios" não entra no menu do painel. Só a chave de marcos ou do mensal ligada, sem a dos relatórios, também não sobe a tarefa.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.relatorios.ativo=false", "assistente.relatorios.marcos.ativo=true", "assistente.relatorios.mensal.ativo=true"})
class RelatoriosDesligadosTest extends TesteDaEquipe {

	@Autowired
	private ApplicationContext contexto;

	@Test
	void car1_nenhum_bean_dos_relatorios_sobe_com_a_chave_desligada() {
		assertThat(contexto.getBeanNamesForType(RelatoriosController.class)).isEmpty();
		assertThat(contexto.getBeanNamesForType(Relatorios.class)).isEmpty();
		assertThat(contexto.getBeanNamesForType(CalculoDoRelatorio.class)).isEmpty();
		assertThat(contexto.getBeanNamesForType(MarcosDoRelatorio.class)).as("marcos e mensal ligados não bastam sem a chave dos relatórios").isEmpty();
	}

	@Test
	void car1_as_rotas_dao_404_e_o_menu_nao_traz_o_item() {
		criarCliente(2, "Clinica Sintetica B", "ativo");
		String dono = tokenDoDono();
		for (String url : new String[]{"/api/cliente/relatorios", "/api/cliente/relatorios/previa", "/api/cliente/relatorios/1"}) {
			assertThat(status(obterFora(url, dono))).as(url).isEqualTo(404);
		}
		assertThat(status(pedirFora("POST", "/api/cliente/relatorios", dono, "{\"desde\":\"2026-10-01\",\"ate\":\"2026-10-07\"}"))).isEqualTo(404);
		assertThat(texto(obterFora("/api/cliente/painel", dono))).doesNotContain("relatorios");
	}
}
