package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import tools.jackson.databind.JsonNode;

/**
 * CAG8.4: a seção Agenda dos indicadores do cliente só existe com a função ligada (404 sem ela) e com a permissão de indicadores; o CSV da O4 ganha as linhas da agenda e sem a função é o de
 * sempre; o relatório mensal traz o bloco da agenda e, sem a função e sem movimento, é o de sempre. Fora do horário vem do {@code horario_json} do número da conversa.
 */
class IndicadoresDaAgendaNoPainelTest extends BaseDaAgendaNoPainel {

	private static final String PERIODO = "desde=2026-12-07&ate=2026-12-13";

	@BeforeEach
	void marcacoes() {
		// a semana de 07 a 13/12: a IA marcou terça 10:00 (no horário), terça 22:00 (noite) e sábado 11:00 (fim de semana); o painel marcou uma
		compromisso(301, "ia", conversa, "marcado", "2026-12-15T10:00", "2026-12-15T11:00", "criado|ia|2026-12-08T10:00");
		compromisso(302, "ia", conversa, "marcado", "2026-12-16T10:00", "2026-12-16T11:00", "criado|ia|2026-12-08T22:00");
		compromisso(303, "ia", conversa, "marcado", "2026-12-17T10:00", "2026-12-17T11:00", "criado|ia|2026-12-12T11:00");
		compromisso(304, "painel", null, "marcado", "2026-12-18T10:00", "2026-12-18T11:00", "criado|painel|2026-12-09T09:00");
	}

