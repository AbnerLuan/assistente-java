package br.com.confirmia.assistente.atendimento.camadas;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.atendimento.agenda.BaseDaAgendaNaIa;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * CAG4.16 (a parte do pedido à IA): a versão vigente das regras da agenda nasce da migração (a 2, da AG5), publicar uma versão nova vale no pedido seguinte e o bloco {@code <regras_da_agenda>} entra
 * depois das regras fixas, sem {@code cache_control}, e só com a agenda valendo.
 */
class RegrasDaAgendaTest extends BaseDaAgendaNaIa {

	/** Parte da versão 2 (a da AG5): a V49 (AG6) publica a 3, e os testes de camada da equipe também zeram para a 2; sem isto o resultado dependeria da ordem das classes. */
	@org.junit.jupiter.api.BeforeEach
	void partirDaV2() {
		apagarVersoesDoTeste();
	}

	private JsonNode system(int pedido) {
		return chamadas().get(pedido).json().path("system");
	}

	private static void publicar(int versao, String texto) {
		try (Connection c = PostgresDeTeste.compartilhado().comoDonoNaCamada().getConnection(); var s = c.createStatement()) {
			s.execute("INSERT INTO equipe.ia_regras_da_agenda_versao (versao, texto, publicado_em, motivo) VALUES (" + versao + ", '" + texto
					+ "', now(), 'teste')");
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static void apagarVersoesDoTeste() {
		try (Connection c = PostgresDeTeste.compartilhado().comoDonoNaCamada().getConnection(); var s = c.createStatement()) {
			s.execute("DELETE FROM equipe.ia_regras_da_agenda_versao WHERE versao > 2");
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Test
	void cag4_16_v2_da_migracao_bloco_depois_das_regras_fixas_sem_cache_e_versao_nova_vale_no_pedido_seguinte() {
		ligar("sombra");
		roteiro(br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem.naoResponder("x"),
				br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem.naoResponder("y"));
		try {
			cicloCom("oi");
			JsonNode sistema = system(0);
			assertThat(sistema.get(0).path("text").asString()).startsWith("Você é o atendimento automático");
			JsonNode bloco = sistema.get(1);
			assertThat(bloco.path("text").asString()).startsWith("<regras_da_agenda>\n- Só ofereça horários devolvidos por agenda_horarios nesta conversa.")
					.endsWith("- Termine sempre com decidir.\n</regras_da_agenda>");
			assertThat(bloco.has("cache_control")).as("sem cache_control").isFalse();
			assertThat(sistema.get(2).path("text").asString()).startsWith("<instrucoes_da_empresa>");
			assertThat(sistema.get(2).has("cache_control")).isTrue();
			assertThat(pedidos().getLast().get("agenda_json").toString()).contains("\"regras_da_agenda_versao\":2");

			publicar(3, "- regra nova da agenda v3");
			cicloCom("de novo");
			assertThat(system(1).get(1).path("text").asString()).isEqualTo("<regras_da_agenda>\n- regra nova da agenda v3\n</regras_da_agenda>");
			assertThat(pedidos().getLast().get("agenda_json").toString()).contains("\"regras_da_agenda_versao\":3");
		}
		finally {
			apagarVersoesDoTeste();
		}
	}

	@Test
	void sem_a_agenda_valendo_o_system_nao_tem_o_bloco() {
		semearAg("UPDATE agenda SET modo_ia = 'desligada' WHERE id = 1");
		ligar("sombra");
		roteiro(br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem.naoResponder("x"));
		cicloCom("oi");
		assertThat(system(0).toString()).doesNotContain("regras_da_agenda");
		assertThat(Map.of("n", system(0).size())).containsEntry("n", 3);
	}
}
