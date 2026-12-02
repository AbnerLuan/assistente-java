package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * QA da AG8 (tentativa de quebrar): período vazio, invertido, enorme e nos limites do fuso; cliente sem agenda; isolamento entre clientes; permissões; custo zero ou nulo; recuperados pela
 * espera duplicado ou cancelado depois; CSV com nome hostil; unicode. Tudo sintético, sem rede.
 */
class QaDaAg8Test extends BaseDaAgendaNoPainel {

	private static final String SEMANA = "desde=2026-12-07&ate=2026-12-13";
	private static final long OUTRO = 3;
	private static final long NUMERO_OUTRO = 301;

	private JsonNode secao(String token, String consulta) {
		MvcResult r = get(token, "/api/cliente/indicadores/agenda" + consulta);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	private String acesso() {
		return tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), CLIENTE, "ver", null));
	}

	private void pedido(String id, long deConversa, String erro, String agendaJson, String iniciadoEm) {
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE,
				"INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em, concluido_em, erro, agenda_json) VALUES ('"
						+ id + "', " + deConversa + ", 'real', " + l(iniciadoEm) + ", " + l(iniciadoEm) + ", " + (erro == null ? "NULL" : "'" + erro + "'")
						+ ", "
						+ (agendaJson == null ? "NULL" : "'" + agendaJson + "'") + ")");
	}

	// ---------------------------------------------------------------- período

	@Test
	void qa_ag8_periodo_sem_nenhum_evento_da_tudo_zero_e_percentuais_nulos_sem_dividir_por_zero() {
		JsonNode s = secao(soIndicadores, "?desde=2026-01-05&ate=2026-01-11");

		assertThat(s.get("marcados").get("total").asLong()).isZero();
		assertThat(s.get("fora_do_horario").get("percentual").isNull()).isTrue();
		assertThat(s.get("confirmacao").get("taxa").isNull()).isTrue();
		assertThat(s.get("faltas").get("taxa").isNull()).isTrue();
		assertThat(s.get("recuperados_pela_espera").asLong()).isZero();
		assertThat(s.get("expirados").asLong()).isZero();
	}

	@Test
	void qa_ag8_periodo_invertido_e_datas_malformadas_dao_422_e_nunca_500() {
		String[] ruins = {"desde=2026-12-13&ate=2026-12-07", "desde=2026-13-01&ate=2026-12-07", "desde=abc", "ate=%00", "desde=2026-02-30&ate=2026-03-01",
				"desde=2026-12-07&ate=", "desde=%20&ate=%20", "desde=2026-12-07&desde=2026-12-08", "desde=" + "9".repeat(5000)};
		for (String consulta : ruins) {
			var r = get(soIndicadores, "/api/cliente/indicadores/agenda?" + consulta);
			assertThat(status(r)).as(consulta.length() > 80 ? "enorme" : consulta + " -> " + texto(r)).isBetween(200, 499);
		}
		assertThat(status(get(soIndicadores, "/api/cliente/indicadores/agenda?desde=2026-12-13&ate=2026-12-07"))).isEqualTo(422);
		assertThat(status(get(soIndicadores, "/api/cliente/indicadores/agenda?desde=2026-02-30&ate=2026-03-01"))).isEqualTo(422);
	}

	@Test
	void qa_ag8_periodo_de_exatos_90_dias_passa_e_o_de_91_e_recusado() {
		assertThat(status(get(soIndicadores, "/api/cliente/indicadores/agenda?desde=2026-09-15&ate=2026-12-13"))).isEqualTo(200);
		assertThat(status(get(soIndicadores, "/api/cliente/indicadores/agenda?desde=2026-09-14&ate=2026-12-13"))).isEqualTo(422);
		assertThat(status(get(soIndicadores, "/api/cliente/indicadores/agenda?desde=0001-01-01&ate=9999-12-31"))).isEqualTo(422);
	}

	@Test
	void qa_ag8_desde_no_ultimo_dia_do_calendario_e_no_futuro_nao_estoura() {
		var r = get(soIndicadores, "/api/cliente/indicadores/agenda?desde=9999-12-31");
		assertThat(status(r)).as(texto(r)).isBetween(200, 499);
		var futuro = get(soIndicadores, "/api/cliente/indicadores/agenda?desde=2030-01-01&ate=2030-01-07");
		assertThat(status(futuro)).as(texto(futuro)).isEqualTo(200);
		assertThat(corpo(futuro).get("marcados").get("total").asLong()).isZero();
	}

	@Test
	void qa_ag8_datas_com_digitos_de_outro_alfabeto_ou_espaco_nao_viram_500() {
		for (String consulta : new String[]{"desde=%EF%BC%92%EF%BC%90%EF%BC%92%EF%BC%96-12-07&ate=2026-12-13", "desde=%E0%A5%A8026-12-07",
				"desde=%202026-12-07%20&ate=2026-12-13"}) {
			var r = get(soIndicadores, "/api/cliente/indicadores/agenda?" + consulta);
			assertThat(status(r)).as(consulta + " -> " + texto(r)).isBetween(200, 499);
		}
	}

	@Test
	void qa_ag8_meia_noite_no_fuso_da_agenda_inicio_inclusivo_e_fim_exclusivo() {
		// UTC-3: 00:00 de 07/12 é o primeiro instante da semana; 23:59:59 de 13/12 o último; 06/12 23:59:59 e 14/12 00:00 ficam fora
		compromisso(401, "painel", null, "marcado", "2026-12-20T10:00", "2026-12-20T11:00", "criado|painel|2026-12-07T00:00");
		compromisso(402, "painel", null, "marcado", "2026-12-20T11:00", "2026-12-20T12:00", "criado|painel|2026-12-13T23:59:59");
		compromisso(403, "painel", null, "marcado", "2026-12-20T12:00", "2026-12-20T13:00", "criado|painel|2026-12-06T23:59:59");
		compromisso(404, "painel", null, "marcado", "2026-12-20T13:00", "2026-12-20T14:00", "criado|painel|2026-12-14T00:00");

		JsonNode s = secao(soIndicadores, "?" + SEMANA);

		assertThat(s.get("marcados").get("painel").asLong()).isEqualTo(2);
		// o mesmo instante, visto no dia seguinte
		assertThat(secao(soIndicadores, "?desde=2026-12-14&ate=2026-12-14").get("marcados").get("painel").asLong()).isEqualTo(1);
		assertThat(secao(soIndicadores, "?desde=2026-12-06&ate=2026-12-06").get("marcados").get("painel").asLong()).isEqualTo(1);
	}

	@Test
	void qa_ag8_um_dia_so_tem_dias_igual_a_1_e_a_semana_7() {
		assertThat(secao(soIndicadores, "?desde=2026-12-14&ate=2026-12-14").get("periodo").get("dias").asInt()).isEqualTo(1);
		assertThat(secao(soIndicadores, "?" + SEMANA).get("periodo").get("dias").asInt()).isEqualTo(7);
	}

	@Test
	void qa_ag8_consultar_duas_vezes_da_o_mesmo_e_nao_grava_nada() {
		compromisso(405, "ia", conversa, "marcado", "2026-12-21T10:00", "2026-12-21T11:00", "criado|ia|2026-12-08T22:00");
		String antes = comoSuperusuario(
				"SELECT (SELECT count(*) FROM agenda_evento) || '/' || (SELECT count(*) FROM agenda_compromisso) || '/' || (SELECT count(*) FROM agenda_envio)");

		String a = secao(soIndicadores, "?" + SEMANA).toString();
		String b = secao(soIndicadores, "?" + SEMANA).toString();

		assertThat(b).isEqualTo(a);
		assertThat(comoSuperusuario(
				"SELECT (SELECT count(*) FROM agenda_evento) || '/' || (SELECT count(*) FROM agenda_compromisso) || '/' || (SELECT count(*) FROM agenda_envio)"))
				.isEqualTo(antes);
	}

	// ---------------------------------------------------------------- recuperados, cancelamentos, duplicidade

	@Test
	void qa_ag8_recuperados_pela_espera_nao_duplica_nao_conta_cancelado_depois_nem_aprovado_antes_da_oferta() {
		// 410: oferta e dois aprovados (duplicado): conta uma vez
		compromisso(410, "painel", conversa, "marcado", "2026-12-21T10:00", "2026-12-21T11:00", "criado|painel|2026-12-07T09:00",
				"oferta_da_espera|sistema|2026-12-08T09:00",
				"aprovado|painel|2026-12-08T09:10", "aprovado|painel|2026-12-08T09:11");
		// 411: oferta, aprovado e cancelado depois: não conta
		compromisso(411, "painel", conversa, "cancelado", "2026-12-21T11:00", "2026-12-21T12:00", "criado|painel|2026-12-07T09:00",
				"oferta_da_espera|sistema|2026-12-08T09:00",
				"aprovado|painel|2026-12-08T09:10", "cancelado|painel|2026-12-09T09:00");
		// 412: aprovado antes da oferta (a oferta não o recuperou): não conta
		compromisso(412, "painel", conversa, "marcado", "2026-12-21T12:00", "2026-12-21T13:00", "criado|painel|2026-12-07T09:00",
				"aprovado|painel|2026-12-08T08:00",
				"oferta_da_espera|sistema|2026-12-08T09:00");
		// 413: oferta e aprovado fora do período: não conta
		compromisso(413, "painel", conversa, "marcado", "2026-12-21T13:00", "2026-12-21T14:00", "criado|painel|2026-12-01T09:00",
				"oferta_da_espera|sistema|2026-12-02T09:00",
				"aprovado|painel|2026-12-02T09:10");
		// 414: sem oferta nenhuma: não conta
		compromisso(414, "painel", conversa, "marcado", "2026-12-21T14:00", "2026-12-21T15:00", "criado|painel|2026-12-07T09:00",
				"aprovado|painel|2026-12-08T10:00");

		JsonNode s = secao(soIndicadores, "?" + SEMANA);

		assertThat(s.get("recuperados_pela_espera").asLong()).isEqualTo(1);
	}

	@Test
	void qa_ag8_aprovar_o_pendente_da_ia_duas_vezes_pela_rota_conta_um_marcado_so() {
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE,
				"INSERT INTO agenda_compromisso (id, agenda_id, servico_id, conversa_id, contato_nome, inicio, fim, situacao, origem, pendente_ate, criado_em, atualizado_em) VALUES (420, "
						+ agendaId + ", " + limpeza + ", " + conversa + ", 'Contato 420', " + l("2026-12-22T10:00") + ", " + l("2026-12-22T11:00")
						+ ", 'pendente', 'ia', "
						+ l("2026-12-14T17:30") + ", now(), now())",
				"INSERT INTO agenda_evento (compromisso_id, tipo, origem, de_inicio, em) VALUES (420, 'criado', 'ia', " + l("2026-12-22T10:00") + ", "
						+ l("2026-12-09T09:00") + ")");

		var primeira = pedirFora("POST", "/api/cliente/agenda/compromissos/420/aprovar", responsavel, null);
		var segunda = pedirFora("POST", "/api/cliente/agenda/compromissos/420/aprovar", responsavel, null);

		assertThat(status(primeira)).as(texto(primeira)).isEqualTo(200);
		assertThat(status(segunda)).as(texto(segunda)).isBetween(200, 499);
		JsonNode s = secao(soIndicadores, "?desde=2026-12-14&ate=2026-12-14");
		assertThat(s.get("marcados").get("ia").asLong()).as("aprovado hoje, contado uma vez").isEqualTo(1);
	}

	@Test
	void qa_ag8_cancelar_duas_vezes_pela_rota_conta_um_cancelado_so() {
		compromisso(421, "painel", conversa, "marcado", "2026-12-22T10:00", "2026-12-22T11:00", "criado|painel|2026-12-09T09:00");

		var a = pedirFora("POST", "/api/cliente/agenda/compromissos/421/cancelar", responsavel, "{\"avisar_contato\":false}");
		var b = pedirFora("POST", "/api/cliente/agenda/compromissos/421/cancelar", responsavel, "{\"avisar_contato\":false}");

		assertThat(status(a)).as(texto(a)).isEqualTo(200);
		assertThat(status(b)).isBetween(400, 499);
		assertThat(secao(soIndicadores, "?desde=2026-12-14&ate=2026-12-14").get("cancelados").get("painel").asLong()).isEqualTo(1);
	}

	@Test
	void qa_ag8_marcado_pela_ia_sem_conversa_conta_como_marcado_mas_nunca_como_fora_do_horario() {
		compromisso(422, "ia", null, "marcado", "2026-12-22T10:00", "2026-12-22T11:00", "criado|ia|2026-12-08T23:30");

		JsonNode s = secao(soIndicadores, "?" + SEMANA);

		assertThat(s.get("marcados").get("ia").asLong()).isEqualTo(1);
		assertThat(s.get("fora_do_horario").get("total").asLong()).isZero();
		assertThat(s.get("fora_do_horario").get("percentual").asDouble()).isZero();
	}

	@Test
	void qa_ag8_horario_do_numero_corrompido_ou_vazio_nao_derruba_nem_inventa_fora_do_horario() {
		compromisso(423, "ia", conversa, "marcado", "2026-12-22T10:00", "2026-12-22T11:00", "criado|ia|2026-12-08T23:30");
		for (String horario : new String[]{"'{}'", "'\"texto\"'", "'[]'", "'null'", "'{\"seg\":\"x\"}'", "'{\"seg\":[[\"25:00\",\"99:00\"]]}'"}) {
			PostgresDeTeste.compartilhado().semearComoDono(CLIENTE, "UPDATE atendimento_config SET horario_json = " + horario + " WHERE numero_id = " + NUMERO);

			var r = get(soIndicadores, "/api/cliente/indicadores/agenda?" + SEMANA);

			assertThat(status(r)).as(horario + " " + texto(r)).isEqualTo(200);
			assertThat(corpo(r).get("fora_do_horario").get("total").asLong()).as(horario).isZero();
		}
	}

	// ---------------------------------------------------------------- ocupação sem expediente

	@Test
	void qa_ag8_ocupacao_num_fim_de_semana_sem_expediente_tem_percentual_nulo_e_nao_divide_por_zero() {
		compromisso(430, "painel", conversa, "marcado", "2026-12-12T10:00", "2026-12-12T11:00", "criado|painel|2026-12-08T09:00");
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE,
				"INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo) VALUES (430, " + carla + ", tstzrange(" + l("2026-12-12T10:00")
						+ ", " + l("2026-12-12T11:00") + "))");

		JsonNode s = secao(soIndicadores, "?desde=2026-12-12&ate=2026-12-13");

		JsonNode ocupacao = s.get("ocupacao").get(0);
		assertThat(ocupacao.get("minutos_de_expediente").asLong()).isZero();
		assertThat(ocupacao.get("minutos_ocupados").asLong()).isEqualTo(60);
		assertThat(ocupacao.get("percentual").isNull()).isTrue();
	}

	@Test
	void qa_ag8_ocupacao_de_compromisso_cancelado_nao_conta() {
		compromisso(431, "painel", conversa, "cancelado", "2026-12-15T10:00", "2026-12-15T11:00", "criado|painel|2026-12-08T09:00",
				"cancelado|painel|2026-12-09T09:00");
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE,
				"INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo) VALUES (431, " + carla + ", tstzrange(" + l("2026-12-15T10:00")
						+ ", " + l("2026-12-15T11:00") + "))");

		JsonNode s = secao(soIndicadores, "?desde=2026-12-14&ate=2026-12-18");

		assertThat(s.get("ocupacao").get(0).get("minutos_ocupados").asLong()).isZero();
	}

	// ---------------------------------------------------------------- sem agenda, desativada

	@Test
	void qa_ag8_cliente_com_a_funcao_ligada_e_sem_agenda_criada_responde_404_nos_indicadores_e_zera_o_csv_e_a_situacao() {
		prepararOutroCliente(false);
		// a função liga a agenda padrão; apaga-se para ter o cliente que nunca abriu a agenda
		PostgresDeTeste.compartilhado().semearComoDono(OUTRO, "DELETE FROM agenda WHERE tenant_id = " + OUTRO);
		String token = usuarioDoOutro(390, "sem.agenda", Map.of("atendimento_indicadores", "ver", "agenda", "ver"));

		var r = get(token, "/api/cliente/indicadores/agenda?" + SEMANA);
		var csv = get(token, "/api/cliente/indicadores.csv?" + SEMANA);

		assertThat(status(r)).as(texto(r)).isEqualTo(404);
		assertThat(status(csv)).as(texto(csv)).isEqualTo(200);
		assertThat(new String(csv.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8)).doesNotContain("agenda;");
		String ficha = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), OUTRO, "ver", null));
		var situacao = get(ficha, "/api/cliente/agenda/situacao");
		assertThat(status(situacao)).as(texto(situacao)).isEqualTo(200);
		assertThat(corpo(situacao).get("ligada").asBoolean()).isTrue();
		assertThat(status(get(ficha, "/api/cliente/agenda/uso-da-ia"))).isEqualTo(404);
		var previa = get(usuarioDoOutro(391, "resp.relatorio", Map.of("cliente_relatorio", "ver")), "/api/cliente/relatorios/previa?" + SEMANA);
		assertThat(status(previa)).as(texto(previa)).isEqualTo(200);
		assertThat(corpo(previa).get("conteudo").has("agenda")).isFalse();
	}

	@Test
	void qa_ag8_agenda_desativada_pelo_cliente_mantem_os_indicadores_do_que_ja_aconteceu() {
		compromisso(440, "painel", conversa, "marcado", "2026-12-22T10:00", "2026-12-22T11:00", "criado|painel|2026-12-09T09:00");
		var off = pedirFora("POST", "/api/cliente/agenda/desligar", responsavel, null);
		assertThat(status(off)).as(texto(off)).isEqualTo(200);

		var r = get(soIndicadores, "/api/cliente/indicadores/agenda?" + SEMANA);

		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("marcados").get("painel").asLong()).isEqualTo(1);
		String ficha = acesso();
		var situacao = get(ficha, "/api/cliente/agenda/situacao");
		assertThat(status(situacao)).as(texto(situacao)).isEqualTo(200);
		assertThat(corpo(situacao).get("agenda_ativa").asBoolean()).isFalse();
	}

	@Test
	void qa_ag8_funcao_desligada_a_situacao_diz_so_ligada_false_e_nao_vaza_configuracao() {
		mudarFuncao(false);

		var r = get(acesso(), "/api/cliente/agenda/situacao");

		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).toString()).isEqualTo("{\"ligada\":false}");
		assertThat(status(get(acesso(), "/api/cliente/indicadores/agenda?" + SEMANA))).isEqualTo(404);
		assertThat(status(get(acesso(), "/api/cliente/agenda/uso-da-ia?" + SEMANA))).isEqualTo(404);
	}

	// ---------------------------------------------------------------- isolamento entre clientes

	private void prepararOutroCliente(boolean comAgenda) {
		criarCliente(OUTRO, "Clinica Sintetica C", "ativo");
		PostgresDeTeste.compartilhado().semearComoDono(OUTRO,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (" + NUMERO_OUTRO
						+ ", 'atend-c3-301', 'Recepcao C', '5500000000301', 'conectado', now())",
				"INSERT INTO atendimento_config (numero_id, modo, horario_json, fuso, atualizado_em) VALUES (" + NUMERO_OUTRO + ", 'ia_primeiro', '" + HORARIO
						+ "', 'America/Sao_Paulo', now())");
		var r = pedirFora("PUT", "/api/equipe/clientes/" + OUTRO + "/acessos/agenda", tokenDoDonoDaEquipe(), "{\"ligada\":true,\"motivo\":\"teste da AG8\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		if (comAgenda) {
			String dono = usuarioDoOutro(380, "resp.c", Map.of("cliente_config", "editar", "agenda", "editar", "atendimento_indicadores", "ver"));
			assertThat(status(pedirFora("GET", "/api/cliente/agenda", dono, null))).isEqualTo(200);
			assertThat(status(pedirFora("PUT", "/api/cliente/agenda/configuracao", dono, "{\"expediente\":" + HORARIO + ",\"fuso\":\"America/Sao_Paulo\"}")))
					.isEqualTo(200);
		}
	}

	private String usuarioDoOutro(long id, String login, Map<String, String> funcoes) {
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id + ", '" + login + "', '"
				+ login
				+ "', 'x', false, now(), now())");
		funcoes.forEach((f, n) -> comandos.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + id + ", '" + f + "', '" + n + "')"));
		PostgresDeTeste.compartilhado().semearComoDono(OUTRO, comandos.toArray(String[]::new));
		return tokenDoUsuario(id);
	}

	/** Um compromisso e os eventos dele no cliente C, com tudo o que o B tem: IA fora do horário, painel, falta, confirmação, oferta da espera, ocupação. */
	private void semearMovimentoDoOutro() {
		long agendaC = Long.parseLong(comoSuperusuario("SELECT id FROM agenda WHERE tenant_id = " + OUTRO));
		var s = pedirFora("POST", "/api/cliente/agenda/servicos", usuarioDoOutro(381, "serv.c", Map.of("agenda", "editar", "cliente_config", "editar")),
				"{\"nome\":\"Servico C\",\"duracao_min\":60}");
		assertThat(status(s)).as(texto(s)).isEqualTo(201);
		long servicoC = corpo(s).get("id").asLong();
		PostgresDeTeste.compartilhado().semearComoDono(OUTRO,
				"INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, criada_em) VALUES ("
						+ NUMERO_OUTRO
						+ ", '5500000000302@s.whatsapp.net', NULL, 'individual', 'MODULO', NULL, 'atendimento', true, now())");
		long conversaC = Long.parseLong(comoSuperusuario("SELECT id FROM conversa WHERE tenant_id = " + OUTRO));
		for (int i = 0; i < 5; i++) {
			long id = 900 + i;
			PostgresDeTeste.compartilhado().semearComoDono(OUTRO,
					"INSERT INTO agenda_compromisso (id, agenda_id, servico_id, conversa_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) VALUES ("
							+ id + ", "
							+ agendaC + ", " + servicoC + ", " + conversaC + ", 'Contato C" + i + "', " + l("2026-12-08T10:00") + ", " + l("2026-12-08T11:00")
							+ ", 'faltou', 'ia', now(), now())",
					"INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) VALUES (" + id + ", 'criado', 'ia', " + l("2026-12-08T23:00") + ")",
					"INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) VALUES (" + id + ", 'confirmacao_pedida', 'sistema', " + l("2026-12-07T10:00")
							+ ")",
					"INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) VALUES (" + id + ", 'oferta_da_espera', 'sistema', " + l("2026-12-08T09:00")
							+ ")",
					"INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) VALUES (" + id + ", 'aprovado', 'painel', " + l("2026-12-08T09:30") + ")");
		}
		PostgresDeTeste.compartilhado().semearComoDono(OUTRO,
				"INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em, concluido_em, erro, agenda_json) VALUES ('c1', " + conversaC
						+ ", 'real', "
						+ l("2026-12-10T10:00") + ", " + l("2026-12-10T10:01")
						+ ", NULL, '{\"voltas\":9,\"custo_usd\":5,\"efeitos\":[{\"acao\":\"marcar\",\"simulado\":false}]}')");
		PostgresDeTeste.compartilhado().semearComoDono(OUTRO,
				"INSERT INTO agenda_comando (numero_id, grupo_jid, wa_msg_id, desfecho, voltas, custo_usd, criado_em) VALUES (" + NUMERO_OUTRO
						+ ", 'g@g.us', 'wa-c-1', 'executado', 1, 7, " + l("2026-12-10T10:00") + ")");
	}

	@Test
	void qa_ag8_isolamento_os_numeros_de_um_cliente_nunca_somam_dados_de_outro() {
		compromisso(450, "painel", conversa, "marcado", "2026-12-22T10:00", "2026-12-22T11:00", "criado|painel|2026-12-09T09:00");
		String antes = secao(soIndicadores, "?" + SEMANA).toString();
		prepararOutroCliente(true);
		semearMovimentoDoOutro();

		String depois = secao(soIndicadores, "?" + SEMANA).toString();

		assertThat(depois).isEqualTo(antes);
		// e o outro cliente vê só o dele
		JsonNode c = secao(usuarioDoOutro(382, "ind.c", Map.of("atendimento_indicadores", "ver")), "?" + SEMANA);
		assertThat(c.get("marcados").get("ia").asLong()).isEqualTo(5);
		assertThat(c.get("marcados").get("painel").asLong()).isZero();
		assertThat(c.get("faltas").get("faltas").asLong()).isEqualTo(5);
		assertThat(c.get("recuperados_pela_espera").asLong()).isEqualTo(5);
	}

	@Test
	void qa_ag8_isolamento_uso_da_ia_e_csv_e_situacao_de_um_cliente_nao_trazem_custo_nem_numero_de_outro() {
		pedido("b1", conversa, null, "{\"voltas\":1,\"custo_usd\":0.5,\"efeitos\":[{\"acao\":\"marcar\",\"simulado\":false}]}", "2026-12-10T10:00");
		prepararOutroCliente(true);
		semearMovimentoDoOutro();

		var uso = get(acesso(), "/api/cliente/agenda/uso-da-ia?" + SEMANA);

		assertThat(status(uso)).as(texto(uso)).isEqualTo(200);
		JsonNode u = corpo(uso);
		assertThat(u.get("pedidos_com_ferramentas").asLong()).isEqualTo(1);
		assertThat(u.get("custo_das_marcacoes_usd").asDouble()).isEqualTo(0.5);
		assertThat(u.has("comandos")).as("o comando de C não aparece em B").isFalse();
		var situacao = get(acesso(), "/api/cliente/agenda/situacao");
		assertThat(corpo(situacao).toString()).doesNotContain("5500000000301").doesNotContain("atend-c3-301").doesNotContain("Servico C");
		var csv = get(soIndicadores, "/api/cliente/indicadores.csv?" + SEMANA);
		assertThat(new String(csv.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8)).doesNotContain("Recepcao C");
	}

	@Test
	void qa_ag8_o_acesso_aberto_a_um_cliente_nao_le_a_agenda_do_outro() {
		prepararOutroCliente(true);
		semearMovimentoDoOutro();
		compromisso(451, "painel", conversa, "marcado", "2026-12-22T10:00", "2026-12-22T11:00", "criado|painel|2026-12-09T09:00");

		String doB = acesso();

		JsonNode s = secao(doB, "?" + SEMANA);
		assertThat(s.get("marcados").get("ia").asLong()).isZero();
		assertThat(s.get("marcados").get("painel").asLong()).isEqualTo(1);
	}

	@Test
	void qa_ag8_isolamento_o_relatorio_e_as_rotas_por_id_de_um_cliente_nao_enxergam_o_movimento_nem_os_ids_de_outro() {
		prepararOutroCliente(true);
		semearMovimentoDoOutro();

		var previa = get(responsavel, "/api/cliente/relatorios/previa?" + SEMANA);
		assertThat(status(previa)).as(texto(previa)).isEqualTo(200);
		assertThat(corpo(previa).get("conteudo").has("agenda")).as("B nao teve movimento: o bloco de C nao vaza").isFalse();
		JsonNode s = secao(soIndicadores, "?" + SEMANA);
		assertThat(s.get("marcados").get("total").asLong()).isZero();
		assertThat(s.get("recuperados_pela_espera").asLong()).isZero();
		assertThat(s.get("faltas").get("faltas").asLong()).isZero();
		for (String acao : new String[]{"", "/aprovar", "/cancelar", "/confirmar", "/falta", "/atendido"}) {
			var r = "".equals(acao) ? get(responsavel, "/api/cliente/agenda/compromissos/900")
					: pedirFora("POST", "/api/cliente/agenda/compromissos/900" + acao, responsavel, "{\"avisar_contato\":false}");
			assertThat(status(r)).as("id de outro cliente em " + acao + ": " + texto(r)).isEqualTo(404);
		}
	}

	@Test
	void qa_ag8_fuso_da_agenda_com_meia_hora_de_diferenca_corta_o_dia_na_meia_noite_local() {
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE, "UPDATE agenda SET fuso = 'Asia/Kolkata' WHERE id = " + agendaId);
		String[][] eventos = {{"501", "2026-12-06 18:30:00+00"}, {"502", "2026-12-13 18:29:59+00"}, {"503", "2026-12-06 18:29:59+00"},
				{"504", "2026-12-13 18:30:00+00"}};
		for (String[] e : eventos) {
			PostgresDeTeste.compartilhado().semearComoDono(CLIENTE,
					"INSERT INTO agenda_compromisso (id, agenda_id, servico_id, conversa_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) VALUES ("
							+ e[0] + ", "
							+ agendaId + ", " + limpeza + ", NULL, 'Contato " + e[0]
							+ "', '2026-12-30 10:00+00', '2026-12-30 11:00+00', 'marcado', 'painel', now(), now())",
					"INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) VALUES (" + e[0] + ", 'criado', 'painel', '" + e[1] + "')");
		}

		JsonNode s = secao(soIndicadores, "?" + SEMANA);

		assertThat(s.get("marcados").get("painel").asLong()).isEqualTo(2);
	}

	// ---------------------------------------------------------------- permissão

	@Test
	void qa_ag8_permissoes_das_tres_rotas_para_a_sessao_do_cliente_de_cada_perfil() {
		String recepcao = usuario(293, "recepcao.b", Map.of("agenda", "ver"));
		String semNada = usuario(294, "nada.b", Map.of("atendimento_conversas", "ver"));
		String editor = usuario(295, "editor.b", Map.of("atendimento_indicadores", "ver", "agenda", "editar"));
		String[] rotas = {"/api/cliente/indicadores/agenda?" + SEMANA, "/api/cliente/agenda/situacao", "/api/cliente/agenda/uso-da-ia?" + SEMANA};

		assertThat(status(get(recepcao, rotas[0]))).as("recepção sem indicadores").isEqualTo(403);
		assertThat(status(get(semNada, rotas[0]))).isEqualTo(403);
		assertThat(status(get(editor, rotas[0]))).isEqualTo(200);
		assertThat(status(get(soIndicadores, rotas[0]))).isEqualTo(200);
		for (String token : new String[]{recepcao, editor, responsavel, soIndicadores, semNada}) {
			assertThat(status(get(token, rotas[1]))).as("situação só pela ficha").isEqualTo(403);
			assertThat(status(get(token, rotas[2]))).as("custo em dólar nunca ao cliente").isEqualTo(403);
		}
		for (String rota : rotas) {
			assertThat(status(get("", rota))).as(rota + " sem token").isEqualTo(401);
			assertThat(status(get("lixo.lixo.lixo", rota))).as(rota + " token de lixo").isEqualTo(401);
		}
	}

	@Test
	void qa_ag8_token_vencido_e_recusado_e_o_acesso_da_equipe_so_vale_para_o_cliente_dele() {
		String acesso = acesso();
		relogio.avancar(Duration.ofHours(25));

		assertThat(status(get(acesso, "/api/cliente/agenda/situacao"))).isEqualTo(401);
		assertThat(status(get(soIndicadores, "/api/cliente/indicadores/agenda?" + SEMANA))).isEqualTo(401);
	}

	@Test
	void qa_ag8_acesso_so_de_leitura_da_ficha_le_a_agenda_mas_nao_altera_nada() {
		String leitura = acesso();

		assertThat(status(get(leitura, "/api/cliente/agenda/situacao"))).isEqualTo(200);
		var escrita = pedirFora("PUT", "/api/cliente/agenda/configuracao", leitura, "{\"expediente\":" + HORARIO + ",\"fuso\":\"America/Sao_Paulo\"}");
		assertThat(status(escrita)).as("modo ver não edita: " + texto(escrita)).isIn(403, 409);
		var liga = pedirFora("POST", "/api/cliente/agenda/desligar", leitura, null);
		assertThat(status(liga)).as(texto(liga)).isIn(403, 409);
	}

	// ---------------------------------------------------------------- custo da IA

	@Test
	void qa_ag8_uso_da_ia_sem_pedido_nenhum_nao_divide_por_zero() {
		var r = get(acesso(), "/api/cliente/agenda/uso-da-ia?desde=2026-01-05&ate=2026-01-11");

		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		JsonNode u = corpo(r);
		assertThat(u.get("pedidos_com_ferramentas").asLong()).isZero();
		assertThat(u.get("voltas_por_pedido").get("media").isNull()).isTrue();
		assertThat(u.get("voltas_por_pedido").get("p90").isNull()).isTrue();
		assertThat(u.get("custo_por_marcacao_usd").isNull()).isTrue();
		assertThat(u.get("custo_das_marcacoes_usd").asDouble()).isZero();
		assertThat(u.has("comandos")).isFalse();
	}

	@Test
	void qa_ag8_custo_zero_ausente_nulo_ou_texto_nao_estoura_e_marcacao_de_custo_zero_da_zero_e_nao_nulo() {
		pedido("z1", conversa, null, "{\"voltas\":1,\"custo_usd\":0,\"efeitos\":[{\"acao\":\"marcar\",\"simulado\":false}]}", "2026-12-10T10:00");
		pedido("z2", conversa, null, "{\"voltas\":1,\"efeitos\":[{\"acao\":\"marcar\",\"simulado\":false}]}", "2026-12-10T10:01");
		pedido("z3", conversa, null, "{\"voltas\":1,\"custo_usd\":null,\"efeitos\":[{\"acao\":\"marcar\",\"simulado\":false}]}", "2026-12-10T10:02");
		pedido("z4", conversa, null, "{\"voltas\":\"x\",\"custo_usd\":\"abc\",\"efeitos\":[{\"acao\":\"marcar\",\"simulado\":false}]}", "2026-12-10T10:03");

		var r = get(acesso(), "/api/cliente/agenda/uso-da-ia?" + SEMANA);

		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		JsonNode u = corpo(r);
		assertThat(u.get("marcacoes_pela_ia").asLong()).isEqualTo(4);
		assertThat(u.get("custo_das_marcacoes_usd").asDouble()).isZero();
		assertThat(u.get("custo_por_marcacao_usd").asDouble()).isZero();
	}

	@Test
	void qa_ag8_json_quebrado_vazio_ou_de_outro_formato_no_agenda_json_nao_derruba_o_quadro() {
		pedido("j1", conversa, null, "{", "2026-12-10T10:00");
		pedido("j2", conversa, null, "", "2026-12-10T10:01");
		pedido("j3", conversa, null, "[]", "2026-12-10T10:02");
		pedido("j4", conversa, null, "\"texto\"", "2026-12-10T10:03");
		pedido("j5", conversa, null, "null", "2026-12-10T10:04");
		pedido("j6", conversa, null, "{\"voltas\":-3,\"efeitos\":\"nao-e-lista\"}", "2026-12-10T10:05");
		pedido("j7", conversa, null, "{\"voltas\":99999999999999,\"custo_usd\":1e400,\"efeitos\":[null,1,\"a\",{\"acao\":5}]}", "2026-12-10T10:06");

		var r = get(acesso(), "/api/cliente/agenda/uso-da-ia?" + SEMANA);

		assertThat(status(r)).as(texto(r)).isEqualTo(200);
	}

	@Test
	void qa_ag8_efeito_marcar_dobrado_no_mesmo_pedido_divide_o_custo_pelas_marcacoes_e_o_simulado_nao_conta() {
		pedido("m1", conversa, null,
				"{\"voltas\":2,\"custo_usd\":0.30,\"efeitos\":[{\"acao\":\"marcar\",\"simulado\":false},{\"acao\":\"marcar\",\"simulado\":false},{\"acao\":\"marcar\",\"simulado\":true},"
						+ "{\"acao\":\"cancelar\",\"simulado\":false}]}",
				"2026-12-10T10:00");

		JsonNode u = corpo(get(acesso(), "/api/cliente/agenda/uso-da-ia?" + SEMANA));

		assertThat(u.get("marcacoes_pela_ia").asLong()).isEqualTo(2);
		assertThat(u.get("custo_por_marcacao_usd").asDouble()).isEqualTo(0.15);
	}

	@Test
	void qa_ag8_p90_com_dez_pedidos_e_o_nono_valor_e_com_um_so_e_ele_mesmo() {
		for (int i = 1; i <= 10; i++) {
			pedido("v" + i, conversa, null, "{\"voltas\":" + i + ",\"custo_usd\":0,\"efeitos\":[]}",
					"2026-12-10T10:0" + (i - 1 == 9 ? "9" : String.valueOf(i - 1)));
		}

		JsonNode u = corpo(get(acesso(), "/api/cliente/agenda/uso-da-ia?" + SEMANA));

		assertThat(u.get("voltas_por_pedido").get("p90").asInt()).isEqualTo(9);
		assertThat(u.get("voltas_por_pedido").get("media").asDouble()).isEqualTo(5.5);
	}

	@Test
	void qa_ag8_pedido_nas_bordas_do_periodo_e_de_outro_periodo_so_conta_no_dele() {
		pedido("e1", conversa, null, "{\"voltas\":1,\"custo_usd\":1,\"efeitos\":[]}", "2026-12-07T00:00");
		pedido("e2", conversa, null, "{\"voltas\":1,\"custo_usd\":1,\"efeitos\":[]}", "2026-12-06T23:59:59");
		pedido("e3", conversa, null, "{\"voltas\":1,\"custo_usd\":1,\"efeitos\":[]}", "2026-12-14T00:00");
		pedido("e4", conversa, null, "{\"voltas\":1,\"custo_usd\":1,\"efeitos\":[]}", "2026-12-13T23:59:59");

		JsonNode u = corpo(get(acesso(), "/api/cliente/agenda/uso-da-ia?" + SEMANA));

		assertThat(u.get("pedidos_com_ferramentas").asLong()).isEqualTo(2);
	}

	@Test
	void qa_ag8_comandos_do_grupo_com_custo_zero_dao_zero_por_comando_e_sem_comandos_o_campo_some() {
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE,
				"INSERT INTO agenda_comando (numero_id, grupo_jid, wa_msg_id, desfecho, voltas, custo_usd, criado_em) VALUES (" + NUMERO
						+ ", 'g@g.us', 'wa-1', 'executado', 1, 0, "
						+ l("2026-12-10T10:00") + ")",
				"INSERT INTO agenda_comando (numero_id, grupo_jid, wa_msg_id, desfecho, voltas, custo_usd, criado_em) VALUES (" + NUMERO
						+ ", 'g@g.us', 'wa-2', 'erro', 0, 0, "
						+ l("2026-12-10T10:01") + ")",
				"INSERT INTO agenda_comando (numero_id, grupo_jid, wa_msg_id, desfecho, voltas, custo_usd, criado_em) VALUES (" + NUMERO
						+ ", 'g@g.us', 'wa-3', 'executado', 1, 0.3, "
						+ l("2026-12-10T10:02") + ")");

		JsonNode u = corpo(get(acesso(), "/api/cliente/agenda/uso-da-ia?" + SEMANA));

		assertThat(u.get("comandos").get("total").asLong()).isEqualTo(3);
		assertThat(u.get("comandos").get("custo_usd").asDouble()).isEqualTo(0.3);
		assertThat(u.get("comandos").get("custo_por_comando_usd").asDouble()).isEqualTo(0.1);
		assertThat(corpo(get(acesso(), "/api/cliente/agenda/uso-da-ia?desde=2026-12-14&ate=2026-12-14")).has("comandos")).isFalse();
	}

	@Test
	void qa_ag8_uso_da_ia_nao_traz_texto_do_contato_nem_telefone() {
		pedido("t1", conversa, null,
				"{\"voltas\":1,\"custo_usd\":1,\"efeitos\":[{\"acao\":\"marcar\",\"simulado\":false,\"contato\":\"Contato 5542999990001\"}]}",
				"2026-12-10T10:00");

		var r = get(acesso(), "/api/cliente/agenda/uso-da-ia?" + SEMANA);

		assertThat(texto(r)).doesNotContain("5542999990001").doesNotContain("Contato");
	}

	// ---------------------------------------------------------------- CSV hostil e unicode

	private static List<List<String>> lerCsv(String texto) {
		var linhas = new ArrayList<List<String>>();
		var campos = new ArrayList<String>();
		var atual = new StringBuilder();
		boolean aspas = false;
		for (int i = 0; i < texto.length(); i++) {
			char c = texto.charAt(i);
			if (aspas) {
				if (c == '"' && i + 1 < texto.length() && texto.charAt(i + 1) == '"') {
					atual.append('"');
					i++;
				}
				else if (c == '"') {
					aspas = false;
				}
				else {
					atual.append(c);
				}
			}
			else if (c == '"') {
				aspas = true;
			}
			else if (c == ';') {
				campos.add(atual.toString());
				atual.setLength(0);
			}
			else if (c == '\r' && i + 1 < texto.length() && texto.charAt(i + 1) == '\n') {
				campos.add(atual.toString());
				atual.setLength(0);
				linhas.add(new ArrayList<>(campos));
				campos.clear();
				i++;
			}
			else {
				atual.append(c);
			}
		}
		return linhas;
	}

	private List<List<String>> csvDaAgenda() {
		var r = get(soIndicadores, "/api/cliente/indicadores.csv?" + SEMANA);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		String csv = new String(r.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
		return lerCsv(csv).stream().filter(l -> !l.isEmpty() && l.get(0).equals("agenda")).toList();
	}

	@Test
	void qa_ag8_csv_com_nome_de_profissional_com_ponto_e_virgula_aspas_e_quebra_de_linha_continua_com_4_campos_por_linha() {
		String nome = "Dra. \"Ana\"; Silva\nSegunda linha";
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE, "UPDATE agenda_recurso SET nome = '" + nome.replace("'", "''") + "' WHERE id = " + carla);

		var linhas = csvDaAgenda();

		assertThat(linhas).isNotEmpty().allSatisfy(l -> assertThat(l).hasSize(4));
		assertThat(linhas).anySatisfy(l -> assertThat(l.get(2)).isEqualTo(nome));
	}

	@Test
	void qa_ag8_csv_com_nome_de_profissional_que_parece_formula_sai_com_apostrofo() {
		for (String perigoso : new String[]{"=HYPERLINK(\"http://x\")", "+1+1", "-2+3", "@SOMA(1)", "\tcmd", "=1;2"}) {
			PostgresDeTeste.compartilhado().semearComoDono(CLIENTE,
					"UPDATE agenda_recurso SET nome = '" + perigoso.replace("'", "''") + "' WHERE id = " + carla);

			var linhas = csvDaAgenda();

			var nomes = linhas.stream().filter(l -> l.get(1).startsWith("ocupacao_")).map(l -> l.get(2)).distinct().toList();
			assertThat(nomes).as(perigoso).hasSize(1);
			assertThat(nomes.getFirst()).as(perigoso).startsWith("'").isEqualTo("'" + perigoso);
			assertThat(linhas).as(perigoso).allSatisfy(l -> assertThat(l).hasSize(4));
		}
	}

	@Test
	void qa_ag8_csv_e_json_com_unicode_no_nome_voltam_intactos_em_utf8() {
		String nome = "Dra. Zoë 日本語 😀 ‮evil";
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE, "UPDATE agenda_recurso SET nome = '" + nome + "' WHERE id = " + carla);

		var linhas = csvDaAgenda();
		JsonNode s = secao(soIndicadores, "?" + SEMANA);

		assertThat(linhas).anySatisfy(l -> assertThat(l.get(2)).isEqualTo(nome));
		assertThat(s.get("ocupacao").get(0).get("nome").asString()).isEqualTo(nome);
	}

	@Test
	void qa_ag8_csv_sem_nenhum_profissional_ativo_ainda_tem_a_tabela_de_agenda_inteira_com_valores_numericos() {
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE, "UPDATE agenda_recurso SET ativo = false WHERE id = " + carla);

		var linhas = csvDaAgenda();

		assertThat(linhas).isNotEmpty().allSatisfy(l -> assertThat(l).hasSize(4));
		assertThat(linhas.stream().filter(l -> l.get(1).startsWith("ocupacao_"))).isEmpty();
		assertThat(linhas).anySatisfy(l -> assertThat(l).containsExactly("agenda", "marcados", "ia", "0"));
	}
}
