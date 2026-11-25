package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA14.17 e CA14.18: bloqueios do numero e exclusao por titular (LGPD). Portado de test_spec04_atendimento.py (test_bloqueio_*,
 * test_path_traversal_no_desbloqueio, test_desbloqueio_jid_malformado_na_url_422) e test_spec08_retencao_titular.py
 * (test_ca08_5_*). O firewall estrito do Spring barra o caminho malicioso com 400 (D9): os testes aceitam {400, 404, 405, 422}
 * e conferem que nada foi apagado.
 */
class BloqueiosEExclusaoTest extends BaseDoPainelDoAtendimento {

	private static final String MENSAGEM_JID = "jid deve ser só dígitos, <número>@s.whatsapp.net ou <id>@g.us";

	private Resp bloquear(long n, String corpo) {
		return post("/numeros/" + n + "/bloqueios", corpo);
	}

	// --- CA14.17 ---

	@Test
	void ca14_17_post_normaliza_o_jid_201_com_a_linha_e_o_motivo_com_strip_ate_200_vazio_vira_null() {
		var r = bloquear(numA, "{\"jid\":\"5542999990001\",\"motivo\":\"  spam  \"}");
		assertThat(r.status()).as(r.corpo()).isEqualTo(201);
		assertThat(chaves(r.json())).containsExactly("numero_id", "jid", "motivo", "criado_em");
		assertThat(r.json().get("jid").asString()).isEqualTo(CLI);
		assertThat(r.json().get("motivo").asString()).isEqualTo("spam");
		assertThat(bloquear(numA, "{\"jid\":\"5542999990002\",\"motivo\":\"   \"}").json().get("motivo").isNull()).isTrue();
		assertThat(bloquear(numA, "{\"jid\":\"5542999990003\",\"motivo\":\"" + "m".repeat(201) + "\"}").status()).isEqualTo(422);
		assertThat(bloquear(numA, "{\"jid\":\"5542999990003\",\"motivo\":\"" + "m".repeat(200) + "\"}").status()).isEqualTo(201);
	}

	@Test
	void ca14_17_de_novo_atualiza_o_motivo_e_mantem_criado_em() {
		var a = bloquear(numA, "{\"jid\":\"" + CLI + "\",\"motivo\":\"um\"}");
		avancar(3600);
		var b = bloquear(numA, "{\"jid\":\"" + CLI + "\",\"motivo\":\"dois\"}");
		assertThat(b.json().get("motivo").asString()).isEqualTo("dois");
		assertThat(b.json().get("criado_em").asString()).isEqualTo(a.json().get("criado_em").asString());
		assertThat(contar("bloqueio_contato", "numero_id = ?", numA)).isEqualTo(1);
	}

	@Test
	void ca14_17_a_conversa_do_contato_neste_numero_vai_para_silenciada_com_evento_bloqueado_e_as_outras_nao_mudam() {
		long a = conversaDoAtendimento(numA, CLI, "ia", "A");
		long outroNumero = conversaDoAtendimento(numB, CLI, "ia", "B");
		long outroContato = conversaDoAtendimento(numA, CLI2, "ia", "C");
		bloquear(numA, "{\"jid\":\"" + CLI + "\"}");
		assertThat(estadoDe(numA, CLI)).isEqualTo("silenciada");
		assertThat(eventos(a)).anyMatch(e -> "bloqueado".equals(e.get("tipo")) && "bloqueio".equals(e.get("origem")));
		assertThat(estadoDe(numB, CLI)).isEqualTo("ia");
		assertThat(estadoDe(numA, CLI2)).isEqualTo("ia");
		assertThat(outroNumero + outroContato).isPositive();
	}

	@Test
	void ca14_17_bloqueio_antes_de_existir_conversa_vale_para_a_que_o_atendente_abrir_depois() {
		bloquear(numA, "{\"jid\":\"" + CLI + "\"}");
		clienteDiz("oi"); // webhook cria a conversa do atendimento
		assentar();
		assertThat(estadoDe(numA, CLI)).isEqualTo("silenciada");
	}

