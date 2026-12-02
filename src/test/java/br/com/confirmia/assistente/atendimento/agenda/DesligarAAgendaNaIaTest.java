package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import br.com.confirmia.assistente.atendimento.Oraculo12b;
import tools.jackson.databind.JsonNode;

/**
 * CAG8.1 (DG8.2), pelo lado da IA: com a agenda em uso (ativa, número apontado, compromisso futuro e entrada na espera), desligar a função faz o próximo pedido à IA ser o golden de hoje, sem
 * ferramentas da agenda, e nenhum {@code agenda_json} é gravado; as linhas da agenda ficam.
 */
class DesligarAAgendaNaIaTest extends BaseDaAgendaNaIa {

	@Test
	void cag8_1_desligada_a_funcao_o_proximo_pedido_a_ia_e_o_golden_sem_ferramentas_e_nada_da_agenda_e_apagado() {
		semearAg(
				"INSERT INTO agenda_compromisso (id, agenda_id, servico_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) VALUES (1, 1, 1, 'Contato', "
						+ "'2026-10-19 12:00:00+00', '2026-10-19 13:00:00+00', 'marcado', 'painel', now(), now())");
		long antes = contarDaAgenda("agenda_compromisso");
		ligarAFuncao(false);
		JsonNode caso = Oraculo12b.linhas("parametros").stream().filter(c -> c.get("nome").asString().equals("integracao_base")).findFirst().orElseThrow();
		config(numA, "modo", "sombra", "ia_instrucoes", caso.get("config").get("ia_instrucoes").asString(), "ia_base",
				caso.get("config").get("ia_base").asString());
		PonteDasFalsas.nuvemRoteiro(Nuvem.naoResponder("x"));

		cicloCom("oi, quero ver meu pedido");

		var pedidos = PonteDasFalsas.nuvemPedidos();
		assertThat(pedidos).hasSize(1);
		assertThat(Oraculo12b.JSON.writeValueAsString(pedidos.getFirst().json())).isEqualTo(Oraculo12b.JSON.writeValueAsString(caso.get("parametros")));
		assertThat(pedidos.getFirst().texto()).doesNotContain("agenda");
		assertThat(pedidos().getFirst().get("agenda_json")).isNull();
		assertThat(contarDaAgenda("agenda_compromisso")).isEqualTo(antes);
		assertThat(contarDaAgenda("agenda")).isEqualTo(1);
	}
}
