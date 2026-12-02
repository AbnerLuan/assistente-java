package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import tools.jackson.databind.JsonNode;

/**
 * QA da AG3 (calendário da agenda): tentativas de quebrar as rotas por HTTP. Passado, fuso (Manaus, horário de verão), concorrência de marcar e de mover, transições inválidas, aviso ao cancelar
 * (duas vezes, em paralelo, Evolution falsa fora do ar), isolamento, papéis, períodos de leitura, bloqueio por cima de compromissos, contato (telefone e unicode) e corpos vazios ou malformados
 * (nunca 5xx). Evolution só a falsa no loopback; dados sintéticos.
 */
class QaCalendarioDaAgendaTest extends BaseDoCalendario {

	private static final String SEXTA = "2026-10-16";

	private static String loc(MvcResult r) {
		return corpo(r).get("detail").get(0).get("loc").toString();
	}

	private long contagem(String tabela) {
		return Long.parseLong(comoSuperusuario("SELECT count(*) FROM " + tabela + " WHERE tenant_id = 2"));
	}

	private String situacao(long id) {
		return comoSuperusuario("SELECT situacao FROM agenda_compromisso WHERE id = " + id);
	}

	private String inicioUtc(long id) {
		return comoSuperusuario("SELECT to_char(inicio AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI') FROM agenda_compromisso WHERE id = " + id);
	}