	@Test
	void ca14_17_get_lista_por_criado_em_desc_e_jid_com_as_colunas_da_tabela() {
		jdbc.sql("INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (?, ?, 'a', '2026-10-01T00:00:00'), "
				+ "(?, ?, NULL, '2026-10-02T00:00:00'), (?, ?, 'c', '2026-10-02T00:00:00')").params(numA, CLI, numA, CLI3, numA, CLI2).update();
		jdbc.sql("INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (?, ?, 'outro numero', '2026-10-03T00:00:00')")
				.params(numB, CLI).update();
		var r = get("/numeros/" + numA + "/bloqueios");
		assertThat(r.status()).isEqualTo(200);
		var jids = new ArrayList<String>();
		r.json().forEach(l -> jids.add(l.get("jid").asString()));
		assertThat(jids).containsExactly(CLI2, CLI3, CLI);
		assertThat(chaves(r.json().get(0))).containsExactly("numero_id", "jid", "motivo", "criado_em");
		assertThat(r.corpo()).doesNotContain("outro numero");
	}

	@Test
	void ca14_17_delete_200_ok_e_silenciada_volta_para_humano_nunca_para_ia() {
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		bloquear(numA, "{\"jid\":\"" + CLI + "\"}");
		var r = delete("/numeros/" + numA + "/bloqueios/" + CLI_TEL);
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo("{\"ok\":true}");
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		assertThat(contar("bloqueio_contato", "")).isZero();
		assertThat(c).isPositive();
	}

	@Test
	void ca14_17_desbloquear_quem_nao_esta_bloqueado_404() {
		var r = delete("/numeros/" + numA + "/bloqueios/" + CLI_TEL);
		assertThat(r.status()).isEqualTo(404);
		assertThat(r.detail()).isEqualTo("Contato não está bloqueado neste número");
	}

	@Test
	void ca14_17_numero_inexistente_404_sem_gravar_nada_nem_config() {
		jdbc.sql("DELETE FROM atendimento_config").update();
		var r = bloquear(9999, "{\"jid\":\"" + CLI + "\"}");
		assertThat(r.status()).isEqualTo(404);
		assertThat(r.detail()).isEqualTo("Número não encontrado");
		assertThat(contar("bloqueio_contato", "")).isZero();
		assertThat(contar("atendimento_config", "")).isZero();
		assertThat(get("/numeros/9999/bloqueios").status()).isEqualTo(404);
		assertThat(delete("/numeros/9999/bloqueios/" + CLI_TEL).status()).isEqualTo(404);
	}

