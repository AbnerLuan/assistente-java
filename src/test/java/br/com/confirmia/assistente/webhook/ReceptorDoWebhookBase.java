package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MvcResult;

/**
 * CA03.1 (autenticação), CA03.2 (sempre 200 autenticado) e CA03.3 (resposta antes do processamento), nos dois perfis.
 * As subclasses só escolhem o perfil. Fonte: roteamento.py:299-332 e tests/webhook/test_spec02_canal.py.
 */
@ExtendWith(OutputCaptureExtension.class)
abstract class ReceptorDoWebhookBase extends BaseDoReceptor {

	// ---------- CA03.1 ----------

	private List<String> caminhosRecusados() {
		String p = principal();
		String b = inst("b");
		semearNumero(b, 1);
		String certo = token(p);
		return List.of(
				"/webhook/evolution/" + p + "/errado",
				"/webhook/evolution/" + p + "/%20",
				"/webhook/evolution/" + p + "/" + "A".repeat(43),
				"/webhook/evolution/" + p + "/" + token(b), // token de outra instância
				"/webhook/evolution/" + p + "/" + certo.toUpperCase(),
				"/webhook/evolution/" + p + "/" + certo + "x",
				"/webhook/evolution/" + p + "/" + certo.substring(0, certo.length() - 1),
				"/webhook/evolution/" + p + "/%C3%A9%00%F0%9F%98%80", // é, \x00 e emoji
				"/webhook/evolution/" + p.toUpperCase() + "/" + certo,
				"/webhook/evolution/" + p + "%20/" + certo,
				"/webhook/evolution/" + inst("outra") + "/" + token(inst("outra")), // HMAC certo, instância desconhecida
				"/webhook/evolution/" + "x".repeat(5000) + "/" + "y".repeat(5000));
	}

	@Test
	void ca03_1_token_errado_de_outra_instancia_ou_instancia_desconhecida_da_401_identico_e_nada_e_gravado() {
		// port: test_ca02_1_token_errado_401_nada_gravado
		int conversas = contar("conversa");
		Set<String> respostas = new TreeSet<>();
		for (String caminho : caminhosRecusados()) {
			MvcResult r = postar(caminho, json(payload(OUTRO_JID, "K1", "oi")));
			assertThat(status(r)).as(caminho).isEqualTo(401);
			assertThat(corpo(r).toString()).as(caminho).isEqualTo("{\"ok\":false}");
			respostas.add(status(r) + "|" + r.getResponse().getContentType() + "|" + texto(r));
		}
		assertThat(respostas).as("todas as recusas são idênticas").hasSize(1);
		assertThat(contar("webhook_evento")).isZero();
		assertThat(contar("conversa")).isEqualTo(conversas);
		assertThat(contar("mensagem")).isZero();
		nadaProcessado();
	}

	@Test
	void ca03_1_token_vazio_ou_com_barra_nao_processa() {
		// port: test_ca02_1_token_vazio_ou_barra_no_token_nao_processa
		String p = principal();
		for (String caminho : List.of("/webhook/evolution/" + p + "/", "/webhook/evolution/" + p,
				"/webhook/evolution//x", "/webhook/evolution/" + p + "/a%2Fb",
				"/webhook/evolution/..%2F..%2Fapi/" + token(p))) {
			MvcResult r = postar(caminho, json(payload(OUTRO_JID, "K2", "oi")));
			assertThat(status(r)).as(caminho).isIn(400, 401, 404, 405); // 400: caminho malformado barrado antes do controller
		}
		assertThat(contar("webhook_evento")).isZero();
		nadaProcessado();
	}

	@Test
	void ca03_1_a_recusa_nao_depende_de_corpo_nem_de_cabecalho_de_autorizacao() {
		String errado = "/webhook/evolution/" + principal() + "/errado";
		for (byte[] corpo : List.of(new byte[0], "{".getBytes(StandardCharsets.UTF_8),
				"[]".getBytes(StandardCharsets.UTF_8))) {
			var r = chamar(post(errado, corpo, "application/json").header("Authorization", "Bearer qualquer-coisa"));
			assertThat(ok(r, false)).as(texto(r)).isTrue();
		}
		assertThat(contar("webhook_evento")).isZero();
		nadaProcessado();
	}

	@Test
	void ca03_1_rota_antiga_webhook_da_410_sem_autenticacao_e_nao_grava_nada() {
		// port: test_ca02_12_rota_antiga_410
		for (String corpo : List.of(json(payload(JID, "ANT", "oi")), "{", "")) {
			MvcResult r = postar("/webhook", corpo);
			assertThat(status(r)).isEqualTo(410);
			assertThat(corpo(r).toString()).isEqualTo("{\"ok\":false}");
		}
		assertThat(contar("webhook_evento")).isZero();
		assertThat(contar("conversa")).isZero();
		nadaProcessado();
	}

