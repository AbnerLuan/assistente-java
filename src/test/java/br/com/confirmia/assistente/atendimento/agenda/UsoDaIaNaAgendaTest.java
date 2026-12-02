package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * CAG8.5 (DG8.7): voltas por pedido (média e p90), custo por marcação e envios ativos batem com o {@code agenda_json} e com {@code agenda_envio} do cenário; a rota só responde na sessão de
 * acesso da equipe (para o cliente, 403). Os comandos do grupo (AG7, {@code agenda_comando}) entram com o total e o custo; sem nenhum, o campo some.
 */
class UsoDaIaNaAgendaTest extends BaseDaAgendaNoPainel {

	private static final String CONSULTA = "/api/cliente/agenda/uso-da-ia?desde=2026-12-07&ate=2026-12-13";

	@BeforeEach
	void pedidos() {
		pedido("p1", null, "{\"voltas\":2,\"custo_usd\":0.01,\"efeitos\":[{\"acao\":\"marcar\",\"simulado\":false}]}");
		pedido("p2", null, "{\"voltas\":4,\"custo_usd\":0.03,\"efeitos\":[{\"acao\":\"marcar\",\"simulado\":false}]}");
		pedido("p3", "fora_do_contrato", "{\"voltas\":1,\"custo_usd\":0.005,\"efeitos\":[]}");
		pedido("p4", null, "{\"voltas\":3,\"custo_usd\":0.1,\"efeitos\":[{\"acao\":\"marcar\",\"simulado\":true}]}");
		compromisso(320, "painel", conversa, "marcado", "2026-12-15T10:00", "2026-12-15T11:00");
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE,
				envio(320, "confirmacao", "2026-12-15T10:00", "enviada"), envio(320, "confirmacao", "2026-12-15T11:00", "enviada"),
				envio(320, "lembrete", "2026-12-15T10:00", "pulada"),
				envio(320, "resposta_da_agenda", "2026-12-15T10:00", "enviada"));
	}

	private void pedido(String id, String erro, String agendaJson) {
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE,
				"INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em, concluido_em, erro, agenda_json) VALUES ('" + id + "', " + conversa
						+ ", 'real', " + l("2026-12-10T10:00") + ", " + l("2026-12-10T10:01") + ", "
						+ (erro == null ? "NULL" : "'" + erro + "'") + ", '" + agendaJson + "')");
	}

	private String envio(long compromisso, String tipo, String referencia, String estado) {
		return "INSERT INTO agenda_envio (numero_id, compromisso_id, tipo, referencia_inicio, reservada_em, estado) VALUES (" + NUMERO + ", " + compromisso
				+ ", '" + tipo + "', " + l(referencia)
				+ ", " + l("2026-12-10T10:00") + ", '" + estado + "')";
	}

	private String acesso() {
		return tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), CLIENTE, "ver", null));
	}

	@Test
	void cag8_5_voltas_custo_por_marcacao_e_envios_batem_com_o_cenario() {
		var r = get(acesso(), CONSULTA);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		JsonNode u = corpo(r);

		assertThat(u.get("pedidos_com_ferramentas").asLong()).isEqualTo(4);
		assertThat(u.get("voltas_por_pedido").get("media").asDouble()).isEqualTo(2.5);
		assertThat(u.get("voltas_por_pedido").get("p90").asInt()).isEqualTo(4);
		assertThat(u.get("fora_do_contrato_com_ferramenta").asLong()).isEqualTo(1);
		// só os pedidos com marcar não simulado: p1 e p2
		assertThat(u.get("marcacoes_pela_ia").asLong()).isEqualTo(2);
		assertThat(u.get("custo_das_marcacoes_usd").asDouble()).isEqualTo(0.04);
		assertThat(u.get("custo_por_marcacao_usd").asDouble()).isEqualTo(0.02);
		assertThat(u.has("comandos")).as("sem comandos no período o campo some").isFalse();
		// a resposta da agenda não é envio ativo
		assertThat(u.get("envios_ativos").toString())
				.isEqualTo("[{\"tipo\":\"confirmacao\",\"estado\":\"enviada\",\"total\":2},{\"tipo\":\"lembrete\",\"estado\":\"pulada\",\"total\":1}]");
	}

	@Test
	void cag8_5_para_a_sessao_do_cliente_a_rota_responde_403_e_sem_a_funcao_404() {
		assertThat(status(get(responsavel, CONSULTA))).isEqualTo(403);
		String acesso = acesso();
		mudarFuncao(false);
		assertThat(status(get(acesso, CONSULTA))).isEqualTo(404);
	}
}