	private JsonNode secao(String token, String consulta) {
		MvcResult r = get(token, "/api/cliente/indicadores/agenda" + consulta);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	@Test
	void cag8_4_a_secao_traz_os_marcados_por_origem_e_a_ia_fora_do_horario_do_numero() {
		JsonNode s = secao(soIndicadores, "?" + PERIODO);

		assertThat(s.get("periodo").get("desde").asString()).isEqualTo("2026-12-07");
		assertThat(s.get("marcados").get("ia").asLong()).isEqualTo(3);
		assertThat(s.get("marcados").get("painel").asLong()).isEqualTo(1);
		assertThat(s.get("marcados").get("total").asLong()).isEqualTo(4);
		var fora = s.get("fora_do_horario");
		assertThat(fora.get("total").asLong()).isEqualTo(2);
		assertThat(fora.get("noite").asLong()).isEqualTo(1);
		assertThat(fora.get("fim_de_semana").asLong()).isEqualTo(1);
		assertThat(fora.get("feriado").asLong()).isZero();
		assertThat(fora.get("percentual").asDouble()).isEqualTo(66.7);
		// só números: nenhum nome de contato nem telefone
		assertThat(s.toString()).doesNotContain("Contato 30").doesNotContain("5542999990001");
	}

	@Test
	void cag8_4_sem_datas_sao_os_ultimos_7_dias_ate_hoje_no_fuso_da_agenda() {
		JsonNode s = secao(soIndicadores, "");

		assertThat(s.get("periodo").get("desde").asString()).isEqualTo("2026-12-08");
		assertThat(s.get("periodo").get("ate").asString()).isEqualTo("2026-12-14");
		assertThat(s.get("periodo").get("dias").asInt()).isEqualTo(7);
		assertThat(s.get("marcados").get("ia").asLong()).isEqualTo(3);
	}

	@Test
	void cag8_4_com_a_funcao_desligada_a_secao_nao_existe_404() {
		mudarFuncao(false);

		var r = get(soIndicadores, "/api/cliente/indicadores/agenda?" + PERIODO);

		assertThat(status(r)).isEqualTo(404);
	}

	@Test
	void cag8_4_exige_a_permissao_de_indicadores_e_valida_o_periodo() {
		assertThat(status(get(semIndicadores, "/api/cliente/indicadores/agenda?" + PERIODO))).isEqualTo(403);
		assertThat(status(get(soIndicadores, "/api/cliente/indicadores/agenda?desde=ontem&ate=2026-12-13"))).isEqualTo(422);
		var longo = get(soIndicadores, "/api/cliente/indicadores/agenda?desde=2026-01-01&ate=2026-12-13");
		assertThat(status(longo)).isEqualTo(422);
		assertThat(corpo(longo).get("detail").asString()).contains("no máximo 90 dias");
	}

	private String csv(String token) {
		var r = get(token, "/api/cliente/indicadores.csv?" + PERIODO);
		assertThat(status(r)).isEqualTo(200);
		return new String(bytes(r), StandardCharsets.UTF_8);
	}

	private static byte[] bytes(MvcResult r) {
		try {
			return r.getResponse().getContentAsByteArray();
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Test
	void cag8_4_o_csv_ganha_as_linhas_da_agenda_e_sem_a_funcao_e_o_de_sempre() {
		String com = csv(soIndicadores);

		assertThat(com).contains("\r\n\r\nagenda;indicador;detalhe;valor\r\n").contains("agenda;marcados;ia;3\r\n").contains("agenda;marcados;painel;1\r\n")
				.contains("agenda;marcados_ia_fora_do_horario;total;2\r\n").contains("agenda;marcados_ia_fora_do_horario;percentual;66,7\r\n")
				.contains("agenda;ocupacao_minutos_de_expediente;Clinica Sintetica B;2700");
		assertThat(com).doesNotContain("Contato 30");

		mudarFuncao(false);
		String sem = csv(soIndicadores);

		assertThat(sem).doesNotContain("agenda;");
		assertThat(com).startsWith(sem);
	}

	private JsonNode previa(String token) {
		var r = get(token, "/api/cliente/relatorios/previa?" + PERIODO);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	@Test
	void cag8_4_o_relatorio_mensal_traz_o_bloco_da_agenda_com_os_marcados_o_fora_do_horario_e_as_faltas() {
		JsonNode agenda = previa(responsavel).get("conteudo").get("agenda");

		assertThat(agenda).isNotNull();
		assertThat(agenda.get("marcados").get("ia").asLong()).isEqualTo(3);
		assertThat(agenda.get("fora_do_horario").get("total").asLong()).isEqualTo(2);
		assertThat(agenda.get("faltas").get("faltas").asLong()).isZero();
		assertThat(agenda.get("recuperados_pela_espera").asLong()).isZero();
	}

	@Test
	void cag8_4_o_relatorio_sem_a_funcao_e_sem_movimento_no_periodo_e_o_de_sempre() {
		mudarFuncao(false);

		var vazio = get(responsavel, "/api/cliente/relatorios/previa?desde=2026-06-01&ate=2026-06-07");

		assertThat(status(vazio)).isEqualTo(200);
		assertThat(corpo(vazio).get("conteudo").has("agenda")).as("a chave nem aparece").isFalse();
	}

	@Test
	void cag8_4_o_relatorio_de_um_periodo_sem_movimento_nao_ganha_a_chave_mesmo_com_a_funcao_ligada_agora() {
		var anterior = get(responsavel, "/api/cliente/relatorios/previa?desde=2026-06-01&ate=2026-06-07");

		assertThat(status(anterior)).isEqualTo(200);
		assertThat(corpo(anterior).get("conteudo").has("agenda")).as("antes da função ligada não há bloco").isFalse();
		assertThat(previa(responsavel).get("conteudo").has("agenda")).as("a semana com movimento tem").isTrue();
	}

	@Test
	void cag8_4_pendente_da_ia_recusado_pela_equipe_nao_conta_como_marcado_nem_como_fora_do_horario() {
		// nasceu pendente às 22h (noite), a equipe recusou: nunca virou aprovado
		compromisso(305, "ia", conversa, "cancelado", "2026-12-19T10:00", "2026-12-19T11:00", "criado|ia|2026-12-09T22:00|pendente",
				"cancelado|painel|2026-12-10T09:00");

		JsonNode s = secao(responsavel, "?" + PERIODO);

		assertThat(s.get("marcados").get("ia").asLong()).isEqualTo(3);
		assertThat(s.get("fora_do_horario").get("total").asLong()).isEqualTo(2);
		assertThat(s.get("cancelados").get("painel").asLong()).as("o cancelamento continua contado").isEqualTo(1);
	}

	@Test
	void cag8_4_o_csv_filtrado_por_numero_nao_traz_as_linhas_da_agenda() {
		var r = get(soIndicadores, "/api/cliente/indicadores.csv?" + PERIODO + "&numero_id=" + NUMERO);

		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(new String(bytes(r), StandardCharsets.UTF_8)).doesNotContain("agenda;");
	}
}
