package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA14.6 e CA14.7 (spec 14, garantias 7 e 9): {@code POST /api/atendimento/conversas/{id}/mensagens}, o envio pela conversa.
 * Portado de atendimento/test_qa_spec25_envio.py (CA25.1 a CA25.10) e de test_qa_spec06_envio.py. Evolution so a falsa.
 * O {@code sendText} sai pela instancia da conversa; a Anthropic nunca recebe pedido.
 */
@Import(EnvioPelaConversaTest.EsperaCurta.class)
class EnvioPelaConversaTest extends BaseDoPainelDoAtendimento {

	@TestConfiguration
	static class EsperaCurta {

		@Bean
		@Primary
		EsperaDoLockDeTeste esperaDoLockDeTeste() {
			return new EsperaDoLockDeTeste();
		}
	}

	@Autowired
	EsperaDoLockDeTeste espera;
	long conv;

	@BeforeEach
	void preparar() {
		espera.espera = Duration.ofSeconds(20);
		conv = conversaDoAtendimento(numA, CLI, "ia", "Ana");
	}

	@AfterEach
	void soltar() {
		espera.espera = Duration.ofSeconds(20);
	}

	private List<Enviado> daInstancia(String instancia) {
		return envios().stream().filter(e -> e.instancia().equals(instancia)).toList();
	}

	// --- CA14.6: ordem das validacoes ---

	@Test
	void ca14_6_envio_certo_201_com_mensagem_e_uma_vez_so_pela_instancia_da_conversa() {
		// CA25.3 / port: test_ca25_3_envia_uma_vez_pela_instancia_certa_e_grava_na_conversa_certa
		var r = enviarMensagem(conv, CH1, "  Olá, tudo bem?  ");
		assertThat(r.status()).as(r.corpo()).isEqualTo(201);
		assertThat(chaves(r.json())).containsExactly("chave", "estado", "mensagem");
		assertThat(r.json().get("estado").asString()).isEqualTo("enviado");
		assertThat(r.json().get("mensagem").get("papel").asString()).isEqualTo("atendente");
		assertThat(r.json().get("mensagem").get("texto").asString()).isEqualTo("Olá, tudo bem?");
		assertThat(r.json().get("mensagem").get("origem_envio").asString()).isEqualTo("painel");
		assertThat(envios()).hasSize(1);
		assertThat(envios().getFirst().instancia()).isEqualTo("atend-a");
		// o Python manda o jid inteiro no "number" do sendText (canal.py)
		assertThat(envios().getFirst().number()).isEqualTo(CLI);
		assertThat(papeis(numA, CLI)).containsExactly("atendente");
	}

