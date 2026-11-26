package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA da F3c (spec F3, D16): a chegada do webhook "pelo menos uma vez" (CAF3.25 a CAF3.29, CAF3.32, CAF3.33 e CAF3.36), nos dois perfis. O tratamento é um
 * doble que grava o que recebeu, pode bloquear e pode explodir; a caixa é lida por SQL; o prazo é vencido pelo relógio de teste.
 */
@ExtendWith(OutputCaptureExtension.class)
@Timeout(180)
abstract class WebhookPeloMenosUmaVezBase extends BaseDaCaixa {

	// ---------- CAF3.25 ----------

	@Test
	void caf3_25_a_linha_ja_existe_recebido_com_o_corpo_antes_de_a_resposta_sair_no_cliente_da_instancia() {
		prepararEntrega(JID);
		destino().bloquear(1);
		MvcResult r = chegar(principal(), payload(JID, "K25", TEXTO_SECRETO));
		assertThat(ok(r, true)).isTrue();
		// o doble ainda está bloqueado: nada trataria o evento antes da resposta, então a linha é da chegada
		var l = linha("K25");
		assertThat(l).as("a linha existe quando a resposta sai").isNotNull();
		assertThat(l.get("estado")).isEqualTo("recebido");
		assertThat(l.get("sem_corpo")).isEqualTo(Boolean.FALSE);
		assertThat((String) l.get("corpo_texto")).contains("\"K25\"").contains(TEXTO_SECRETO);
		assertThat(tentativasDe("K25")).isEqualTo(1);
		assertThat(contarEmTodos("SELECT count(*) FROM webhook_evento WHERE wa_msg_id = 'K25' AND tenant_id = 1")).isEqualTo(1);
		destino().liberar();
		assertThat(esperarEstado("K25", "tratado")).isTrue();
		assertThat(linha("K25").get("sem_corpo")).as("tratado apaga o corpo").isEqualTo(Boolean.TRUE);
		assertThat(tentativasDe("K25")).isEqualTo(1);
	}

	@Test
	void caf3_25_o_evento_de_b_entra_na_caixa_de_b_e_nunca_na_de_a() {
		semearB();
		destino().bloquear(1);
		var r = chegar(inst("b"), payload(JID, "K25-B", "oi de B"));
		assertThat(ok(r, true)).isTrue();
		assertThat(
				contarEmTodos("SELECT count(*) FROM webhook_evento WHERE wa_msg_id = 'K25-B' AND tenant_id = 2 AND estado = 'recebido' AND corpo IS NOT NULL"))
				.isEqualTo(1);
		assertThat(linha("K25-B")).as("o cliente A não vê a linha de B").isNull();
		destino().liberar();
		assertThat(aguardar(() -> contarEmTodos("SELECT count(*) FROM webhook_evento WHERE wa_msg_id = 'K25-B' AND tenant_id = 2 AND estado = 'tratado' "
				+ "AND corpo IS NULL") == 1, 30_000)).as("o tratado de B é gravado no cliente de B").isTrue();
		assertThat(destino().recebidas.getFirst().numeroId()).isEqualTo(NUMERO_DE_B);
		assertThat(contarEmTodos("SELECT count(*) FROM webhook_evento WHERE tenant_id = 1")).isZero();
	}

	// ---------- CAF3.26 ----------