	@Test
	void ca03_1_rota_antiga_loga_warning(CapturedOutput saida) {
		postar("/webhook", "{}");
		assertThat(saida.getAll()).containsIgnoringCase("WARN").contains("/webhook");
	}

	// ---------- CA03.2 ----------

	private void assertOkSemProcessar(MvcResult r) {
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).toString()).isEqualTo("{\"ok\":true}");
		nadaProcessado();
		assertThat(contar("webhook_evento")).isZero();
	}

	@Test
	void ca03_2_instancia_do_outro_perfil_da_200_ignora_com_warning_e_nao_grava(CapturedOutput saida) {
		// port: roteamento.py:303 (instancia_do_perfil)
		String outra = doOutroPerfil();
		semearNumero(outra, 1);
		prepararEntrega(JID);
		MvcResult r = postarMensagem(outra, payload(JID, "OP1", "oi"));
		assertOkSemProcessar(r);
		assertThat(saida.getAll()).containsIgnoringCase("WARN").contains(outra);
		assertThat(contar("conversa")).isEqualTo(ehAtendimento() ? 0 : 1);
	}

	@Test
	void ca03_2_numero_inativo_da_200_e_ignora_mensagem_e_connection_update() {
		// port: test_webhook_numero_inativo_200_e_ignorado
		String b = inst("b");
		long n2 = semearNumero(b, 0);
		assertOkSemProcessar(postarMensagem(b, payload(OUTRO_JID, "IN1", "oi")));
		assertOkSemProcessar(postarMensagem(b, Map.of("event", "connection.update", "data", Map.of("state", "open"))));
		assertThat(jdbc.sql("SELECT count(*) FROM conversa WHERE numero_id = ?").param(n2).query(Integer.class)
			.single()).isZero();
		assertThat(jdbc.sql("SELECT status FROM numero WHERE id = ?").param(n2).query(String.class).single())
			.isEqualTo("desconhecido");
	}

	@Test
	void ca03_2_corpos_que_nao_sao_json_objeto_dao_200_sem_processar() {
		// port: test_ca02_2_corpo_malformado_200 e test_corpo_nao_json / test_corpo_vazio
		prepararEntrega(JID);
		List<byte[]> corpos = new ArrayList<>();
		for (String s : List.of("{", "", "   ", "null", "[]", "[1,2]", "123", "\"texto\"", "true", "NaN",
				"{\"event\": \"messages.upsert\", \"data\": ", "\uFEFF{", "{\"a\":1}x}")) {
			corpos.add(s.getBytes(StandardCharsets.UTF_8));
		}
		corpos.add(new byte[] { (byte) 0xff, (byte) 0xfe, 0 });
		corpos.add("\u00ff\u00fe nao e json {".getBytes(StandardCharsets.ISO_8859_1));
		corpos.add(("[".repeat(100_000) + "]".repeat(100_000)).getBytes(StandardCharsets.UTF_8));
		corpos.add(("{\"a\":".repeat(50_000) + "1" + "}".repeat(50_000)).getBytes(StandardCharsets.UTF_8));
		for (byte[] corpo : corpos) {
			MvcResult r = postar(url(principal()), corpo, "application/json");
			assertThat(status(r)).as("corpo de " + corpo.length + " bytes: " + texto(r)).isEqualTo(200);
			assertThat(corpo(r).toString()).isEqualTo("{\"ok\":true}");
		}
		nadaProcessado();
		assertThat(contar("webhook_evento")).isZero();
	}

	@Test
	void ca03_2_corpo_nao_json_loga_warning_de_json(CapturedOutput saida) {
		// port: test_ca02_2_chave_brace_loga_warning
		MvcResult r = postar(url(principal()), "{".getBytes(StandardCharsets.UTF_8), null);
		assertThat(status(r)).isEqualTo(200);
		assertThat(saida.getAll()).containsIgnoringCase("WARN").contains("JSON");
	}

	@Test
	void ca03_2_corpo_gigante_valido_ou_lixo_da_200_sem_travar() {
		// port: test_webhook_corpo_de_5mb_200, test_webhook_lixo_de_5mb_200
		long inicio = System.nanoTime();
		MvcResult grande = postar(url(principal()), json(payload(OUTRO_JID, "G1", "á".repeat(5 * 1024 * 1024 / 2))));
		assertThat(status(grande)).isEqualTo(200);
		assertThat(corpo(grande).toString()).isEqualTo("{\"ok\":true}");
		byte[] lixo = new byte[5 * 1024 * 1024];
		for (int i = 0; i < lixo.length; i += 2) {
			lixo[i] = 0;
			lixo[i + 1] = (byte) 0xff;
		}
		MvcResult r = postar(url(principal()), lixo, null);
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).toString()).isEqualTo("{\"ok\":true}");
		assertThat(System.nanoTime() - inicio).isLessThan(30_000_000_000L);
	}

	@Test
	void ca03_2_instance_diferente_do_corpo_da_200_ignora_com_warning(CapturedOutput saida) {
		// port: test_webhook_instance_do_corpo_diferente_ignorado
		prepararEntrega(JID);
		List<Object> diferentes = new ArrayList<>(List.of("outra", "", principal().toUpperCase(), 123,
				List.of(principal()), Map.of("a", principal()), principal() + " "));
		for (Object instance : diferentes) {
			var corpo = payload(JID, "ID-" + diferentes.indexOf(instance), "oi");
			corpo.put("instance", instance);
			int antes = saida.getAll().length();
			MvcResult r = postarMensagem(principal(), corpo);
			assertThat(status(r)).as("instance=" + instance).isEqualTo(200);
			assertThat(corpo(r).toString()).isEqualTo("{\"ok\":true}");
			assertThat(saida.getAll().substring(antes)).as("WARNING para instance=" + instance)
				.containsIgnoringCase("WARN");
		}
		nadaProcessado();
		assertThat(contar("webhook_evento")).isZero();
	}

	@Test
	void ca03_2_instance_igual_ou_ausente_ou_nula_processa() {
		// port: test_webhook_instance_igual_processa
		prepararEntrega(JID);
		var igual = payload(JID, "IG1", "oi");
		igual.put("instance", principal());
		assertThat(ok(postarMensagem(principal(), igual), true)).isTrue();
		var nula = payload(JID, "IG2", "oi");
		nula.put("instance", null);
		assertThat(ok(postarMensagem(principal(), nula), true)).isTrue();
		assertThat(ok(postarMensagem(principal(), payload(JID, "IG3", "oi")), true)).isTrue();
		assertThat(aguardar(() -> destino().recebidas.size() == 3, 5000)).as("as 3 foram entregues").isTrue();
		assertThat(outroDestino().recebidas).isEmpty();
	}

	@Test
	void ca03_2_content_type_estranho_ou_ausente_ainda_processa() {
		// port: test_webhook_content_type_errado_200_e_processa
		prepararEntrega(JID);
		int n = 0;
		for (String ct : new String[] { "text/plain", "application/x-www-form-urlencoded", null,
				"application/json; charset=latin-1", "multipart/form-data" }) {
			n++;
			MvcResult r = postar(url(principal()), json(payload(JID, "CT" + n, "oi")).getBytes(StandardCharsets.UTF_8),
					ct);
			assertThat(status(r)).as("content-type " + ct + ": " + texto(r)).isEqualTo(200);
			assertThat(corpo(r).toString()).isEqualTo("{\"ok\":true}");
		}
		assertThat(aguardar(() -> destino().recebidas.size() == 5, 5000)).as("as 5 foram entregues").isTrue();
	}

	@Test
	void ca03_2_falha_ao_ler_o_numero_da_200_sem_processar() {
		// port: roteamento.py:307-311 (log.exception ao buscar o número)
		prepararEntrega(JID);
		String instancia = principal();
		String token = token(instancia);
		jdbc.sql("PRAGMA foreign_keys = OFF").update();
		try {
			jdbc.sql("DROP TABLE numero").update();
			MvcResult r = postar("/webhook/evolution/" + instancia + "/" + token,
					json(payload(JID, "FALHA1", "oi")));
			assertThat(status(r)).as(texto(r)).isEqualTo(200);
			assertThat(corpo(r).toString()).isEqualTo("{\"ok\":true}");
			nadaProcessado();
		}
		finally {
			jdbc.sql("PRAGMA foreign_keys = ON").update(); // o próximo teste recria o schema inteiro
		}
	}

	@Test
	void ca03_2_mensagem_valida_da_200_e_processa_com_os_campos_certos() {
		prepararEntrega(JID);
		MvcResult r = postarMensagem(principal(), payload(JID, "OK1", "oi"));
		assertThat(ok(r, true)).isTrue();
		assertThat(aguardar(() -> destino().recebidas.size() == 1, 5000)).isTrue();
		MensagemRecebida m = destino().recebidas.get(0);
		assertThat(m.numeroId()).isEqualTo(numeroId);
		assertThat(m.instancia()).isEqualTo(principal());
		assertThat(m.jid()).isEqualTo(JID);
		assertThat(m.waMsgId()).isEqualTo("OK1");
		assertThat(m.deMim()).isFalse();
		assertThat(outroDestino().recebidas).isEmpty();
	}

	@Test
	void ca03_2_excecao_no_processamento_nunca_muda_a_resposta_e_o_receptor_segue(CapturedOutput saida) {
		// port: test_webhook_excecao_no_destino_nao_vaza_e_solta_o_lock
		prepararEntrega(JID);
		destino().explosao = new IllegalStateException("destino quebrou (sintetico)");
		MvcResult r = postarMensagem(principal(), payload(JID, "EX1", "oi"));
		assertThat(ok(r, true)).isTrue();
		assertThat(aguardar(() -> destino().recebidas.size() == 1, 5000)).isTrue();
		assertThat(aguardar(() -> saida.getAll().contains("destino quebrou (sintetico)"), 5000))
			.as("a exceção vai para o log").isTrue();
		destino().explosao = null;
		assertThat(ok(postarMensagem(principal(), payload(JID, "EX2", "de novo")), true)).isTrue();
		assertThat(aguardar(() -> destino().recebidas.size() == 2, 5000)).as("o receptor segue funcionando").isTrue();
	}

	@Test
	void ca03_2_unicode_no_corpo_da_200_e_chega_inteiro_ao_destino() {
		// port: test_webhook_unicode_no_numero_2
		prepararEntrega(JID);
		String texto = "Olá 👋🏽 مرحبا שלום \u202e çãõ \u0000 fim";
		assertThat(ok(postarMensagem(principal(), payload(JID, "UNI1", texto)), true)).isTrue();
		assertThat(aguardar(() -> destino().recebidas.size() == 1, 5000)).isTrue();
		assertThat(destino().recebidas.get(0).data().path("message").path("conversation").asString()).isEqualTo(texto);
	}

	// ---------- CA03.3 ----------

	@RepeatedTest(3)
	void ca03_3_a_resposta_sai_com_o_destino_bloqueado_e_o_tratamento_roda_em_outra_thread() throws Exception {
		// port: test_webhook_responde_antes_de_processar
		prepararEntrega(JID);
		destino().bloquear(1);
		long inicio = System.nanoTime();
		MvcResult r = postarMensagem(principal(), payload(JID, "RESP1", "oi"));
		long ms = (System.nanoTime() - inicio) / 1_000_000;
		assertThat(ok(r, true)).isTrue();
		assertThat(ms).as("a resposta não espera o destino").isLessThan(1000);
		assertThat(destino().entrou.await(5, java.util.concurrent.TimeUnit.SECONDS)).as("o destino foi chamado").isTrue();
		assertThat(destino().recebidas).hasSize(1);
		Thread t = destino().threads.get(0);
		assertThat(t).isNotSameAs(Thread.currentThread());
		assertThat(t.isVirtual()).as("executor de threads virtuais (D3)").isTrue();
		destino().liberar();
	}

	@RepeatedTest(3)
	void ca03_3_25_pedidos_de_conversas_diferentes_respondem_todos_em_menos_de_1s_com_todos_os_destinos_bloqueados()
			throws Exception {
		int n = 25;
		List<String> jids = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			String jid = String.format("55000000100%02d@s.whatsapp.net", i);
			jids.add(jid);
			prepararEntrega(jid);
		}
		destino().bloquear(n);
		List<Supplier<long[]>> tarefas = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			String jid = jids.get(i);
			String id = "PAR" + i;
			tarefas.add(() -> {
				long inicio = System.nanoTime();
				MvcResult r = postarMensagem(principal(), payload(jid, id, "oi"));
				return new long[] { status(r), (System.nanoTime() - inicio) / 1_000_000,
						corpo(r).path("ok").asBoolean() ? 1 : 0 };
			});
		}
		for (long[] resultado : emParalelo(tarefas)) {
			assertThat(resultado[0]).isEqualTo(200);
			assertThat(resultado[2]).isEqualTo(1);
			assertThat(resultado[1]).as("tempo da resposta (ms)").isLessThan(1000);
		}
		assertThat(destino().entrou.await(10, java.util.concurrent.TimeUnit.SECONDS))
			.as("os %d destinos estão rodando ao mesmo tempo, bloqueados".formatted(n)).isTrue();
		assertThat(destino().recebidas).hasSize(n);
		assertThat(destino().threads).allMatch(Thread::isVirtual);
		destino().liberar();
	}

	@Test
	void ca03_3_a_resposta_sai_mesmo_com_destino_que_explode_e_com_destino_bloqueado_depois_de_explodir() {
		prepararEntrega(JID);
		destino().explosao = new IllegalStateException("explodiu (sintetico)");
		destino().bloquear(1);
		long inicio = System.nanoTime();
		MvcResult r = postarMensagem(principal(), payload(JID, "RESP2", "oi"));
		assertThat(ok(r, true)).isTrue();
		assertThat((System.nanoTime() - inicio) / 1_000_000).isLessThan(1000);
		destino().liberar();
	}
}