	@Test
	void ca14_6_mesmo_cliente_em_dois_numeros_sai_pelo_numero_da_conversa() {
		// CA25.3 / CA14.19
		long b = conversaDoAtendimento(numB, CLI, "ia", "Ana B");
		assertThat(enviarMensagem(b, CH1, "da B").status()).isEqualTo(201);
		assertThat(daInstancia("atend-b")).hasSize(1);
		assertThat(daInstancia("atend-a")).isEmpty();
		assertThat(mensagensDe(numA, CLI)).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "   ", "\n\t "})
	void ca14_6_texto_vazio_ou_so_espacos_422_escreva_a_mensagem_sem_efeito(String texto) {
		var r = enviarMensagem(conv, CH1, texto);
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.detail()).isEqualTo("escreva a mensagem");
		assertThat(envios()).isEmpty();
		assertThat(reserva(CH1)).isNull();
	}

	@Test
	void ca14_6_limite_de_10000_pontos_de_codigo_depois_do_strip() {
		// CA25.9 / port: test_ca25_9_limite_conta_depois_do_strip, test_ca25_9_emoji_conta_por_caractere_nao_por_byte
		assertThat(enviarMensagem(conv, CH1, EMOJI.repeat(10000)).status()).isEqualTo(201);
		var r = enviarMensagem(conv, CH2, EMOJI.repeat(10001));
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.detail()).isEqualTo("a mensagem passa de 10000 caracteres");
		assertThat(enviarMensagem(conv, CH3, FAMILIA.repeat(2001)).detail()).isEqualTo("a mensagem passa de 10000 caracteres");
		assertThat(enviarMensagem(conv, "44444444-4444-4444-8444-444444444444", "  " + "a".repeat(10000) + "  ").status())
				.isEqualTo(201);
	}

	@Test
	void ca14_6_controle_e_surrogate_dao_422_com_o_texto_do_python_e_n_e_tab_passam() {
		var ctrl = enviarMensagem(conv, CH1, "a\u0007b");
		assertThat(ctrl.status()).isEqualTo(422);
		assertThat(ctrl.detail()).isEqualTo("texto com caractere de controle");
		var sur = post("/conversas/" + conv + "/mensagens", "{\"chave\":\"" + CH1 + "\",\"texto\":\"par\\ud83dsolto\"}");
		assertThat(sur.status()).isEqualTo(422);
		assertThat(sur.tipos422().getFirst()).isEqualTo("string_unicode"); // D16: surrogate escapado no JSON
		assertThat(enviarMensagem(conv, CH2, "linha1\nlinha2\tx").status()).isEqualTo(201);
	}

	@Test
	void ca14_6_texto_e_validado_antes_da_chave() {
		var r = enviarMensagem(conv, "nao-e-uuid", "   ");
		assertThat(r.detail()).isEqualTo("escreva a mensagem");
	}

	@ParameterizedTest
	@ValueSource(strings = {"nao-e-uuid", "11111111-1111-1111-8111-111111111111", "11111111111141118111111111111111",
			"{11111111-1111-4111-8111-111111111111}", "urn:uuid:11111111-1111-4111-8111-111111111111"})
	void ca14_6_chave_que_nao_e_uuid_v4_canonico_422(String chave) {
		var r = enviarMensagem(conv, chave, "oi");
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.detail()).isEqualTo("chave inválida: use um UUID v4");
		assertThat(envios()).isEmpty();
	}

	@Test
	void ca14_6_chave_em_maiuscula_e_aceita_devolvida_em_minuscula_e_nao_duplica() {
		// CA25.4
		String maiuscula = "AAAAAAAA-AAAA-4AAA-8AAA-AAAAAAAAAAAA";
		var a = enviarMensagem(conv, maiuscula, "oi");
		assertThat(a.status()).isEqualTo(201);
		assertThat(a.json().get("chave").asString()).isEqualTo(maiuscula.toLowerCase());
		assertThat(enviarMensagem(conv, maiuscula.toLowerCase(), "oi").status()).isEqualTo(200);
		assertThat(envios()).hasSize(1);
	}

	@Test
	void ca14_6_pydantic_acima_de_128_e_40000_string_too_long_sem_eco_ausente_missing_tipo_string_type() {
		// CA25.12 v2
		var chaveLonga = enviarMensagem(conv, "c".repeat(129), "oi");
		assertThat(chaveLonga.tipos422()).containsExactly("string_too_long");
		assertThat(chaveLonga.corpo()).doesNotContain("cccccccc");
		var textoLongo = enviarMensagem(conv, CH1, "t".repeat(40001));
		assertThat(textoLongo.tipos422()).containsExactly("string_too_long");
		assertThat(textoLongo.corpo()).doesNotContain("tttttttt");
		assertThat(post("/conversas/" + conv + "/mensagens", "{\"texto\":\"oi\"}").tipos422()).containsExactly("missing");
		assertThat(post("/conversas/" + conv + "/mensagens", "{\"chave\":1,\"texto\":\"oi\"}").tipos422())
				.containsExactly("string_type");
		assertThat(post("/conversas/" + conv + "/mensagens", "{\"chave\":\"" + CH1 + "\",\"texto\":123}").tipos422())
				.containsExactly("string_type");
	}

	@Test
	void ca14_6_conversa_inexistente_sem_linha_no_atendimento_ou_numero_sumido_404() {
		assertThat(enviarMensagem(9999, CH1, "oi").detail()).isEqualTo("Conversa de atendimento não encontrada");
		assertThat(post("/conversas/" + conv + "/mensagens", "{lixo").status()).isEqualTo(422);
		// conversa de agente (sem linha no atendimento) CA25.3
		jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, ativo, criado_em, atualizado_em) VALUES ('ag', 'p', 'm', 1, "
				+ "'2026-10-01T00:00:00', '2026-10-01T00:00:00')").update();
		long agente = jdbc.sql("SELECT max(id) FROM agente").query(Long.class).single();
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_id, autorizada, criada_em) VALUES (?, ?, "
				+ "'individual', 'AGENTE', ?, 1, '2026-10-01T00:00:00')").params(numA, CLI2, agente).update();
		var r = enviarMensagem(conversaId(numA, CLI2), CH1, "oi");
		assertThat(r.status()).isEqualTo(404);
		assertThat(envios()).isEmpty();
	}

	@Test
	void ca14_6_chave_com_outro_texto_ou_outra_conversa_409_chave_reutilizada_e_igual_depois_do_strip_conta_como_o_mesmo() {
		// CA25.4
		assertThat(enviarMensagem(conv, CH1, "oi").status()).isEqualTo(201);
		var outroTexto = enviarMensagem(conv, CH1, "tchau");
		assertThat(outroTexto.status()).isEqualTo(409);
		assertThat(outroTexto.detail()).isEqualTo("chave_reutilizada");
		long outra = conversaDoAtendimento(numA, CLI2, "ia", "B");
		assertThat(enviarMensagem(outra, CH1, "oi").detail()).isEqualTo("chave_reutilizada");
		assertThat(enviarMensagem(conv, CH1, "   oi  ").status()).isEqualTo(200);
		assertThat(envios()).hasSize(1);
	}

	@Test
	void ca14_6_chave_ja_enviada_devolve_200_com_a_mensagem_sem_reenviar() {
		var a = enviarMensagem(conv, CH1, "oi");
		var b = enviarMensagem(conv, CH1, "oi");
		assertThat(b.status()).isEqualTo(200);
		assertThat(b.json().get("estado").asString()).isEqualTo("enviado");
		assertThat(b.json().get("mensagem").get("id").asLong()).isEqualTo(a.json().get("mensagem").get("id").asLong());
		assertThat(envios()).hasSize(1);
	}

	@Test
	void ca14_6_incerto_da_202_com_mensagem_null() {
		reservar(CH1, conv, numA, sha256("oi"), "incerto", agoraMais(-10));
		var r = enviarMensagem(conv, CH1, "oi");
		assertThat(r.status()).isEqualTo(202);
		assertThat(r.json().get("estado").asString()).isEqualTo("incerto");
		assertThat(r.json().get("mensagem").isNull()).isTrue();
		assertThat(envios()).isEmpty();
	}

	@Test
	void ca14_6_o_desfecho_da_chave_vem_antes_de_qualquer_conferencia() {
		assertThat(enviarMensagem(conv, CH1, "oi").status()).isEqualTo(201);
		jdbc.sql("UPDATE numero SET ativo = FALSE WHERE id = ?").param(numA).update();
		assertThat(enviarMensagem(conv, CH1, "oi").status()).as("chave com desfecho nao confere o numero").isEqualTo(200);
	}

	@Test
	void ca14_6_enviando_recente_409_em_andamento_e_300s_exatos_ainda_nao_venceu() {
		// CA25.7 / port: test_ca25_7_reserva_enviando_recente..., test_ca25_7_fronteira_exata_dos_300s_ainda_nao_venceu
		reservar(CH1, conv, numA, sha256("oi"), "enviando", agoraMais(-300));
		var r = enviarMensagem(conv, CH1, "oi");
		assertThat(r.status()).isEqualTo(409);
		assertThat(r.detail()).isEqualTo("em_andamento");
		assertThat(envios()).isEmpty();
	}

	@Test
	void ca14_6_enviando_ha_mais_de_300s_vira_incerto_com_202_sem_enviar() {
		// CA25.7 / port: test_ca25_7_reserva_enviando_vencida_vira_incerto
		reservar(CH1, conv, numA, sha256("oi"), "enviando", agoraMais(-301));
		var r = enviarMensagem(conv, CH1, "oi");
		assertThat(r.status()).isEqualTo(202);
		assertThat(reserva(CH1).get("estado")).isEqualTo("incerto");
		assertThat(envios()).isEmpty();
		// a reserva ja enviada nunca regride com o tempo
		reservar(CH2, conv, numA, sha256("x"), "enviado", agoraMais(-5000));
		avancar(100_000);
		tokenDoDono = tokenDoDono(); // o token de 1 h expirou com o relogio
		assertThat(enviarMensagem(conv, CH2, "x").status()).isEqualTo(200);
		assertThat(reserva(CH2).get("estado")).isEqualTo("enviado");
	}

	@Test
	void ca14_6_conferencias_grupo_nao_autorizada_outro_destino_numero_inativo_ou_desconectado_409() {
		// CA25.9 / port: test_ca25_9_numero_inativo_desconectado_e_conversa_nao_autorizada, ..._grupo_recusado
		jdbc.sql("UPDATE conversa SET autorizada = FALSE WHERE id = ?").param(conv).update();
		assertThat(enviarMensagem(conv, CH1, "oi").detail()).isEqualTo("conversa_nao_autorizada");
		jdbc.sql("UPDATE conversa SET autorizada = TRUE, tipo_jid = 'grupo' WHERE id = ?").param(conv).update();
		assertThat(enviarMensagem(conv, CH1, "oi").detail()).isEqualTo("conversa_nao_autorizada");
		jdbc.sql("UPDATE conversa SET tipo_jid = 'individual', destino_modulo = 'outro' WHERE id = ?").param(conv).update();
		assertThat(enviarMensagem(conv, CH1, "oi").detail()).isEqualTo("conversa_nao_autorizada");
		jdbc.sql("UPDATE conversa SET destino_modulo = 'atendimento' WHERE id = ?").param(conv).update();
		jdbc.sql("UPDATE numero SET ativo = FALSE WHERE id = ?").param(numA).update();
		var inativo = enviarMensagem(conv, CH1, "oi");
		assertThat(inativo.status()).isEqualTo(409);
		assertThat(inativo.detail()).isEqualTo("numero_indisponivel");
		jdbc.sql("UPDATE numero SET ativo = TRUE, status = 'desconectado' WHERE id = ?").param(numA).update();
		assertThat(enviarMensagem(conv, CH1, "oi").detail()).isEqualTo("numero_indisponivel");
		assertThat(envios()).isEmpty();
		assertThat(reserva(CH1)).as("numero desconectado nao deixa reserva presa").isNull();
	}

	@Test
	void ca14_6_lock_ocupado_409_conversa_ocupada_sem_reserva_e_sem_envio() throws Exception {
		// CA25.6 / port: test_ca25_6_lock_ocupado_409_sem_reserva_e_sem_envio
		espera.espera = Duration.ofMillis(300);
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
		var r = enviarMensagem(conv, CH1, "oi");
		soltar.countDown();
		t.join();
		assertThat(r.status()).isEqualTo(409);
		assertThat(r.detail()).isEqualTo("conversa_ocupada");
		assertThat(reserva(CH1)).isNull();
		assertThat(envios()).isEmpty();
	}

	@Test
	void ca14_6_21o_envio_do_numero_em_60s_429_limite_e_o_minuto_conta_criado_em_maior_ou_igual() {
		// CA25.9 / port: test_ca25_9_21o_envio_no_minuto_429
		for (int i = 0; i < 20; i++) {
			reservar("00000000-0000-4000-8000-0000000000%02d".formatted(i), conv, numA, "s" + i, "enviado", agoraMais(-60));
		}
		var r = enviarMensagem(conv, CH1, "oi");
		assertThat(r.status()).isEqualTo(429);
		assertThat(r.detail()).isEqualTo("limite");
		assertThat(envios()).isEmpty();
		jdbc.sql(
				"UPDATE atendimento_envio_painel SET criado_em = ? WHERE ctid = (SELECT ctid FROM atendimento_envio_painel WHERE chave LIKE '00000000-%' ORDER BY ctid LIMIT 1)")
				.param(agoraMais(-61))
				.update();
		assertThat(enviarMensagem(conv, CH1, "oi").status()).as("19 no minuto: passa").isEqualTo(201);
	}

	@Test
	void ca14_6_falhas_certas_nao_estouram_o_limite_nem_deixam_reserva() {
		evo.falhar("sendtext", "400");
		for (int i = 0; i < 25; i++) {
			assertThat(enviarMensagem(conv, "00000000-0000-4000-8000-0000000000%02d".formatted(i), "oi").status()).isEqualTo(502);
		}
		assertThat(contar("atendimento_envio_painel", "")).isZero();
	}

	// --- CA14.7: desfecho ---

	@Test
	void ca14_7_falha_certa_502_nao_enviada_apaga_a_reserva_e_a_mesma_chave_envia_depois() {
		// CA25.7 / port: test_ca25_7_falha_certa_502_apaga_reserva_e_mesma_chave_envia_depois
		evo.falhar("sendtext", "400");
		var r = enviarMensagem(conv, CH1, "oi");
		assertThat(r.status()).isEqualTo(502);
		assertThat(r.detail()).isEqualTo("nao_enviada");
		assertThat(reserva(CH1)).isNull();
		evo.curar("sendtext");
		assertThat(enviarMensagem(conv, CH1, "oi").status()).isEqualTo(201);
	}

	@Test
	void ca14_7_ok_sem_key_id_e_enviado_201_sem_wa_msg_id_como_no_canal_do_python() {
		// canal.py: a Evolution respondeu 2xx sem key.id -> Envio(ok=True, wa_msg_id=None); o eco sai pelo texto (em duvida)
		evo.falhar("sendtext", "sem_key_id");
		var r = enviarMensagem(conv, CH1, "oi");
		assertThat(r.status()).isEqualTo(201);
		assertThat(r.json().get("estado").asString()).isEqualTo("enviado");
		assertThat(reserva(CH1).get("estado")).isEqualTo("enviado");
		assertThat(reserva(CH1).get("wa_msg_id")).isNull();
	}

	@ParameterizedTest
	@ValueSource(strings = {"timeout", "500", "recusada"})
	void ca14_7_falha_incerta_202_mantem_a_reserva_e_a_nova_tentativa_nao_envia(String modo) {
		// CA25.7 / port: test_ca25_7_falha_incerta_202_mantem_reserva_e_nova_tentativa_nao_envia
		evo.falhar("sendtext", modo);
		var r = enviarMensagem(conv, CH1, "oi");
		assertThat(r.status()).isEqualTo(202);
		assertThat(r.json().get("estado").asString()).isEqualTo("incerto");
		assertThat(reserva(CH1).get("estado")).isEqualTo("incerto");
		evo.curar("sendtext");
		int antes = todosOsEnvios().size();
		assertThat(enviarMensagem(conv, CH1, "oi").status()).isEqualTo(202);
		assertThat(todosOsEnvios()).hasSize(antes);
	}

	@Test
	void ca14_7_reserva_fica_enviado_com_wa_msg_id_e_mensagem_id_e_so_o_hash_do_texto() {
		// CA25.10 / port: test_ca25_10_tabela_nao_tem_coluna_de_texto
		var r = enviarMensagem(conv, CH1, "segredo-do-cliente");
		var linha = reserva(CH1);
		assertThat(linha.get("estado")).isEqualTo("enviado");
		assertThat(linha.get("wa_msg_id")).isNotNull();
		assertThat(((Number) linha.get("mensagem_id")).longValue()).isEqualTo(r.json().get("mensagem").get("id").asLong());
		assertThat(linha.get("texto_sha256")).isEqualTo(sha256("segredo-do-cliente"));
		assertThat(linha.get("login")).isEqualTo("master");
		assertThat(linha.values().stream().map(String::valueOf)).noneMatch(v -> v.contains("segredo-do-cliente"));
		assertThat(log.tudo()).doesNotContain("segredo-do-cliente");
	}

	@Test
	void ca14_7_usuario_e_login_da_sessao_vao_na_reserva() {
		long u = criarUsuario("maria", java.util.Map.of("atendimento_envio", "editar"));
		var r = http("POST", API + "/conversas/" + conv + "/mensagens", tokenDoUsuario(u),
				"{\"chave\":\"" + CH1 + "\",\"texto\":\"oi\"}");
		assertThat(r.status()).isEqualTo(201);
		assertThat(reserva(CH1).get("login")).isEqualTo("maria");
		assertThat(((Number) reserva(CH1).get("usuario_id")).longValue()).isEqualTo(u);
	}

	@Test
	void ca14_7_estado_ia_vira_humano_com_origem_painel_mensagem_e_sai_da_fila() {
		// CA25.8 / port: test_ca25_8_ia_vira_humano_com_origem_painel_e_sai_da_fila
		aguardando(conv, "2026-10-12T09:00:00", "x", 0);
		jdbc.sql("UPDATE atendimento_conversa SET estado = 'ia' WHERE conversa_id = ?").param(conv).update();
		enviarMensagem(conv, CH1, "oi");
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		assertThat(linhaDe(conv).get("aguardando_humano_desde")).isNull();
		assertThat(eventos(conv)).anyMatch(e -> "painel_mensagem".equals(e.get("origem")));
	}

	@Test
	void ca14_7_silenciada_fica_humano_fica_sem_evento_novo_e_bloqueado_recebe() {
		// CA25.8
		jdbc.sql("UPDATE atendimento_conversa SET estado = 'silenciada' WHERE conversa_id = ?").param(conv).update();
		enviarMensagem(conv, CH1, "oi");
		assertThat(estadoDe(numA, CLI)).isEqualTo("silenciada");
		jdbc.sql("UPDATE atendimento_conversa SET estado = 'humano' WHERE conversa_id = ?").param(conv).update();
		int antes = eventos(conv).size();
		enviarMensagem(conv, CH2, "de novo");
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		assertThat(eventos(conv)).hasSize(antes);
		bloquearNoBanco(numA, CLI);
		assertThat(enviarMensagem(conv, CH3, "para bloqueado").status()).isEqualTo(201);
	}

	@Test
	void ca14_7_falha_ao_gravar_o_historico_nao_reenvia_marca_enviado_sem_mensagem_e_loga_error() {
		// CA25.5 / port: test_ca25_5_falha_ao_gravar_historico_nao_reenvia_e_marca_enviado
		PostgresDeTeste.gatilho("falha_hist", "BEFORE INSERT", "mensagem", "NEW.papel = 'atendente'", "x");
		try {
			enviarMensagem(conv, CH1, "oi");
			assertThat(envios()).hasSize(1);
			assertThat(reserva(CH1).get("estado")).isEqualTo("enviado");
			assertThat(reserva(CH1).get("mensagem_id")).isNull();
			assertThat(log.tem("ERROR", "Atendimento: falha ao registrar o envio pelo painel na conversa " + conv)).isTrue();
		}
		finally {
			PostgresDeTeste.removerGatilho("falha_hist");
		}
		assertThat(enviarMensagem(conv, CH1, "oi").status()).isEqualTo(200);
		assertThat(envios()).hasSize(1);
	}

	@Test
	void ca14_7_mensagem_enviada_gravada_antes_de_soltar_o_lock_e_o_eco_durante_o_sendtext_e_ignorado() throws Exception {
		// CA25.5 / port: test_ca25_5_eco_durante_o_sendtext_nao_vira_mensagem_do_colaborador_nem_muda_estado_de_novo
		var eco = new ArrayList<Thread>();
		evo.antesDeResponderSendText((pedido, idDaResposta) -> {
			var t = new Thread(Propaga.run(() -> postar("atend-a", msg(CLI, idDaResposta).deMim().texto("oi"))));
			eco.add(t);
			t.start();
			Thread.sleep(300); // o eco chega e espera o lock da conversa
		});
		var r = enviarMensagem(conv, CH1, "oi");
		for (var t : eco) {
			t.join(20_000);
		}
		assertThat(r.status()).isEqualTo(201);
		assertThat(papeis(numA, CLI)).containsExactly("atendente");
		assertThat(eventos(conv).stream().filter(e -> "painel_mensagem".equals(e.get("origem"))).count()).isLessThanOrEqualTo(1);
		assertThat(contar("mensagem_enviada", "numero_id = ?", numA)).isEqualTo(1);
	}

	@Test
	void ca14_7_mesma_chave_em_10_threads_um_sendtext_um_201_e_o_resto_200_ou_409() {
		// CA25.4 / port: test_ca25_4_mesma_chave_em_paralelo_envia_uma_vez
		var tarefas = new ArrayList<Callable<Resp>>();
		for (int i = 0; i < 10; i++) {
			tarefas.add(() -> enviarMensagem(conv, CH1, "oi"));
		}
		var rs = emParalelo(tarefas);
		assertThat(envios()).hasSize(1);
		assertThat(rs.stream().filter(r -> r.status() == 201)).hasSize(1);
		assertThat(rs.stream().filter(r -> r.status() != 201 && r.status() != 200 && r.status() != 409)).isEmpty();
		assertThat(rs.stream().filter(r -> r.status() == 409).map(Resp::detail)).allMatch("em_andamento"::equals);
		assertThat(papeis(numA, CLI)).containsExactly("atendente");
	}

	@Test
	void ca14_7_chaves_diferentes_em_paralelo_enviam_cada_uma() {
		// port: test_ca25_4_chaves_diferentes_em_paralelo_enviam_cada_uma
		var tarefas = new ArrayList<Callable<Resp>>();
		for (int i = 0; i < 5; i++) {
			final String chave = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaa0" + i;
			final String texto = "msg " + i;
			tarefas.add(() -> enviarMensagem(conv, chave, texto));
		}
		var rs = emParalelo(tarefas);
		assertThat(rs.stream().map(Resp::status)).containsOnly(201);
		assertThat(envios()).hasSize(5);
	}

	@Test
	void ca14_7_excecao_do_canal_nao_deixa_lock_nem_trava_presos_e_nao_vaza_texto_token_nem_chave() {
		// CA25.7 / CA25.10 / port: test_ca25_7_excecao_do_canal_nao_vaza_texto_e_nao_deixa_lock_preso
		evo.falhar("sendtext", "recusada");
		var r = enviarMensagem(conv, CH1, "texto-secreto-xyz");
		assertThat(r.status()).isIn(502, 202);
		assertThat(r.corpo()).doesNotContain("texto-secreto-xyz").doesNotContain(br.com.confirmia.assistente.numeros.EvolutionFalsa.CHAVE);
		assertThat(log.tudo()).doesNotContain("texto-secreto-xyz").doesNotContain(br.com.confirmia.assistente.numeros.EvolutionFalsa.CHAVE);
		assertThat(locks.quantos()).isZero();
		assertThat(travas.quantas()).isZero();
	}

	@Test
	void ca14_7_erros_nao_trazem_texto_nem_token() {
		// CA25.10
		for (String modo : List.of("500", "404")) {
			evo.falhar("sendtext", modo);
			var r = enviarMensagem(conv, "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa" + modo.length(), "texto-secreto-xyz");
			assertThat(r.corpo()).doesNotContain("texto-secreto-xyz").doesNotContain("token-da-atend-a");
		}
	}

	// --- varios resultados do canal com status real ---

	static List<String> modosCertos() {
		// 500 e a conexao que cai sem resposta sao incertas no Python (canal.py: recusado so e o 4xx; incerto e o que nao e ConnectError)
		return List.of("400", "404", "302");
	}

	@ParameterizedTest
	@MethodSource("modosCertos")
	void ca14_7_cada_falha_certa_da_evolution_e_502_nao_enviada(String modo) {
		evo.falhar("sendtext", modo);
		var r = enviarMensagem(conv, CH1, "oi");
		assertThat(r.status()).isEqualTo(502);
		assertThat(r.detail()).isEqualTo("nao_enviada");
		assertThat(reserva(CH1)).isNull();
	}
}