	@Test
	void caf3_26_o_evento_tratado_fica_tratado_sem_corpo_inclusive_os_que_o_tratamento_ignora() {
		prepararEntrega(JID);
		var ids = new ArrayList<String>();
		chegou(principal(), payload(JID, "K26-NORMAL", "oi"));
		ids.add("K26-NORMAL");
		if (!ehAtendimento()) {
			// conversa não cadastrada: vira pendente, não roda turno
			chegou(principal(), payload(OUTRO_JID, "K26-PENDENTE", "oi"));
			ids.add("K26-PENDENTE");
			// fromMe sem conversa (o próprio celular falando com alguém)
			var deMim = payload(OUTRO_JID, "K26-DEMIM", "oi");
			chaveDe(deMim).put("fromMe", true);
			chegou(principal(), deMim);
			ids.add("K26-DEMIM");
			// eco de um envio do bot e de outro número do bot (key.id em mensagem_enviada)
			long b = semearNumero(inst("b"), 1);
			jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, 'K26-OUTRO-BOT', NULL, '2026-10-01T00:00:00')")
					.param(b).update();
			chegou(principal(), payload(JID, "K26-OUTRO-BOT", "oi"));
			ids.add("K26-OUTRO-BOT");
			// eco do próprio envio
			jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, 'K26-ECO', NULL, '2026-10-01T00:00:00')")
					.param(numeroId).update();
			var eco = payload(JID, "K26-ECO", "eco");
			chaveDe(eco).put("fromMe", true);
			chegou(principal(), eco);
			ids.add("K26-ECO");
		}
		else {
			// o módulo classifica grupo e fromMe: ao receptor tudo é tratado
			chegou(principal(), payload("120363000000000001@g.us", "K26-GRUPO", "oi"));
			ids.add("K26-GRUPO");
			var deMim = payload(JID, "K26-DEMIM", "oi");
			chaveDe(deMim).put("fromMe", true);
			chegou(principal(), deMim);
			ids.add("K26-DEMIM");
		}
		for (String id : ids) {
			assertThat(esperarEstado(id, "tratado")).as(id).isTrue();
			assertThat(linha(id).get("sem_corpo")).as(id + " sem corpo").isEqualTo(Boolean.TRUE);
		}
	}

	@Test
	void caf3_26_evento_sem_jid_utilizavel_tambem_termina_tratado() {
		var sem = payload(JID, "K26-SEMJID", "oi");
		chaveDe(sem).remove("remoteJid");
		chegou(principal(), sem);
		assertThat(esperarEstado("K26-SEMJID", "tratado")).isTrue();
		assertThat(linha("K26-SEMJID").get("sem_corpo")).isEqualTo(Boolean.TRUE);
	}

	// ---------- CAF3.27 ----------

	@Test
	void caf3_27_falha_no_tratamento_fica_recebido_o_reprocesso_so_toma_depois_do_prazo_e_depois_do_sucesso_nao_toma_mais() {
		prepararEntrega(JID);
		destino().explosao = new IllegalStateException("falha-sintetica-do-qa");
		chegou(principal(), payload(JID, "K27", "oi"));
		assertThat(aguardar(() -> destino().recebidas.size() == 1, 30_000)).isTrue();
		assentar();
		assertThat(estadoDe("K27")).as("exceção: continua recebido").isEqualTo("recebido");
		assertThat(tentativasDe("K27")).isEqualTo(1);
		assertThat(linha("K27").get("sem_corpo")).as("o corpo fica para o reprocesso").isEqualTo(Boolean.FALSE);
		destino().explosao = null;
		assertThat(ciclo()).as("antes do prazo, o reprocesso não toma").isZero();
		assentar();
		assertThat(entregas("K27")).isEqualTo(1);
		vencer();
		assertThat(ciclo()).as("depois do prazo, toma").isEqualTo(1);
		assertThat(esperarEstado("K27", "tratado")).isTrue();
		assertThat(entregas("K27")).isEqualTo(2);
		assertThat(tentativasDe("K27")).isEqualTo(2);
		assertThat(linha("K27").get("sem_corpo")).isEqualTo(Boolean.TRUE);
		// tratado: nem outra volta nem a reentrega o tratam de novo
		vencer();
		assertThat(ciclo()).isZero();
		chegou(principal(), payload(JID, "K27", "oi"));
		assentar();
		assertThat(entregas("K27")).isEqualTo(2);
	}

	@Test
	void caf3_27_na_terceira_falha_vira_falhou_com_error_e_nunca_mais_e_tomado(CapturedOutput saida) {
		prepararEntrega(JID);
		destino().explosao = new IllegalStateException("falha-sintetica-do-qa");
		chegou(principal(), payload(JID, "K27-3", TEXTO_SECRETO));
		assertThat(aguardar(() -> destino().recebidas.size() == 1, 30_000)).isTrue();
		assentar();
		for (int volta = 2; volta <= 3; volta++) {
			assertThat(estadoDe("K27-3")).as("antes da volta " + volta).isEqualTo("recebido");
			vencer();
			assertThat(ciclo()).isEqualTo(1);
			int esperadas = volta;
			assertThat(aguardar(() -> entregas("K27-3") >= esperadas, 30_000)).isTrue();
			assentar();
		}
		assertThat(esperarEstado("K27-3", "falhou")).as("a terceira falha").isTrue();
		assertThat(tentativasDe("K27-3")).isEqualTo(3);
		assertThat(saida.getAll()).contains("ERROR").contains("falhou nas 3 tentativas").doesNotContain(TEXTO_SECRETO);
		// não é mais tomado, nem pela volta nem pela reentrega
		vencer();
		assertThat(ciclo()).isZero();
		chegou(principal(), payload(JID, "K27-3", TEXTO_SECRETO));
		assentar();
		assertThat(entregas("K27-3")).isEqualTo(3);
		assertThat(estadoDe("K27-3")).isEqualTo("falhou");
	}

	@Test
	void caf3_27_o_processo_que_caiu_na_terceira_tentativa_deixa_o_evento_falhou_sem_novo_tratamento(CapturedOutput saida) {
		prepararEntrega(JID);
		semearRecebido(numeroId, "K27-ESGOTADO", 3, antes(11), corpoDe(JID, "K27-ESGOTADO", "oi"));
		assertThat(ciclo()).isZero();
		assentar();
		assertThat(estadoDe("K27-ESGOTADO")).isEqualTo("falhou");
		assertThat(entregas("K27-ESGOTADO")).isZero();
		assertThat(saida.getAll()).contains("ERROR").contains("esgotou as 3 tentativas");
		assertThat(ciclo()).isZero();
	}

	@Test
	void caf3_27_a_falha_ao_marcar_tratado_deixa_o_evento_para_o_reprocesso_que_o_conclui(CapturedOutput saida) {
		prepararEntrega(JID);
		PostgresDeTeste.gatilho("f3c_sem_marcar", "BEFORE UPDATE", "webhook_evento", "NEW.estado = 'tratado'", "marcacao fora do ar");
		chegou(principal(), payload(JID, "K27-MARCA", "oi"));
		assertThat(esperarEntregas("K27-MARCA", 1)).isTrue();
		assertThat(aguardar(() -> saida.getAll().contains("Falha ao marcar o evento K27-MARCA"), 30_000)).isTrue();
		assertThat(estadoDe("K27-MARCA")).as("não conseguiu marcar: continua recebido").isEqualTo("recebido");
		PostgresDeTeste.removerGatilho("f3c_sem_marcar");
		vencer();
		assertThat(ciclo()).isEqualTo(1);
		assertThat(esperarEstado("K27-MARCA", "tratado")).isTrue();
		assertThat(entregas("K27-MARCA")).as("tratado de novo (a idempotência do módulo é do D17)").isEqualTo(2);
	}

	// ---------- CAF3.29 ----------

	@Test
	void caf3_29_reentrega_depois_de_tratado_e_depois_de_falhou_e_ignorada() {
		prepararEntrega(JID);
		chegou(principal(), payload(JID, "K29-T", "oi"));
		assertThat(esperarEstado("K29-T", "tratado")).isTrue();
		for (int i = 0; i < 3; i++) {
			chegou(principal(), payload(JID, "K29-T", "oi"));
		}
		jdbc.sql("INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em, estado, corpo, tentativas, tentativa_em) VALUES (?, 'K29-F', ?, 'falhou', "
				+ "CAST(? AS jsonb), 3, ?)").params(numeroId, antes(60), corpoDe(JID, "K29-F", "oi"), antes(60)).update();
		vencer();
		chegou(principal(), payload(JID, "K29-F", "oi"));
		assentar();
		assertThat(entregas("K29-T")).isEqualTo(1);
		assertThat(entregas("K29-F")).isZero();
		assertThat(estadoDe("K29-F")).isEqualTo("falhou");
		assertThat(tentativasDe("K29-F")).isEqualTo(3);
		assertThat(linhasNaCaixa()).isEqualTo(2);
	}

	@Test
	void caf3_29_reentrega_de_recebido_recente_e_ignorada_e_a_de_vencido_e_tomada_uma_vez() {
		prepararEntrega(JID);
		semearRecebido(numeroId, "K29-RECENTE", 1, antes(9), corpoDe(JID, "K29-RECENTE", "oi"));
		semearRecebido(numeroId, "K29-VENCIDO", 1, antes(11), corpoDe(JID, "K29-VENCIDO", "oi"));
		chegou(principal(), payload(JID, "K29-RECENTE", "oi"));
		chegou(principal(), payload(JID, "K29-VENCIDO", "oi"));
		assertThat(esperarEstado("K29-VENCIDO", "tratado")).isTrue();
		chegou(principal(), payload(JID, "K29-VENCIDO", "oi"));
		assentar();
		assertThat(entregas("K29-RECENTE")).as("outro tratamento em curso: ignora").isZero();
		assertThat(estadoDe("K29-RECENTE")).isEqualTo("recebido");
		assertThat(tentativasDe("K29-RECENTE")).isEqualTo(1);
		assertThat(entregas("K29-VENCIDO")).isEqualTo(1);
		assertThat(tentativasDe("K29-VENCIDO")).isEqualTo(2);
	}

	@Test
	void caf3_29_o_prazo_e_estrito_dez_minutos_exatos_ainda_nao_vencem_e_um_segundo_a_mais_vence() {
		prepararEntrega(JID);
		semearRecebido(numeroId, "K29-EXATO", 1, antes(10), corpoDe(JID, "K29-EXATO", "oi"));
		semearRecebido(numeroId, "K29-MAIS-1S", 1, br.com.confirmia.assistente.base.teste.RelogioDeTeste.INICIO.minusMinutes(10).minusSeconds(1)
				.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME), corpoDe(JID, "K29-MAIS-1S", "oi"));
		assertThat(ciclo()).as("só o de 10 min e 1 s").isEqualTo(1);
		assertThat(esperarEntregas("K29-MAIS-1S", 1)).isTrue();
		assentar();
		assertThat(entregas("K29-EXATO")).isZero();
		assertThat(estadoDe("K29-EXATO")).isEqualTo("recebido");
	}

	@RepeatedTest(3)
	void caf3_29_duas_reentregas_iguais_ao_mesmo_tempo_de_um_evento_novo_dao_uma_linha_e_um_tratamento() throws Exception {
		prepararEntrega(JID);
		List<Callable<MvcResult>> tarefas = new ArrayList<>();
		for (int i = 0; i < 8; i++) {
			tarefas.add(() -> postarMensagem(principal(), payload(JID, "K29-PAR", "oi")));
		}
		for (var r : emParaleloSemCliente(tarefas)) {
			assertThat(ok(r, true)).isTrue();
		}
		assertThat(esperarEstado("K29-PAR", "tratado")).isTrue();
		assentar();
		assertThat(entregas("K29-PAR")).isEqualTo(1);
		assertThat(linhasNaCaixa()).isEqualTo(1);
		assertThat(tentativasDe("K29-PAR")).isEqualTo(1);
	}

	@RepeatedTest(3)
	void caf3_29_duas_reentregas_e_duas_voltas_ao_mesmo_tempo_sobre_um_vencido_tratam_uma_vez_so() throws Exception {
		prepararEntrega(JID);
		semearRecebido(numeroId, "K29-DISPUTA", 1, antes(11), corpoDe(JID, "K29-DISPUTA", "oi"));
		List<Callable<Object>> tarefas = new ArrayList<>();
		for (int i = 0; i < 2; i++) {
			tarefas.add(() -> postarMensagem(principal(), payload(JID, "K29-DISPUTA", "oi")));
			tarefas.add(() -> reprocesso.ciclo());
		}
		emParaleloSemCliente(tarefas);
		assertThat(esperarEstado("K29-DISPUTA", "tratado")).isTrue();
		assentar();
		assertThat(entregas("K29-DISPUTA")).as("o compare-and-set deixa um só tomar").isEqualTo(1);
		assertThat(tentativasDe("K29-DISPUTA")).isEqualTo(2);
	}

	// ---------- CAF3.32 ----------

	@Test
	void caf3_32_banco_fora_na_chegada_responde_200_loga_error_e_trata_em_memoria(CapturedOutput saida) {
		prepararEntrega(JID);
		PostgresDeTeste.gatilho("f3c_sem_caixa", "BEFORE INSERT", "webhook_evento", null, "caixa fora do ar");
		var r = chegar(principal(), payload(JID, "K32", "oi"));
		assertThat(ok(r, true)).isTrue();
		assertThat(esperarEntregas("K32", 1)).as("tratado em memória").isTrue();
		assentar();
		assertThat(linhasNaCaixa()).isZero();
		assertThat(saida.getAll()).contains("ERROR").contains("Falha ao gravar o evento K32 na caixa do webhook");
		assertThat(saida.getAll()).doesNotContain(token(principal()));
	}

	@Test
	void caf3_32_depois_de_o_jsonb_recusar_a_reentrega_do_mesmo_key_id_nao_roda_o_turno_de_novo() {
		prepararEntrega(JID);
		var comNul = payload(JID, "K32-NUL-REE", TEXTO_SECRETO + " fim");
		chegou(principal(), comNul);
		assertThat(esperarEntregas("K32-NUL-REE", 1)).isTrue();
		chegou(principal(), comNul);
		chegou(principal(), comNul);
		assentar();
		assertThat(entregas("K32-NUL-REE")).as("o dedupe sem corpo segura a reentrega").isEqualTo(1);
		assertThat(contar("webhook_evento")).isEqualTo(1);
	}

	@Test
	void caf3_32_tabela_da_caixa_fora_do_lugar_responde_200_e_ainda_trata() {
		prepararEntrega(JID);
		PostgresDeTeste.tirarTabela("webhook_evento");
		var r = chegar(principal(), payload(JID, "K32-TAB", "oi"));
		assertThat(ok(r, true)).isTrue();
		assertThat(esperarEntregas("K32-TAB", 1)).isTrue();
	}

	private static final String CRU_COM_SURROGATE = "{\"event\":\"messages.upsert\",\"data\":{\"key\":{\"remoteJid\":\"" + JID
			+ "\",\"fromMe\":false,\"id\":\"K32-SUR\"},\"message\":{\"conversation\":\"" + TEXTO_SECRETO + "\ud800y\"},\"messageType\":\"conversation\"}}";

	@Test
	void caf3_32_corpo_com_nul_que_o_jsonb_recusa_responde_200_e_trata_em_memoria() {
		prepararEntrega(JID);
		var comNul = payload(JID, "K32-NUL", TEXTO_SECRETO + " fim");
		assertThat(ok(chegar(principal(), comNul), true)).isTrue();
		assertThat(ok(chegarCru(principal(), CRU_COM_SURROGATE), true)).isTrue();
		assertThat(esperarEntregas("K32-NUL", 1)).isTrue();
		assertThat(esperarEntregas("K32-SUR", 1)).isTrue();
		assentar();
		var l = linha("K32-NUL");
		assertThat(l).as("o jsonb recusa o NUL: fica só o dedupe").isNotNull();
		assertThat(l.get("estado")).isEqualTo("tratado");
		assertThat(l.get("sem_corpo")).isEqualTo(Boolean.TRUE);
	}

	@Test
	void caf3_36_o_erro_do_jsonb_na_chegada_nao_vaza_o_texto_da_mensagem_no_log(CapturedOutput saida) {
		prepararEntrega(JID);
		assertThat(ok(chegar(principal(), payload(JID, "K36-NUL", TEXTO_SECRETO + " fim")), true)).isTrue();
		assertThat(ok(chegarCru(principal(), CRU_COM_SURROGATE), true)).isTrue();
		assertThat(esperarEntregas("K36-NUL", 1)).isTrue();
		assertThat(esperarEntregas("K32-SUR", 1)).isTrue();
		assentar();
		assertThat(saida.getAll()).as("nenhum texto de mensagem no log, nem na mensagem de erro do banco").doesNotContain(TEXTO_SECRETO);
	}

	@Test
	void caf3_32_corpo_acima_de_256_kib_nao_e_guardado_warn_e_e_tratado_como_hoje(CapturedOutput saida) {
		prepararEntrega(JID);
		destino().bloquear(1);
		var grande = payload(JID, "K32-GRANDE", TEXTO_SECRETO);
		grande.put("enchimento", "x".repeat(300 * 1024));
		assertThat(ok(chegar(principal(), grande), true)).isTrue();
		var l = linha("K32-GRANDE");
		assertThat(l).as("entra só como dedupe").isNotNull();
		assertThat(l.get("estado")).isEqualTo("tratado");
		assertThat(l.get("sem_corpo")).isEqualTo(Boolean.TRUE);
		destino().liberar();
		assertThat(esperarEntregas("K32-GRANDE", 1)).as("tratado como hoje").isTrue();
		assertThat(saida.getAll()).contains("WARN").contains("acima do teto").doesNotContain(TEXTO_SECRETO);
		// a reentrega do mesmo evento enorme é o repetido de hoje
		chegou(principal(), grande);
		assentar();
		assertThat(entregas("K32-GRANDE")).isEqualTo(1);
	}

	@Test
	void caf3_32_o_limite_e_exato_256_kib_cabem_e_um_byte_a_mais_nao() {
		prepararEntrega(JID);
		long teto = 256L * 1024;
		for (long bytes : new long[]{teto, teto + 1}) {
			String id = "K32-LIM-" + bytes;
			var evento = payload(JID, id, "oi");
			evento.put("enchimento", "");
			long base = json(evento).getBytes(StandardCharsets.UTF_8).length;
			evento.put("enchimento", "x".repeat((int) (bytes - base)));
			assertThat(json(evento).getBytes(StandardCharsets.UTF_8)).hasSize((int) bytes);
			destino().bloquear(1);
			assertThat(ok(chegar(principal(), evento), true)).isTrue();
			var l = linha(id);
			assertThat(l.get("estado")).as("" + bytes).isEqualTo(bytes == teto ? "recebido" : "tratado");
			assertThat(l.get("sem_corpo")).as("" + bytes).isEqualTo(bytes == teto ? Boolean.FALSE : Boolean.TRUE);
			destino().liberar();
			assertThat(esperarEntregas(id, 1)).isTrue();
		}
	}

	@Test
	void caf3_32_corpo_de_cinco_mib_responde_200_e_e_tratado() {
		prepararEntrega(JID);
		var enorme = payload(JID, "K32-5M", "oi");
		enorme.put("enchimento", "é".repeat(2_600_000));
		assertThat(ok(chegar(principal(), enorme), true)).isTrue();
		assertThat(esperarEntregas("K32-5M", 1)).isTrue();
		assertThat(estadoDe("K32-5M")).isEqualTo("tratado");
	}

	@Test
	void caf3_32_key_id_enorme_ou_hostil_responde_200_sem_500() {
		prepararEntrega(JID);
		for (String id : new String[]{"x".repeat(5000), "a' OR '1'='1", "'; DROP TABLE webhook_evento;--", "é\u0301ß🙂\u200f", "   "}) {
			var r = chegar(principal(), payload(JID, id, "oi"));
			assertThat(ok(r, true)).as(id.substring(0, Math.min(12, id.length()))).isTrue();
		}
		assentar();
		assertThat(contar("webhook_evento")).isGreaterThanOrEqualTo(1);
	}

	// ---------- CAF3.33 ----------

	@Test
	void caf3_33_connection_update_qrcode_e_mensagem_sem_key_id_nao_gravam_nada_na_caixa() {
		prepararEntrega(JID);
		var conexao = Map.<String, Object>of("event", "connection.update", "instance", principal(), "data", Map.of("state", "open"));
		var qr = Map.<String, Object>of("event", "qrcode.updated", "instance", principal(), "data",
				Map.of("qrcode", Map.of("base64", "data:image/png;base64,AAAA")));
		assertThat(ok(chegar(principal(), conexao), true)).isTrue();
		assertThat(ok(chegar(principal(), qr), true)).isTrue();
		var semId = payload(JID, "x", "oi");
		chaveDe(semId).remove("id");
		var idNulo = payload(JID, "x", "oi");
		chaveDe(idNulo).put("id", null);
		var idVazio = payload(JID, "x", "oi");
		chaveDe(idVazio).put("id", "");
		int entregasEsperadas = 0;
		for (var evento : List.of(semId, idNulo, idVazio)) {
			assertThat(ok(chegar(principal(), evento), true)).isTrue();
			assertThat(ok(chegar(principal(), evento), true)).isTrue();
			entregasEsperadas += 2;
		}
		// "tratamento é o de hoje": sem key.id não há dedupe, as duas chegadas de cada são tratadas
		int esperadas = entregasEsperadas;
		assertThat(aguardar(() -> destino().recebidas.size() >= esperadas, 30_000)).isTrue();
		assentar();
		assertThat(linhasNaCaixa()).isZero();
	}

	@Test
	void caf3_33_evento_de_outro_tipo_mesmo_com_key_id_nao_entra_na_caixa() {
		prepararEntrega(JID);
		for (String tipo : new String[]{"messages.update", "send.message", "presence.update", "messages.delete", "contacts.upsert"}) {
			var evento = payload(JID, "K33-" + tipo, "oi");
			evento.put("event", tipo);
			assertThat(ok(chegar(principal(), evento), true)).as(tipo).isTrue();
		}
		assentar();
		assertThat(linhasNaCaixa()).isZero();
		assertThat(destino().recebidas).isEmpty();
	}

	@Test
	void caf3_33_as_formas_de_messages_upsert_que_o_receptor_aceita_entram_na_caixa_uma_vez_cada() {
		prepararEntrega(JID);
		var maiusculo = payload(JID, "K33-MAI", "oi");
		maiusculo.put("event", "MESSAGES_UPSERT");
		var semEvent = payload(JID, "K33-SEM", "oi");
		semEvent.remove("event");
		chegou(principal(), maiusculo);
		chegou(principal(), semEvent);
		chegou(principal(), maiusculo);
		assertThat(esperarEstado("K33-MAI", "tratado")).isTrue();
		assertThat(esperarEstado("K33-SEM", "tratado")).isTrue();
		assentar();
		assertThat(entregas("K33-MAI")).isEqualTo(1);
		assertThat(entregas("K33-SEM")).isEqualTo(1);
		assertThat(linhasNaCaixa()).isEqualTo(2);
	}

	@Test
	void caf3_33_o_que_o_receptor_barra_antes_da_caixa_nao_grava_nada_corpo_invalido_instancia_errada_numero_inativo_e_outro_perfil() {
		prepararEntrega(JID);
		long inativo = semearNumero(inst("inativo"), 0);
		semearNumero(doOutroPerfil(), 1);
		var instanciaErrada = payload(JID, "K33-INST", "oi");
		instanciaErrada.put("instance", inst("outra"));
		assertThat(ok(chegar(principal(), instanciaErrada), true)).isTrue();
		assertThat(ok(chegar(inst("inativo"), payload(JID, "K33-INATIVO", "oi")), true)).isTrue();
		assertThat(ok(chegar(doOutroPerfil(), payload(JID, "K33-OUTRO", "oi")), true)).isTrue();
		for (String cru : new String[]{"", "[]", "null", "\"x\"", "{", "{\"a\":1} {\"b\":2}", "{\"event\":5,\"data\":{\"key\":{\"id\":\"K33-EVT5\"}}}"}) {
			assertThat(ok(chegarCru(principal(), cru), true)).as(cru).isTrue();
		}
		var r = chegarCru(principal() + "x", json(payload(JID, "K33-401", "oi")));
		assertThat(status(r)).isEqualTo(401);
		assentar();
		assertThat(linhasNaCaixa()).isZero();
		assertThat(inativo).isPositive();
	}

	// ---------- unicode e NaN ----------

	@Test
	void caf3_27_unicode_e_numeros_nao_finitos_no_corpo_sobrevivem_a_caixa_e_ao_reprocesso() {
		prepararEntrega(JID);
		String texto = "olá 🙂 é\u0301 日本語 \u202e rtl \u200b zw \"aspas\" \\ barra \n quebra";
		var evento = payload(JID, "K27-UNI", texto);
		@SuppressWarnings("unchecked")
		var data = (Map<String, Object>) evento.get("data");
		data.put("messageTimestamp", "@@RAW:NaN@@");
		data.put("outro", "@@RAW:-Infinity@@");
		String cru = json(evento).replaceAll("\"@@RAW:([^\"]*)@@\"", "$1");
		assertThat(cru).contains("NaN").contains("-Infinity");
		destino().explosao = new IllegalStateException("falha-sintetica-do-qa");
		assertThat(ok(chegarCru(principal(), cru), true)).isTrue();
		assertThat(aguardar(() -> destino().recebidas.size() == 1, 30_000)).isTrue();
		assentar();
		assertThat(estadoDe("K27-UNI")).as("o jsonb guardou o corpo com NaN e Infinity (como texto)").isEqualTo("recebido");
		assertThat(linha("K27-UNI").get("sem_corpo")).isEqualTo(Boolean.FALSE);
		destino().explosao = null;
		vencer();
		assertThat(ciclo()).isEqualTo(1);
		assertThat(esperarEstado("K27-UNI", "tratado")).isTrue();
		var reprocessada = destino().recebidas.getLast();
		assertThat(reprocessada.data().path("message").path("conversation").asString()).as("o texto volta idêntico, byte a byte").isEqualTo(texto);
		assertThat(reprocessada.waMsgId()).isEqualTo("K27-UNI");
	}

	// ---------- CAF3.36 ----------

	@Test
	void caf3_36_nenhum_corpo_texto_ou_token_aparece_no_log_do_caminho_novo(CapturedOutput saida) {
		prepararEntrega(JID);
		destino().explosao = new IllegalStateException("falha-sintetica-do-qa");
		chegou(principal(), payload(JID, "K36", TEXTO_SECRETO));
		assertThat(aguardar(() -> destino().recebidas.size() == 1, 30_000)).isTrue();
		assentar();
		for (int volta = 2; volta <= 3; volta++) {
			vencer();
			ciclo();
			int esperadas = volta;
			assertThat(aguardar(() -> entregas("K36") >= esperadas, 30_000)).isTrue();
			assentar();
		}
		assertThat(esperarEstado("K36", "falhou")).isTrue();
		var grande = payload(JID, "K36-GRANDE", TEXTO_SECRETO);
		grande.put("enchimento", "x".repeat(300 * 1024));
		chegou(principal(), grande);
		PostgresDeTeste.gatilho("f3c_36", "BEFORE INSERT", "webhook_evento", null, "caixa fora do ar");
		chegou(principal(), payload(JID, "K36-BANCO", TEXTO_SECRETO));
		assertThat(esperarEntregas("K36-BANCO", 1)).isTrue();
		assentar();
		assertThat(saida.getAll()).doesNotContain(TEXTO_SECRETO).doesNotContain(token(principal())).doesNotContain("\"conversation\"");
	}
}
