package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import br.com.confirmia.assistente.atendimento.Oraculo12b;
import tools.jackson.databind.JsonNode;

/**
 * CAG4.1 (os níveis que o portão do cliente deixa passar): com a agenda inativa, o número sem agenda ou o {@code modo_ia} desligada, o pedido ao modelo ({@code system}, {@code messages},
 * {@code tools}, {@code tool_choice}, {@code thinking}) é o do golden de hoje, o arquivo de golden não muda e {@code agenda_json} fica nulo. A chave geral e a função desligadas são
 * conferidas, com a leitura das tabelas, em {@code BaseDoAtendimentoSemAgenda} (CAG1.10), que roda sobre o mesmo {@code IaNaNuvem}.
 */
class CaminhoSemAgendaTest extends BaseDaAgendaNaIa {

	@ParameterizedTest
	@ValueSource(strings = {"agenda_inativa", "numero_sem_agenda", "modo_desligada"})
	void cag4_1_o_pedido_e_o_do_golden_e_agenda_json_fica_nulo(String nivel) {
		switch (nivel) {
			case "agenda_inativa" -> semearAg("UPDATE agenda SET ativa = false WHERE id = 1");
			case "numero_sem_agenda" -> semearAg("DELETE FROM agenda_numero");
			default -> semearAg("UPDATE agenda SET modo_ia = 'desligada' WHERE id = 1");
		}
		JsonNode caso = Oraculo12b.linhas("parametros").stream().filter(c -> c.get("nome").asString().equals("integracao_base")).findFirst().orElseThrow();
		config(numA, "modo", "sombra", "ia_instrucoes", caso.get("config").get("ia_instrucoes").asString(), "ia_base",
				caso.get("config").get("ia_base").asString());
		PonteDasFalsas.nuvemRoteiro(Nuvem.naoResponder("x"));

		cicloCom("oi, quero ver meu pedido");

		var pedidos = PonteDasFalsas.nuvemPedidos();
		assertThat(pedidos).hasSize(1);
		assertThat(Oraculo12b.JSON.writeValueAsString(pedidos.getFirst().json())).as("o pedido à IA é o do golden")
				.isEqualTo(Oraculo12b.JSON.writeValueAsString(caso.get("parametros")));
		assertThat(pedidos.getFirst().texto()).doesNotContain("agenda");
		assertThat(pedidos().getFirst().get("agenda_json")).as("nenhuma escrita a mais no caminho de hoje").isNull();
	}
}