	@ParameterizedTest
	@ValueSource(strings = {"120363000000000001@g.us", "1203630000000001-1600000000@g.us"})
	void ca14_17_grupo_422_bloqueio_e_de_um_contato(String jid) {
		var r = bloquear(numA, "{\"jid\":\"" + jid + "\"}");
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.detail()).startsWith("Bloqueio é de um contato (<número>@s.whatsapp.net), não de um grupo");
		assertThat(contar("bloqueio_contato", "")).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"100000000000001@lid", "status@broadcast"})
	void ca14_17_lid_e_broadcast_nao_sao_jid_valido_422_do_normalizar_jid(String jid) {
		// whatsapp.jid_valido so aceita [0-9]+@s.whatsapp.net e grupo: @lid e status@broadcast caem no normalizar_jid
		var r = bloquear(numA, "{\"jid\":\"" + jid + "\"}");
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.detail()).startsWith("jid deve ser só dígitos");
		assertThat(contar("bloqueio_contato", "")).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"abc", " ", "55 42", "@s.whatsapp.net"})
	void ca14_17_jid_invalido_422_com_a_mensagem_do_normalizar_jid(String jid) {
		var r = bloquear(numA, "{\"jid\":\"" + jid + "\"}");
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.detail()).isEqualTo(MENSAGEM_JID);
	}

	@ParameterizedTest
	@ValueSource(strings = {"abc", "%20", "x@y"})
	void ca14_17_desbloqueio_com_jid_malformado_na_url_422(String jid) {
		bloquearNoBanco(numA, CLI);
		var r = delete("/numeros/" + numA + "/bloqueios/" + jid);
		assertThat(r.status()).isIn(400, 422);
		if (r.status() == 422) {
			assertThat(r.detail()).isEqualTo(MENSAGEM_JID);
		}
		assertThat(contar("bloqueio_contato", "")).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(strings = {"..%2F..%2Fx", "%2e%2e", "..", "%E2%80%AE5542999990001", "5542999990001%00", "a;b"})
	void ca14_17_path_traversal_no_desbloqueio_nao_muda_nada_no_banco(String jid) {
		bloquearNoBanco(numA, CLI);
		var antes = tabela("bloqueio_contato");
		var r = delete("/numeros/" + numA + "/bloqueios/" + jid);
		assertThat(r.status()).isIn(400, 404, 405, 422);
		assertThat(tabela("bloqueio_contato")).isEqualTo(antes);
	}

	@Test
	void ca14_17_bloqueio_no_meio_de_uma_rajada_de_mensagens_deixa_a_conversa_silenciada() {
		clienteDiz("oi");
		assentar();
		var tarefas = new ArrayList<Callable<Object>>();
		for (int i = 0; i < 5; i++) {
			final int n = i;
			tarefas.add(() -> {
				clienteDiz("msg " + n);
				return null;
			});
		}
		tarefas.add(() -> bloquear(numA, "{\"jid\":\"" + CLI + "\"}"));
		emParalelo(tarefas);
		assentar();
		assertThat(estadoDe(numA, CLI)).isEqualTo("silenciada");
	}

	// --- CA14.18 ---

	@Test
	void ca14_18_apaga_so_aquele_numero_e_jid_com_as_contagens_na_ordem_da_d8_com_conversa() {
		// port: test_ca08_5_apaga_so_aquele_numero_e_jid
		long c = conversaDoAtendimento(numA, CLI, "ia", "Ana");
		long outro = conversaDoAtendimento(numB, CLI, "ia", "Ana B");
		mensagem(c, "user", "oi", "2026-10-12T09:00:00", "W1");
		mensagem(c, "assistant", "ola", "2026-10-12T09:00:01", null);
		mensagem(outro, "user", "oi b", "2026-10-12T09:00:00", "W2");
		semearPedido(c, "p1", "real", "2026-10-12T09:00:00", "2026-10-12T09:00:02", null, null);
		semearEvento(c, "estado", "ia", "humano", "painel", "{}", "2026-10-12T09:00:03");
		usoDe(c, CLI, 0.1, "2026-10-12T09:00:04");
		var r = delete("/contatos/" + numA + "/" + CLI_TEL);
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo("{\"conversas\":1,\"assistente_fios\":0,\"mensagens\":2,\"pedidos\":1,\"eventos\":1,\"uso_anonimizado\":1}");
		assertThat(conversaId(numA, CLI)).isNull();
		assertThat(conversaId(numB, CLI)).isEqualTo(outro);
		assertThat(mensagensDe(numB, CLI)).hasSize(1);
	}

	@Test
	void ca14_18_sem_conversa_ou_segunda_chamada_devolve_zeros_na_outra_ordem() {
		var r = delete("/contatos/" + numA + "/" + CLI_TEL);
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo("{\"conversas\":0,\"mensagens\":0,\"pedidos\":0,\"eventos\":0,\"uso_anonimizado\":0,\"assistente_fios\":0}");
		conversaDoAtendimento(numA, CLI, "ia", "A");
		delete("/contatos/" + numA + "/" + CLI_TEL);
		assertThat(delete("/contatos/" + numA + "/" + CLI_TEL).corpo()).isEqualTo(r.corpo());
	}

	@Test
	void ca14_18_uso_vira_apagado_o_bloqueio_fica_e_mensagem_enviada_perde_a_conversa() {
		// port: test_ca08_5_uso_vira_apagado..., test_ca08_5_bloqueio_e_mantido...
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		usoDe(c, CLI, 0.5, "2026-10-12T09:00:00");
		bloquearNoBanco(numA, CLI);
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, 'BOT1', ?, '2026-10-12T09:00:00')")
				.params(numA, c).update();
		delete("/contatos/" + numA + "/" + CLI_TEL);
		assertThat(jdbc.sql("SELECT jid FROM uso").query(String.class).list()).containsExactly("(apagado)");
		assertThat(contar("bloqueio_contato", "numero_id = ?", numA)).isEqualTo(1);
		assertThat(contar("mensagem_enviada", "wa_msg_id = 'BOT1' AND conversa_id IS NULL")).isEqualTo(1);
	}

	@Test
	void ca14_18_grupo_422_a_exclusao_de_dados_e_de_um_contato_e_a_conversa_do_grupo_fica() {
		// port: test_ca08_5_grupo_com_conversa_existente_nao_e_apagado
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, criada_em) VALUES "
				+ "(?, ?, 'grupo', 'MODULO', NULL, 'atendimento', 1, '2026-10-01T00:00:00')").params(numA, GRUPO_A).update();
		var r = delete("/contatos/" + numA + "/" + GRUPO_A);
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.detail()).startsWith("A exclusão de dados é de um contato (<número>@s.whatsapp.net), não de um grupo");
		assertThat(conversaId(numA, GRUPO_A)).isNotNull();
	}

	@Test
	void ca14_18_jid_invalido_numero_inexistente_e_numero_id_invalido() {
		assertThat(delete("/contatos/" + numA + "/abc").detail()).isEqualTo(MENSAGEM_JID);
		var r = delete("/contatos/9999/" + CLI_TEL);
		assertThat(r.status()).isEqualTo(404);
		assertThat(r.detail()).isEqualTo("Número não encontrado");
		for (String id : List.of("0", "-1", "abc", "99999999999999999999999")) {
			assertThat(delete("/contatos/" + id + "/" + CLI_TEL).status()).isEqualTo(422);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"..%2F..%2Fx", "%2e%2e", "%E2%80%AE5542999990001", "5542999990001%00"})
	void ca14_18_caminho_do_ataque_400_firewall_e_nada_apagado(String jid) {
		conversaDoAtendimento(numA, CLI, "ia", "A");
		var r = delete("/contatos/" + numA + "/" + jid);
		assertThat(r.status()).isIn(400, 404, 405, 422);
		assertThat(conversaId(numA, CLI)).isNotNull();
	}

	@Test
	void ca14_18_get_e_post_no_mesmo_caminho_dao_405_e_nao_apagam() {
		conversaDoAtendimento(numA, CLI, "ia", "A");
		assertThat(get("/contatos/" + numA + "/" + CLI_TEL).status()).isEqualTo(405);
		assertThat(post("/contatos/" + numA + "/" + CLI_TEL, "{}").status()).isEqualTo(405);
		assertThat(conversaId(numA, CLI)).isNotNull();
	}

	@Test
	void ca14_18_espera_o_lock_da_conversa_e_o_lock_de_outro_numero_nao_segura() throws Exception {
		// port: test_ca08_5_espera_o_lock_da_conversa, test_ca08_5_lock_de_outro_numero_nao_bloqueia
		conversaDoAtendimento(numA, CLI, "ia", "A");
		var segurando = new CountDownLatch(1);
		var soltar = new CountDownLatch(1);
		var t = new Thread(Propaga.run(() -> locks.comLock(numA, CLI, () -> {
			segurando.countDown();
			try {
				soltar.await(10, TimeUnit.SECONDS);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return null;
		})));
		t.start();
		assertThat(segurando.await(5, TimeUnit.SECONDS)).isTrue();
		var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
		try {
			var futuro = pool.submit(Propaga.call(() -> delete("/contatos/" + numA + "/" + CLI_TEL)));
			Thread.sleep(500);
			assertThat(futuro.isDone()).as("espera o lock").isFalse();
			assertThat(conversaId(numA, CLI)).isNotNull();
			// o lock de outro numero nao segura
			assertThat(delete("/contatos/" + numB + "/" + CLI_TEL).status()).isEqualTo(200);
			soltar.countDown();
			assertThat(futuro.get(10, TimeUnit.SECONDS).status()).isEqualTo(200);
			assertThat(conversaId(numA, CLI)).isNull();
		}
		finally {
			soltar.countDown();
			pool.shutdownNow();
			t.join();
		}
	}

	@Test
	void ca14_18_duas_exclusoes_simultaneas_contam_uma_vez_e_o_cliente_que_volta_abre_conversa_nova() {
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		mensagem(c, "user", "oi", "2026-10-12T09:00:00", null);
		var tarefas = new ArrayList<Callable<Resp>>();
		for (int i = 0; i < 2; i++) {
			tarefas.add(() -> delete("/contatos/" + numA + "/" + CLI_TEL));
		}
		var rs = emParalelo(tarefas);
		assertThat(rs.stream().map(r -> r.json().get("conversas").asInt()).reduce(0, Integer::sum)).isEqualTo(1);
		clienteDiz("voltei");
		assentar();
		Long nova = conversaId(numA, CLI);
		assertThat(nova).isNotNull().isNotEqualTo(c);
		assertThat(mensagensDe(numA, CLI)).hasSize(1);
	}
}