	private void trocarFuso(String fuso) {
		var r = pedirFora("PUT", B + "/configuracao", responsavel, "{\"fuso\":\"" + fuso + "\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
	}

	private static void erro4xx(MvcResult r, String contexto) {
		assertThat(status(r)).as(contexto + " -> " + texto(r)).isBetween(400, 499);
	}

	/** Dispara n chamadas ao mesmo tempo (partida por trava) e devolve as respostas. */
	private List<MvcResult> emParalelo(int n, java.util.function.IntFunction<MvcResult> chamada) throws Exception {
		var partida = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(n);
		try {
			var futuros = new ArrayList<Future<MvcResult>>();
			for (int i = 0; i < n; i++) {
				int k = i;
				futuros.add(pool.submit(() -> {
					partida.await();
					return chamada.apply(k);
				}));
			}
			partida.countDown();
			var respostas = new ArrayList<MvcResult>();
			for (var f : futuros) {
				respostas.add(f.get(120, TimeUnit.SECONDS));
			}
			return respostas;
		}
		finally {
			pool.shutdownNow();
		}
	}

	// --- passado e fuso ---

	@Test
	void qa_cag3_marcar_no_passado_e_422_em_body_inicio_e_nada_grava() {
		for (String passado : List.of("2026-10-15T10:00", "2026-10-15T14:00", "2026-10-14T10:00", "2020-01-06T10:00", "0001-01-01T00:00")) {
			var r = post(recepcao, "/compromissos", corpoDeMarcar(limpeza, passado, "Ana Teste"));
			assertThat(status(r)).as(passado + " -> " + texto(r)).isEqualTo(422);
			assertThat(loc(r)).as(passado).isEqualTo("[\"body\",\"inicio\"]");
		}
		assertThat(contagem("agenda_compromisso")).isZero();
		assertThat(contagem("agenda_ocupacao")).isZero();
	}

	@Test
	void qa_cag3_mover_para_o_passado_e_422_e_o_original_fica_intacto() {
		long id = marcar(SEXTA + "T10:00", "Ana Teste").get("id").asLong();
		var antes = inicioUtc(id);
		var r = post(recepcao, "/compromissos/" + id + "/mover", "{\"inicio\":\"2026-10-15T09:00\",\"encaixe\":false}");
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		assertThat(loc(r)).isEqualTo("[\"body\",\"inicio\"]");
		assertThat(inicioUtc(id)).isEqualTo(antes);
		assertThat(contagem("agenda_ocupacao")).isEqualTo(1);
	}

	@Test
	void qa_cag3_hora_inexistente_no_verao_em_mover_previa_e_bloqueio_e_422_no_campo() {
		trocarFuso("America/New_York");
		long id = marcar("2027-03-15T10:00", "Ana Teste").get("id").asLong();
		var mover = post(recepcao, "/compromissos/" + id + "/mover", "{\"inicio\":\"2027-03-14T02:30\",\"encaixe\":false}");
		assertThat(status(mover)).as(texto(mover)).isEqualTo(422);
		assertThat(loc(mover)).isEqualTo("[\"body\",\"inicio\"]");
		var previa = post(recepcao, "/compromissos/previa", corpoDeMarcar(limpeza, "2027-03-14T02:15", "Bia Teste"));
		assertThat(status(previa)).as(texto(previa)).isEqualTo(422);
		var ambigua = post(recepcao, "/compromissos/" + id + "/mover", "{\"inicio\":\"2026-11-01T01:30\",\"encaixe\":false}");
		assertThat(status(ambigua)).as(texto(ambigua)).isEqualTo(422);
		var bloqueioNoBuraco = post(recepcao, "/bloqueios",
				"{\"recurso_id\":null,\"dia_inteiro\":false,\"de\":\"2027-03-14\",\"inicio\":\"02:00\",\"fim\":\"03:30\",\"motivo\":\"\"}");
		assertThat(status(bloqueioNoBuraco)).as(texto(bloqueioNoBuraco)).isEqualTo(422);
		assertThat(loc(bloqueioNoBuraco)).isEqualTo("[\"body\",\"inicio\"]");
		// dia inteiro na virada do horário de verão (23 h) vale: 00:00 do dia até 00:00 do seguinte
		var diaInteiro = post(recepcao, "/bloqueios",
				"{\"recurso_id\":null,\"dia_inteiro\":true,\"de\":\"2027-03-14\",\"ate\":\"2027-03-14\",\"motivo\":\"\"}");
		assertThat(status(diaInteiro)).as(texto(diaInteiro)).isEqualTo(201);
		assertThat(corpo(diaInteiro).get("inicio").asString()).isEqualTo("2027-03-14T00:00:00-05:00");
		assertThat(corpo(diaInteiro).get("fim").asString()).isEqualTo("2027-03-15T00:00:00-04:00");
		assertThat(contagem("agenda_compromisso")).isEqualTo(1);
	}

	@Test
	void qa_cag3_dia_inteiro_em_data_cuja_meia_noite_nao_existe_no_fuso_nunca_e_500() {
		// America/Sao_Paulo tinha o verão começando à meia-noite (04/11/2018): o dia começa às 01:00
		var r = post(recepcao, "/bloqueios", "{\"recurso_id\":null,\"dia_inteiro\":true,\"de\":\"2018-11-04\",\"ate\":\"2018-11-04\",\"motivo\":\"\"}");
		assertThat(status(r)).as(texto(r)).isLessThan(500);
	}

	@Test
	void qa_cag3_manaus_o_dia_local_manda_na_lista_e_na_borda_da_meia_noite() {
		trocarFuso("America/Manaus");
		long tarde = marcar(SEXTA + "T23:30", "Noite Teste").get("id").asLong(); // 03:30Z do dia 17
		long cedo = marcar("2026-10-17T01:00", "Madrugada Teste").get("id").asLong();
		assertThat(inicioUtc(tarde)).isEqualTo("2026-10-17T03:30");
		var dia16 = corpo(get(soVer, "/compromissos?de=" + SEXTA + "&ate=" + SEXTA));
		assertThat(dia16).hasSize(1);
		assertThat(dia16.get(0).get("id").asLong()).isEqualTo(tarde);
		assertThat(dia16.get(0).get("data_local").asString()).isEqualTo(SEXTA);
		assertThat(dia16.get(0).get("hora_local").asString()).isEqualTo("23:30");
		var dia17 = corpo(get(soVer, "/compromissos?de=2026-10-17&ate=2026-10-17"));
		assertThat(dia17).extracting(c -> c.get("id").asLong()).contains(cedo);
		// mover em Manaus grava o instante de Manaus
		var mover = post(recepcao, "/compromissos/" + cedo + "/mover", "{\"inicio\":\"2026-10-19T09:00\",\"encaixe\":false}");
		assertThat(status(mover)).as(texto(mover)).isEqualTo(200);
		assertThat(inicioUtc(cedo)).isEqualTo("2026-10-19T13:00");
		assertThat(corpo(mover).get("inicio").asString()).isEqualTo("2026-10-19T09:00:00-04:00");
	}

	// --- horário ocupado, concorrência ---

	@Test
	void qa_cag3_oito_threads_marcando_o_mesmo_horario_so_uma_marca_e_as_outras_409_com_conflitos() throws Exception {
		var respostas = emParalelo(8, i -> post(recepcao, "/compromissos", corpoDeMarcar(limpeza, SEXTA + "T10:00", "Pessoa " + i)));
		var codigos = respostas.stream().map(r -> status(r)).toList();
		assertThat(codigos.stream().filter(c -> c == 201).count()).as(codigos.toString()).isEqualTo(1);
		assertThat(codigos.stream().filter(c -> c == 409).count()).as(codigos.toString()).isEqualTo(7);
		for (var r : respostas) {
			if (status(r) == 409) {
				var c = corpo(r);
				assertThat(c.get("codigo").asString()).isEqualTo("horario_ocupado");
				assertThat(c.get("conflitos")).as("conflitos no 409: " + texto(r)).isNotEmpty();
				assertThat(c.get("conflitos").get(0).get("recurso_nome").asString()).isNotBlank();
			}
		}
		assertThat(contagem("agenda_compromisso")).isEqualTo(1);
		assertThat(contagem("agenda_ocupacao")).isEqualTo(1);
		assertThat(livres(SEXTA)).doesNotContain("10:00");
	}

	@Test
	void qa_cag3_oito_threads_movendo_para_o_mesmo_horario_so_um_move_e_os_outros_ficam_onde_estavam() throws Exception {
		var ids = new ArrayList<Long>();
		for (int h = 9; h <= 16; h++) {
			ids.add(marcar(SEXTA + "T" + String.format("%02d", h) + ":00", "Fila " + h).get("id").asLong());
		}
		var antes = ids.stream().map(this::inicioUtc).toList();
		var respostas = emParalelo(8,
				i -> post(recepcao, "/compromissos/" + ids.get(i) + "/mover", "{\"inicio\":\"" + SEXTA + "T17:00\",\"encaixe\":false}"));
		var codigos = respostas.stream().map(r -> status(r)).toList();
		assertThat(codigos.stream().filter(c -> c == 200).count()).as(codigos.toString()).isEqualTo(1);
		assertThat(codigos.stream().filter(c -> c == 409).count()).as(codigos.toString()).isEqualTo(7);
		for (var r : respostas) {
			if (status(r) == 409) {
				assertThat(corpo(r).get("conflitos")).as(texto(r)).isNotEmpty();
			}
		}
		int movidos = 0;
		for (int i = 0; i < 8; i++) {
			if (!inicioUtc(ids.get(i)).equals(antes.get(i))) {
				movidos++;
			}
		}
		assertThat(movidos).isEqualTo(1);
		assertThat(comoSuperusuario("SELECT count(*) FROM agenda_compromisso WHERE tenant_id = 2 AND inicio = '2026-10-16 20:00:00+00'")).isEqualTo("1");
		assertThat(contagem("agenda_ocupacao")).isEqualTo(8);
	}

	@Test
	void qa_cag3_mover_para_o_mesmo_horario_nao_conflita_consigo_mesmo_nem_duplica_a_ocupacao() {
		long id = marcar(SEXTA + "T10:00", "Ana Teste").get("id").asLong();
		var r = post(recepcao, "/compromissos/" + id + "/mover", "{\"inicio\":\"" + SEXTA + "T10:00\",\"encaixe\":false}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("hora_local").asString()).isEqualTo("10:00");
		assertThat(contagem("agenda_ocupacao")).isEqualTo(1);
		assertThat(contagem("agenda_compromisso")).isEqualTo(1);
		assertThat(situacao(id)).isEqualTo("marcado");
		var previa = post(recepcao, "/compromissos/previa",
				"{\"servico_id\":" + limpeza + ",\"inicio\":\"" + SEXTA
						+ "T10:00\",\"recursos\":{},\"contato\":{\"nome\":\"Ana\"},\"observacao\":\"\",\"encaixe\":false,\"compromisso_id\":"
						+ id + "}");
		assertThat(status(previa)).as(texto(previa)).isEqualTo(200);
		assertThat(corpo(previa).get("conflitos")).as("a prévia de mover ignora o próprio compromisso").isEmpty();
	}

	@Test
	void qa_cag3_mover_para_horario_parcialmente_sobreposto_e_409_e_o_original_fica() {
		long a = marcar(SEXTA + "T10:00", "Ana Teste").get("id").asLong();
		long b = marcar(SEXTA + "T13:00", "Bia Teste").get("id").asLong();
		var r = post(recepcao, "/compromissos/" + b + "/mover", "{\"inicio\":\"" + SEXTA + "T10:30\",\"encaixe\":false}");
		assertThat(status(r)).as(texto(r)).isEqualTo(409);
		assertThat(corpo(r).get("conflitos").get(0).get("compromisso_id").asLong()).isEqualTo(a);
		assertThat(inicioUtc(b)).isEqualTo("2026-10-16T16:00");
		// encaixe força, e os dois ficam
		var encaixe = post(recepcao, "/compromissos/" + b + "/mover", "{\"inicio\":\"" + SEXTA + "T10:30\",\"encaixe\":true}");
		assertThat(status(encaixe)).as(texto(encaixe)).isEqualTo(200);
		assertThat(corpo(encaixe).get("encaixe").asBoolean()).isTrue();
		assertThat(situacao(a)).isEqualTo("marcado");
	}

	// --- transições ---

	@Test
	void qa_cag3_transicoes_invalidas_pelas_rotas_sao_409_e_nada_muda() {
		long futuro = marcar(SEXTA + "T10:00", "Ana Teste").get("id").asLong();
		for (String acao : List.of("atendido", "falta", "aprovar")) {
			var r = post(recepcao, "/compromissos/" + futuro + "/" + acao, null);
			assertThat(status(r)).as(acao + " " + texto(r)).isEqualTo(409);
			assertThat(corpo(r).get("codigo").asString()).isEqualTo("transicao_invalida");
		}
		assertThat(status(post(recepcao, "/compromissos/" + futuro + "/confirmar", null))).isEqualTo(200);
		assertThat(status(post(recepcao, "/compromissos/" + futuro + "/confirmar", null))).as("confirmar confirmado").isEqualTo(409);
		assertThat(status(post(recepcao, "/compromissos/" + futuro + "/atendido", null))).as("atendido no futuro, confirmado").isEqualTo(409);
		assertThat(status(post(recepcao, "/compromissos/" + futuro + "/falta", null))).as("falta antes do início, confirmado").isEqualTo(409);
		assertThat(situacao(futuro)).isEqualTo("confirmado");
		assertThat(status(post(recepcao, "/compromissos/" + futuro + "/cancelar", "{\"avisar_contato\":false}"))).isEqualTo(200);
		assertThat(status(post(recepcao, "/compromissos/" + futuro + "/cancelar", "{\"avisar_contato\":false}"))).as("cancelar cancelado").isEqualTo(409);
		assertThat(status(post(recepcao, "/compromissos/" + futuro + "/confirmar", null))).as("confirmar cancelado").isEqualTo(409);
		assertThat(situacao(futuro)).isEqualTo("cancelado");
		assertThat(contagem("agenda_ocupacao")).isZero();
	}

	@Test
	void qa_cag3_cancelar_duas_vezes_em_paralelo_cancela_uma_vez_e_o_aviso_sai_uma_so() throws Exception {
		long conversa = conversa(JID_ANA, "Zoë 🙂 Ünï");
		long id = corpo(post(recepcao, "/compromissos", "{\"servico_id\":" + limpeza + ",\"inicio\":\"" + SEXTA
				+ "T10:00\",\"recursos\":{},\"contato\":{\"conversa_id\":" + conversa + "},\"observacao\":\"nota privada\",\"encaixe\":false}")).get("id")
				.asLong();
		var respostas = emParalelo(4, i -> post(i % 2 == 0 ? recepcao : responsavel, "/compromissos/" + id + "/cancelar", "{\"avisar_contato\":true}"));
		var codigos = respostas.stream().map(r -> status(r)).toList();
		assertThat(codigos.stream().filter(c -> c == 200).count()).as(codigos.toString()).isEqualTo(1);
		assertThat(codigos.stream().filter(c -> c == 409).count()).as(codigos.toString()).isEqualTo(3);
		var textos = evo.chamadas("sendtext").stream().map(p -> JSON.readTree(p.corpo()).get("text").asString()).toList();
		assertThat(textos).as("uma mensagem só").hasSize(1);
		assertThat(textos.getFirst()).contains("Zoë 🙂 Ünï").doesNotContain("nota privada");
		assertThat(comoSuperusuario("SELECT count(*) FROM atendimento_envio_painel WHERE chave = 'agenda-cancelado-" + id + "'")).isEqualTo("1");
		assertThat(comoSuperusuario("SELECT count(*) FROM mensagem_enviada WHERE conversa_id = " + conversa)).isEqualTo("1");
	}

	@Test
	void qa_cag3_evolution_fora_do_ar_em_cada_modo_o_cancelamento_vale_e_o_aviso_nunca_diz_enviado() {
		long conversa = conversa(JID_ANA, "Ana Souza");
		int hora = 9;
		for (String modo : List.of("recusada", "404", "302", "500", "400")) {
			evo.zerar();
			evo.instancia(INSTANCIA, "open", "5500000000201@s.whatsapp.net");
			evo.falhar("sendtext", modo);
			var criado = post(recepcao, "/compromissos", "{\"servico_id\":" + limpeza + ",\"inicio\":\"" + SEXTA + "T" + String.format("%02d", hora++)
					+ ":00\",\"recursos\":{},\"contato\":{\"conversa_id\":" + conversa + "},\"observacao\":\"\",\"encaixe\":false}");
			assertThat(status(criado)).as(texto(criado)).isEqualTo(201);
			long id = corpo(criado).get("id").asLong();
			var r = post(recepcao, "/compromissos/" + id + "/cancelar", "{\"avisar_contato\":true}");
			assertThat(status(r)).as(modo + " -> " + texto(r)).isEqualTo(200);
			assertThat(corpo(r).get("compromisso").get("situacao").asString()).isEqualTo("cancelado");
			assertThat(corpo(r).get("aviso").asString()).as(modo).isIn("incerto", "falhou");
			assertThat(situacao(id)).isEqualTo("cancelado");
		}
	}

	@Test
	void qa_cag3_evolution_em_timeout_nao_trava_nem_desfaz_o_cancelamento() {
		long conversa = conversa(JID_ANA, "Ana Souza");
		long id = corpo(post(recepcao, "/compromissos", "{\"servico_id\":" + limpeza + ",\"inicio\":\"" + SEXTA
				+ "T10:00\",\"recursos\":{},\"contato\":{\"conversa_id\":" + conversa + "},\"observacao\":\"\",\"encaixe\":false}")).get("id").asLong();
		evo.falhar("sendtext", "timeout");
		var r = post(recepcao, "/compromissos/" + id + "/cancelar", "{\"avisar_contato\":true}");
		evo.zerar();
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("aviso").asString()).isIn("incerto", "falhou");
		assertThat(situacao(id)).isEqualTo("cancelado");
	}

	// --- isolamento por id malformado ---

	@Test
	void qa_cag3_ids_malformados_no_caminho_nunca_viram_500() {
		var ids = List.of("abc", "0", "-1", "1.5", "99999999999999999999", "9223372036854775808", "%20", "1e3", "٣");
		for (String id : ids) {
			for (String acao : List.of("mover", "cancelar", "aprovar", "confirmar", "atendido", "falta")) {
				var corpo = acao.equals("mover") ? "{\"inicio\":\"2026-10-19T10:00\",\"encaixe\":false}" : "{\"avisar_contato\":false}";
				var r = post(recepcao, "/compromissos/" + id + "/" + acao, corpo);
				assertThat(status(r)).as(id + "/" + acao + " -> " + texto(r)).isBetween(400, 499);
			}
			var d = pedirFora("DELETE", B + "/bloqueios/" + id, recepcao, null);
			assertThat(status(d)).as("DELETE " + id).isBetween(400, 499);
		}
		assertThat(status(post(recepcao, "/compromissos/999999999/cancelar", "{\"avisar_contato\":true}"))).as("inexistente, com aviso").isEqualTo(404);
		assertThat(evo.chamadas("sendtext")).isEmpty();
	}

	// --- papéis ---

	private List<Supplier<MvcResult>> escritas(String token, long compromisso, long bloqueio) {
		String ferias = "{\"recurso_id\":null,\"dia_inteiro\":true,\"de\":\"2026-12-01\",\"ate\":\"2026-12-02\",\"motivo\":\"\"}";
		return List.of(
				() -> post(token, "/compromissos", corpoDeMarcar(limpeza, SEXTA + "T15:00", "Invasor")),
				() -> post(token, "/compromissos/previa", corpoDeMarcar(limpeza, SEXTA + "T15:00", "Invasor")),
				() -> post(token, "/compromissos/" + compromisso + "/mover", "{\"inicio\":\"" + SEXTA + "T16:00\",\"encaixe\":false}"),
				() -> post(token, "/compromissos/" + compromisso + "/cancelar", "{\"avisar_contato\":false}"),
				() -> post(token, "/compromissos/" + compromisso + "/aprovar", null),
				() -> post(token, "/compromissos/" + compromisso + "/confirmar", null),
				() -> post(token, "/compromissos/" + compromisso + "/atendido", null),
				() -> post(token, "/compromissos/" + compromisso + "/falta", null),
				() -> post(token, "/bloqueios", ferias),
				() -> post(token, "/bloqueios/previa", ferias),
				() -> pedirFora("DELETE", B + "/bloqueios/" + bloqueio, token, null));
	}

	private long bloqueioDeTeste() {
		return corpo(post(recepcao, "/bloqueios", "{\"recurso_id\":null,\"dia_inteiro\":true,\"de\":\"2026-10-20\",\"ate\":\"2026-10-20\",\"motivo\":\"B\"}"))
				.get("id").asLong();
	}

	@Test
	void qa_cag3_so_ver_e_sem_a_funcao_recebem_403_em_todas_as_escritas_e_nada_muda() {
		long id = marcar(SEXTA + "T10:00", "Ana Teste").get("id").asLong();
		long bloqueio = bloqueioDeTeste();
		long compromissos = contagem("agenda_compromisso");
		long bloqueios = contagem("agenda_bloqueio");
		for (var token : List.of(soVer, semFuncao)) {
			int i = 0;
			for (var chamada : escritas(token, id, bloqueio)) {
				var r = chamada.get();
				assertThat(status(r)).as("escrita " + i++ + " -> " + texto(r)).isEqualTo(403);
			}
		}
		assertThat(contagem("agenda_compromisso")).isEqualTo(compromissos);
		assertThat(contagem("agenda_bloqueio")).isEqualTo(bloqueios);
		assertThat(situacao(id)).isEqualTo("marcado");
		assertThat(inicioUtc(id)).isEqualTo("2026-10-16T13:00");
		// sem a função, nem a leitura
		for (String rota : List.of("", "/compromissos?de=" + SEXTA + "&ate=" + SEXTA, "/bloqueios?de=" + SEXTA + "&ate=" + SEXTA, "/hoje",
				"/horarios?servico_id=" + limpeza + "&data=" + SEXTA)) {
			assertThat(status(get(semFuncao, rota))).as("GET " + rota + " sem a função").isEqualTo(403);
			assertThat(status(get(soVer, rota))).as("GET " + rota + " só ver").isEqualTo(200);
		}
	}

	@Test
	void qa_cag3_sem_token_ou_token_invalido_ou_expirado_e_401_nas_rotas_todas() {
		long id = marcar(SEXTA + "T10:00", "Ana Teste").get("id").asLong();
		long bloqueio = bloqueioDeTeste();
		String velho = recepcao;
		for (var chamada : escritas(null, id, bloqueio)) {
			assertThat(status(chamada.get())).isEqualTo(401);
		}
		for (var chamada : escritas("lixo.sem.assinatura", id, bloqueio)) {
			assertThat(status(chamada.get())).isEqualTo(401);
		}
		assertThat(status(get(null, ""))).isEqualTo(401);
		assertThat(status(get(null, "/hoje"))).isEqualTo(401);
		relogio.definir(LocalDateTime.of(2026, 10, 15, 17, 0)); // o token vale uma hora
		for (var chamada : escritas(velho, id, bloqueio)) {
			assertThat(status(chamada.get())).as("token expirado").isEqualTo(401);
		}
		assertThat(status(get(velho, ""))).isEqualTo(401);
		assertThat(situacao(id)).isEqualTo("marcado");
	}

	// --- períodos de leitura ---

	@Test
	void qa_cag3_periodo_de_leitura_acima_de_31_dias_invertido_ou_malformado_e_422() {
		List<String> ruins = List.of("de=2026-10-01&ate=2026-11-02", "de=2026-10-05&ate=2026-10-01", "de=2026-10-01", "ate=2026-10-01", "de=&ate=",
				"de=2026-02-30&ate=2026-03-01", "de=2026-13-01&ate=2026-13-02", "de=2026-10-1&ate=2026-10-2", "de=01/10/2026&ate=02/10/2026",
				"de=2026-10-01T10:00&ate=2026-10-02", "de=%EF%BC%92%EF%BC%90%EF%BC%92%EF%BC%96-10-01&ate=2026-10-02", "de=0001-01-01&ate=9999-12-31",
				"de=2026-10-01&ate=2026-10-02&recurso_id=abc", "de=2026-10-01&ate=2026-10-02&recurso_id=-3", "de=2026-10-01&ate=2026-10-02&cancelados=talvez",
				"de=2026-10-01&ate=2026-10-02; DROP TABLE agenda_compromisso", "de=%00&ate=%00");
		for (String q : ruins) {
			var c = get(soVer, "/compromissos?" + q);
			assertThat(status(c)).as("compromissos?" + q + " -> " + texto(c)).isEqualTo(422);
			if (!q.contains("recurso_id") && !q.contains("cancelados")) {
				var b = get(soVer, "/bloqueios?" + q);
				assertThat(status(b)).as("bloqueios?" + q + " -> " + texto(b)).isEqualTo(422);
			}
		}
		for (String q : List.of("data=2026-13-01", "data=amanhã", "", "data=2026-10-16&servico_id=abc", "data=2026-10-16&servico_id=0",
				"data=2026-10-16&servico_id=-1",
				"servico_id=" + 1 + "&data=2026-10-16&recurso_id=x")) {
			var r = get(soVer,
					"/horarios" + (q.isEmpty() ? "" : "?" + q) + (q.contains("servico_id") ? "" : (q.isEmpty() ? "?" : "&") + "servico_id=" + limpeza));
			erro4xx(r, "horarios " + q);
		}
		assertThat(status(get(soVer, "/horarios?servico_id=999999&data=" + SEXTA))).as("serviço que não existe").isEqualTo(404);
		assertThat(status(get(soVer, "/compromissos?conversa_id=abc"))).isEqualTo(422);
		assertThat(status(get(soVer, "/compromissos?conversa_id=0"))).isEqualTo(422);
		assertThat(status(get(soVer, "/compromissos?conversa_id=999999"))).isEqualTo(404);
		// o limite exato e o dia único valem
		assertThat(status(get(soVer, "/compromissos?de=2026-10-01&ate=2026-11-01"))).isEqualTo(200);
		assertThat(status(get(soVer, "/compromissos?de=2026-10-01&ate=2026-10-01"))).isEqualTo(200);
		assertThat(status(get(soVer, "/compromissos?de=2026-10-01&ate=2026-10-01&recurso_id=999999"))).as("recurso de ninguém: lista vazia ou 404, nunca 5xx")
				.isLessThan(500);
	}

	// --- bloqueio por cima ---

	@Test
	void qa_cag3_bloqueio_por_cima_de_compromissos_nao_mexe_neles_e_tira_os_horarios_do_motor() {
		long a = marcar(SEXTA + "T10:00", "Ana Teste").get("id").asLong();
		long b = marcar(SEXTA + "T11:00", "Bia Teste").get("id").asLong();
		long c = marcar(SEXTA + "T12:00", "Cris Teste").get("id").asLong();
		long ocupacoes = contagem("agenda_ocupacao");
		var corpo = "{\"recurso_id\":null,\"dia_inteiro\":false,\"de\":\"" + SEXTA + "\",\"inicio\":\"09:00\",\"fim\":\"18:00\",\"motivo\":\"Obra\"}";
		assertThat(corpo(post(recepcao, "/bloqueios/previa", corpo)).get("compromissos")).hasSize(3);
		var gravado = post(recepcao, "/bloqueios", corpo);
		assertThat(status(gravado)).as(texto(gravado)).isEqualTo(201);
		assertThat(contagem("agenda_ocupacao")).isEqualTo(ocupacoes);
		for (long id : List.of(a, b, c)) {
			assertThat(situacao(id)).isEqualTo("marcado");
		}
		assertThat(livres(SEXTA)).as("o motor não oferece nada com o dia bloqueado").isEmpty();
		// o mesmo bloqueio de novo é aceito (sem 5xx) e a prévia não duplica os compromissos
		var igual = post(recepcao, "/bloqueios", corpo);
		assertThat(status(igual)).as(texto(igual)).isEqualTo(201);
		assertThat(corpo(post(recepcao, "/bloqueios/previa", corpo)).get("compromissos")).hasSize(3);
		// marcar à mão por cima segue como aviso, e cancelar um deles continua valendo
		var porCima = post(recepcao, "/compromissos", corpoDeMarcar(limpeza, SEXTA + "T15:00", "Dani Teste"));
		assertThat(status(porCima)).as(texto(porCima)).isEqualTo(201);
		assertThat(status(post(recepcao, "/compromissos/" + a + "/cancelar", "{\"avisar_contato\":false}"))).isEqualTo(200);
		// remover os dois bloqueios devolve o dia
		for (JsonNode bl : corpo(get(soVer, "/bloqueios?de=" + SEXTA + "&ate=" + SEXTA))) {
			assertThat(status(pedirFora("DELETE", B + "/bloqueios/" + bl.get("id").asLong(), recepcao, null))).isEqualTo(204);
		}
		assertThat(livres(SEXTA)).contains("09:00").doesNotContain("11:00", "12:00", "15:00");
	}

	// --- contato: telefone e unicode ---

	private MvcResult marcarComContato(int dia, String contatoJson) {
		String inicio = LocalDate.of(2026, 11, 2).plusDays(dia) + "T10:00";
		return post(recepcao, "/compromissos", "{\"servico_id\":" + limpeza + ",\"inicio\":\"" + inicio + "\",\"recursos\":{},\"contato\":" + contatoJson
				+ ",\"observacao\":\"\",\"encaixe\":false}");
	}

	@Test
	void qa_cag3_telefone_do_contato_novo_vira_so_digitos_ou_422() {
		int i = 0;
		var validos = new String[][]{{"+55 (42) 99999-0001", "5542999990001"}, {"(42) 99999-0001", "5542999990001"}, {"42 9999-0001", "554299990001"},
				{"+1 202 555 0143", "12025550143"}, {"12345678", "12345678"}, {"", null}};
		for (String[] caso : validos) {
			var r = marcarComContato(i++, "{\"nome\":\"Ana\",\"telefone\":\"" + caso[0] + "\"}");
			assertThat(status(r)).as(caso[0] + " -> " + texto(r)).isEqualTo(201);
			if (caso[1] == null) {
				assertThat(corpo(r).get("contato").get("telefone").isNull()).isTrue();
			}
			else {
				assertThat(corpo(r).get("contato").get("telefone").asString()).isEqualTo(caso[1]);
			}
		}
		for (String ruim : List.of("abc", "1234567", "0001", "+++", "1".repeat(21), "1".repeat(41),
				"\\u0661\\u0662\\u0663\\u0664\\u0665\\u0666\\u0667\\u0668\\u0669\\u0660",
				"\\uff14\\uff12\\uff19\\uff19\\uff19\\uff19\\uff10\\uff10\\uff10\\uff11", "\\ud83d\\udcde\\ud83d\\udcde")) {
			var r = marcarComContato(i++, "{\"nome\":\"Ana\",\"telefone\":\"" + ruim + "\"}");
			assertThat(status(r)).as(ruim + " -> " + texto(r)).isEqualTo(422);
			assertThat(loc(r)).isEqualTo("[\"body\",\"contato\",\"telefone\"]");
		}
		for (String tipoErrado : List.of("5542999990001", "true", "[]", "{}")) {
			var r = marcarComContato(i++, "{\"nome\":\"Ana\",\"telefone\":" + tipoErrado + "}");
			erro4xx(r, "telefone " + tipoErrado);
		}
		assertThat(Long.parseLong(comoSuperusuario("SELECT count(*) FROM agenda_compromisso WHERE tenant_id = 2 AND contato_telefone !~ '^[0-9]*$'")))
				.as("só dígitos no banco").isZero();
	}

	@Test
	void qa_cag3_nome_e_observacao_com_unicode_voltam_intactos_e_texto_hostil_nunca_e_500() {
		int i = 0;
		for (String nome : List.of("José Ünïcode 日本語", "Zoë 🙂👩‍⚕️", "\\u202eevil\\u202c", "A".repeat(120), "ç\\u0301")) {
			var r = marcarComContato(i++, "{\"nome\":\"" + nome + "\"}");
			assertThat(status(r)).as(nome + " -> " + texto(r)).isEqualTo(201);
			String esperado = JSON.readTree("{\"n\":\"" + nome + "\"}").get("n").asString();
			assertThat(corpo(r).get("contato").get("nome").asString()).isEqualTo(esperado);
		}
		for (String ruim : List.of("", "   ", "A".repeat(121), "x\u0000y")) {
			var r = marcarComContato(i++, "{\"nome\":\"" + ruim + "\"}");
			assertThat(status(r)).as("nome [" + ruim + "] -> " + texto(r)).isBetween(400, 422);
		}
		for (String ruim : List.of("obs\\u0000nula", "a".repeat(301))) {
			var r = post(recepcao, "/compromissos",
					"{\"servico_id\":" + limpeza + ",\"inicio\":\"2026-12-07T10:00\",\"recursos\":{},\"contato\":{\"nome\":\"Ana\"},\"observacao\":\""
							+ ruim + "\",\"encaixe\":false}");
			assertThat(status(r)).as("observacao -> " + texto(r)).isBetween(400, 422);
		}
		var livre = post(recepcao, "/compromissos",
				"{\"servico_id\":null,\"titulo\":\"Reunião\\u0000\",\"duracao_min\":30,\"inicio\":\"2026-12-08T10:00\",\"recursos\":{\"profissional\":"
						+ carla + "},\"contato\":{\"nome\":\"Ana\"},\"observacao\":\"\",\"encaixe\":false}");
		assertThat(status(livre)).as(texto(livre)).isBetween(400, 422);
		var bloqueio = post(recepcao, "/bloqueios",
				"{\"recurso_id\":null,\"dia_inteiro\":true,\"de\":\"2026-12-09\",\"ate\":\"2026-12-09\",\"motivo\":\"x\\u0000y\"}");
		assertThat(status(bloqueio)).as(texto(bloqueio)).isBetween(400, 422);
	}

	@Test
	void qa_cag3_nome_com_surrogate_solto_nao_e_gravado_como_interrogacao() {
		for (String ruim : List.of("\\ud800", "\\udc00x", "Ana\\ud83d")) {
			var r = marcarComContato(20, "{\"nome\":\"" + ruim + "\"}");
			assertThat(status(r)).as("nome [" + ruim + "] não deveria ser gravado corrompido -> " + texto(r)).isBetween(400, 422);
		}
	}

	@Test
	void qa_cag3_resposta_200_que_nao_e_json_da_evolution_nao_conta_como_enviado() {
		long conversa = conversa(JID_ANA, "Ana Souza");
		long id = corpo(post(recepcao, "/compromissos", "{\"servico_id\":" + limpeza + ",\"inicio\":\"" + SEXTA
				+ "T10:00\",\"recursos\":{},\"contato\":{\"conversa_id\":" + conversa + "},\"observacao\":\"\",\"encaixe\":false}")).get("id").asLong();
		evo.falhar("sendtext", "nao_json");
		var r = post(recepcao, "/compromissos/" + id + "/cancelar", "{\"avisar_contato\":true}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("aviso").asString()).as("200 text/html sem key.id").isIn("incerto", "falhou");
	}

	@Test
	void qa_cag3_contato_de_conversa_com_nome_em_branco_ou_conversa_invalida_e_422() {
		long conversa = conversa(JID_ANA, null);
		var semNome = marcarComContato(0, "{\"conversa_id\":" + conversa + "}");
		assertThat(status(semNome)).as(texto(semNome)).isIn(201, 422);
		if (status(semNome) == 201) {
			assertThat(corpo(semNome).get("contato").get("nome").asString()).isNotBlank();
			assertThat(corpo(semNome).get("contato").get("conversa_id").asLong()).isEqualTo(conversa);
		}
		for (String ruim : List.of("0", "-1", "999999999", "\"abc\"", "1.5", "true", "[1]")) {
			var r = marcarComContato(1, "{\"conversa_id\":" + ruim + ",\"nome\":\"Ana\"}");
			erro4xx(r, "conversa_id " + ruim);
		}
		assertThat(status(marcarComContato(2, "{\"conversa_id\":999999999,\"nome\":\"Ana\"}"))).isEqualTo(422);
	}

	// --- corpo vazio ou malformado ---

	@Test
	void qa_cag3_corpo_vazio_malformado_ou_de_tipo_errado_nunca_vira_500() {
		long id = marcar(SEXTA + "T10:00", "Ana Teste").get("id").asLong();
		var corpos = new ArrayList<String>();
		corpos.add(null);
		corpos.addAll(
				List.of("", " ", "{", "}", "[]", "null", "\"x\"", "123", "true", "{}", "{\"a\":1}", "{\"inicio\":null}", "{\"inicio\":123}", "{\"inicio\":[]}",
						"{\"inicio\":\"" + SEXTA + "T10:00\",\"recursos\":[]}", "{\"inicio\":\"" + SEXTA + "T10:00\",\"recursos\":\"x\"}",
						"{\"inicio\":\"" + SEXTA + "T10:00\",\"encaixe\":\"sim\"}", "{\"avisar_contato\":\"sim\"}", "{\"avisar_contato\":null}",
						"{\"avisar_contato\":1}",
						"{\"dia_inteiro\":\"x\"}", "\u0000", "{\"inicio\":\"" + SEXTA + "T10:00\"", "{'inicio':'x'}", "{\"servico_id\":{}}",
						"{\"servico_id\":[],\"inicio\":1}",
						"{\"servico_id\":" + limpeza + ",\"inicio\":\"" + SEXTA + "T10:00\",\"recursos\":{\"profissional\":\"abc\"},\"contato\":null}",
						"{\"servico_id\":" + limpeza + ",\"inicio\":\"" + SEXTA + "T10:00\",\"recursos\":{\"profissional\":-1},\"contato\":{\"nome\":\"A\"}}",
						"{\"servico_id\":" + limpeza + ",\"inicio\":\"" + SEXTA + "T10:00\",\"recursos\":{\"dragao\":1},\"contato\":{\"nome\":\"A\"}}",
						"{\"servico_id\":" + limpeza + ",\"inicio\":\"" + SEXTA + "T10:00\",\"recursos\":{},\"contato\":[]}",
						"{\"servico_id\":" + limpeza + ",\"inicio\":\"" + SEXTA + "T10:00\",\"recursos\":{},\"contato\":{\"nome\":\"A\"},\"extra\":1}",
						"{\"servico_id\":null,\"titulo\":\"X\",\"duracao_min\":0,\"inicio\":\"" + SEXTA + "T10:00\",\"contato\":{\"nome\":\"A\"}}",
						"{\"servico_id\":null,\"titulo\":\"X\",\"duracao_min\":-5,\"inicio\":\"" + SEXTA + "T10:00\",\"contato\":{\"nome\":\"A\"}}",
						"{\"servico_id\":null,\"titulo\":\"X\",\"duracao_min\":99999999999999999999,\"inicio\":\"" + SEXTA
								+ "T10:00\",\"contato\":{\"nome\":\"A\"}}",
						"{\"servico_id\":null,\"titulo\":\"X\",\"duracao_min\":1e9,\"inicio\":\"" + SEXTA + "T10:00\",\"contato\":{\"nome\":\"A\"}}",
						"{\"servico_id\":99999999999999999999,\"inicio\":\"" + SEXTA + "T10:00\",\"contato\":{\"nome\":\"A\"}}",
						"{\"servico_id\":0,\"inicio\":\"" + SEXTA + "T10:00\",\"contato\":{\"nome\":\"A\"}}",
						"{\"servico_id\":" + limpeza + ",\"inicio\":\"9999-12-31T10:00\",\"contato\":{\"nome\":\"A\"}}"));
		var rotas = new ArrayList<String>(
				List.of("/compromissos", "/compromissos/previa", "/compromissos/" + id + "/mover", "/compromissos/" + id + "/cancelar",
						"/bloqueios", "/bloqueios/previa"));
		for (String rota : rotas) {
			for (String corpo : corpos) {
				var r = post(recepcao, rota, corpo);
				assertThat(status(r)).as(rota + " <- " + corpo + " -> " + texto(r)).isBetween(200, 499);
				if (status(r) >= 400) {
					assertThat(texto(r)).as(rota + " <- " + corpo).doesNotContain("Exception").doesNotContain("\tat ");
				}
			}
		}
		// as ações sem corpo aceitam qualquer coisa sem 5xx
		for (String acao : List.of("aprovar", "confirmar", "atendido", "falta")) {
			for (String corpo : new String[]{null, "{", "[]", "lixo"}) {
				assertThat(status(post(recepcao, "/compromissos/" + id + "/" + acao, corpo))).as(acao + " <- " + corpo).isLessThan(500);
			}
		}
		assertThat(contagem("agenda_compromisso")).as("nada de lixo gravado além do que já existia e do que foi aceito").isLessThan(100);
	}

	@Test
	void qa_cag3_duracao_e_titulo_do_compromisso_livre_nos_limites() {
		String base = "{\"servico_id\":null,\"titulo\":\"T\",\"duracao_min\":%s,\"inicio\":\"%s\",\"recursos\":{\"profissional\":" + carla
				+ "},\"contato\":{\"nome\":\"Ana\"},\"observacao\":\"\",\"encaixe\":false}";
		assertThat(status(post(recepcao, "/compromissos", base.formatted("4", "2026-11-02T10:00")))).isEqualTo(422);
		assertThat(status(post(recepcao, "/compromissos", base.formatted("481", "2026-11-02T10:00")))).isEqualTo(422);
		assertThat(status(post(recepcao, "/compromissos", base.formatted("5", "2026-11-02T10:00")))).isEqualTo(201);
		assertThat(status(post(recepcao, "/compromissos", base.formatted("480", "2026-11-03T08:00")))).isEqualTo(201);
		var semRecurso = post(recepcao, "/compromissos",
				"{\"servico_id\":null,\"titulo\":\"T\",\"duracao_min\":30,\"inicio\":\"2026-11-04T10:00\",\"recursos\":{},\"contato\":{\"nome\":\"Ana\"},\"observacao\":\"\",\"encaixe\":false}");
		assertThat(status(semRecurso)).as("livre sem quem atende: " + texto(semRecurso)).isBetween(400, 499);
		var titulo81 = post(recepcao, "/compromissos", base.formatted("30", "2026-11-05T10:00").replace("\"T\"", "\"" + "t".repeat(81) + "\""));
		assertThat(status(titulo81)).isEqualTo(422);
		assertThat(loc(titulo81)).isEqualTo("[\"body\",\"titulo\"]");
	}
}
