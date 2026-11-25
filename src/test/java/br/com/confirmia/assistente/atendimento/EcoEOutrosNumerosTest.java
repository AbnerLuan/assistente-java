package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA12.7 (eco e outros números, roteamento.py:668-691) e CA12.9 (conversas que não são do módulo, :703-718 e :232-238).
 */
@Timeout(180)
class EcoEOutrosNumerosTest extends BaseDoAtendimento {

	private void registrarEnviada(long numeroId, String waMsgId, Long conversaId) {
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, ?, ?, ?)")
				.params(numeroId, waMsgId, conversaId, "2026-10-12T10:00:00").update();
	}

	// port: test_spec04_atendimento.py::test_ca04_6_fromme_com_registro_nao_e_atendente
	@Test
	void ca12_7_fromme_com_registro_neste_numero_e_eco_e_nao_grava_nada() {
		clienteDiz("oi");
		esperarMensagens(numA, CLI, 1);
		long c = conversaId(numA, CLI);
		registrarEnviada(numA, "BOT-ECO-1", c);
		postar("atend-a", msg(CLI, "BOT-ECO-1").deMim().texto("resposta do bot"));
		aquietarAtendimento();
		assertThat(papeis(numA, CLI)).containsExactly("user");
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
		assertThat(eventos(c)).isEmpty();
		assertThat(log.tem("DEBUG", "Eco do envio BOT-ECO-1 ignorado")).as(log.tudo()).isTrue();
	}

	// port: test_spec04_atendimento.py::test_ca04_6_eco_de_conversa_nova_nao_cria_conversa
	@Test
	void ca12_7_eco_de_conversa_nova_nao_cria_conversa() {
		registrarEnviada(numA, "BOT-ECO-2", null);
		postar("atend-a", msg(CLI, "BOT-ECO-2").deMim().texto("texto do bot"));
		aquietarAtendimento();
		assertThat(conversaId(numA, CLI)).isNull();
		assertThat(contar("atendimento_conversa", "")).isZero();
	}

	// port: test_spec04_atendimento.py::test_ca04_6_eco_registrado_em_outro_numero_nao_vale_para_este
	@Test
	void ca12_7_o_registro_de_outro_numero_nao_faz_o_fromme_ser_eco() {
		clienteDiz("oi");
		esperarMensagens(numA, CLI, 1);
		registrarEnviada(numB, "WA-X", null);
		postar("atend-a", msg(CLI, "WA-X").deMim().texto("eu mesmo escrevi"));
		esperarMensagens(numA, CLI, 2);
		assertThat(papeis(numA, CLI)).containsExactly("user", "atendente");
	}

	// port: test_spec04_atendimento.py::test_fromme_sem_key_id_nao_vira_atendente
	@Test
	void ca12_7_fromme_sem_key_id_grava_o_warning_e_nao_vira_atendente() {
		clienteDiz("oi");
		esperarMensagens(numA, CLI, 1);
		postar("atend-a", msg(CLI, null).deMim().texto("sem id"));
		postar("atend-a", msg(CLI, "").deMim().texto("id vazio"));
		aquietarAtendimento();
		assertThat(papeis(numA, CLI)).containsExactly("user");
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
		assertThat(log.quantos("WARNING", "fromMe sem key.id na instância atend-a: ignorado")).as(log.tudo()).isEqualTo(2);
	}

	// port: test_spec04_atendimento.py::test_sequencia_intercalada_com_duplicados_e_eco
	@Test
	void ca12_7_sequencia_intercalada_de_cliente_duplicado_eco_e_atendente_da_exatamente_o_historico_do_python() {
		postar("atend-a", msg(CLI, "S1").texto("1 cliente"));
		esperarMensagens(numA, CLI, 1);
		postar("atend-a", msg(CLI, "S1").texto("1 cliente"));
		postar("atend-a", msg(CLI, "S2").deMim().texto("2 atendente"));
		esperarMensagens(numA, CLI, 2);
		registrarEnviada(numA, "S3", conversaId(numA, CLI));
		postar("atend-a", msg(CLI, "S3").deMim().texto("3 eco do bot"));
		postar("atend-a", msg(CLI, "S3").deMim().texto("3 eco do bot"));
		postar("atend-a", msg(CLI, "S4").texto("4 cliente"));
		esperarMensagens(numA, CLI, 3);
		postar("atend-a", msg(CLI, "S2").deMim().texto("2 atendente"));
		postar("atend-a", msg(CLI, "S1").texto("1 cliente"));
		postar("atend-a", msg(CLI, "S5").deMim().texto("5 atendente"));
		esperarMensagens(numA, CLI, 4);
		aquietarAtendimento();
		assertThat(mensagensDe(numA, CLI).stream().map(m -> m.get("papel") + ":" + m.get("wa_msg_id")).toList())
				.containsExactly("user:S1", "atendente:S2", "user:S4", "atendente:S5");
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		assertThat(eventos(conversaId(numA, CLI))).hasSize(1);
	}

	// port: test_spec04_atendimento.py::test_mesmo_key_id_cliente_e_fromme_conta_uma_vez
	@Test
	void ca12_7_o_mesmo_key_id_como_cliente_e_como_fromme_conta_uma_vez() {
		postar("atend-a", msg(CLI, "DUP").texto("oi"));
		esperarMensagens(numA, CLI, 1);
		postar("atend-a", msg(CLI, "DUP").deMim().texto("oi"));
		aquietarAtendimento();
		assertThat(papeis(numA, CLI)).containsExactly("user");
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
	}

	// port: test_spec04_atendimento.py::test_eco_antes_da_resposta_do_envio_lento_nunca_vira_atendente
	@Test
	void ca12_7_eco_que_chega_durante_o_envio_lento_espera_o_lock_e_acha_o_registro() {
		clienteDiz("oi");
		esperarMensagens(numA, CLI, 1);
		long c = conversaId(numA, CLI);
		var umaVez = new AtomicBoolean();
		evo.antesDeResponderSendText((p, id) -> {
			if (!umaVez.compareAndSet(false, true)) {
				return;
			}
			// duas entregas do eco enquanto o POST ainda não voltou
			postar("atend-a", msg(CLI, id).deMim().texto("resposta"));
			postar("atend-a", msg(CLI, id).deMim().texto("resposta"));
			dormir(500);
		});
		var envio = enviar(canal(numA), numA, CLI, "resposta", c);
		assertThat(envio.ok()).isTrue();
		String id = enviadasRegistradas(numA).getFirst();
		postar("atend-a", msg(CLI, id).deMim().texto("resposta"));
		aquietarAtendimento();
		assertThat(papeis(numA, CLI)).containsExactly("user");
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
		assertThat(eventos(c)).isEmpty();
	}

	// port: test_spec04_atendimento.py::test_eco_de_conversa_nova_com_envio_lento
	@Test
	void ca12_7_eco_de_conversa_nova_com_envio_lento_nao_cria_conversa() {
		var umaVez = new AtomicBoolean();
		evo.antesDeResponderSendText((p, id) -> {
			if (!umaVez.compareAndSet(false, true)) {
				return;
			}
			postar("atend-a", msg(CLI2, id).deMim().texto("oi"));
			dormir(400);
		});
		enviar(canal(numA), numA, CLI2, "oi", null);
		aquietarAtendimento();
		assertThat(conversaId(numA, CLI2)).isNull();
	}

	// port: test_revisao_final_05_07.py (eco em dúvida da spec 08): timeout ou ok sem key.id
	@Test
	void ca12_7_eco_de_envio_em_duvida_e_consumido_uma_vez_com_o_info_e_o_segundo_vira_atendente() {
		clienteDiz("oi");
		esperarMensagens(numA, CLI, 1);
		evo.falhar("sendtext", "sem_key_id");
		var envio = enviar(canal(numA), numA, CLI, "resposta sem confirmação", conversaId(numA, CLI));
		// Python (canal.py:217-221): ok sem key.id é Envio(ok=True, wa_msg_id=None), sem 'incerto'; a dúvida fica no registro do texto
		assertThat(envio.ok()).isTrue();
		assertThat(envio.waMsgId()).isNull();
		postar("atend-a", msg(CLI, "ECO-DUVIDA-1").deMim().texto("resposta sem confirmação"));
		aquietarAtendimento();
		assertThat(papeis(numA, CLI)).containsExactly("user");
		assertThat(log.tem("INFO", "Eco de um envio sem confirmação da Evolution (ECO-DUVIDA-1) ignorado")).as(log.tudo()).isTrue();
		postar("atend-a", msg(CLI, "ECO-DUVIDA-2").deMim().texto("resposta sem confirmação"));
		esperarMensagens(numA, CLI, 2);
		assertThat(papeis(numA, CLI)).containsExactly("user", "atendente");
	}

	@Test
	void ca12_7_o_eco_em_duvida_e_por_numero_e_por_chat() {
		clienteDiz("oi");
		esperarMensagens(numA, CLI, 1);
		emDuvida.registrar(numB, CLI, "texto igual");
		postar("atend-a", msg(CLI, "E1").deMim().texto("texto igual"));
		esperarMensagens(numA, CLI, 2);
		assertThat(papeis(numA, CLI)).as("o registro do outro número não vale").containsExactly("user", "atendente");
		emDuvida.registrar(numA, CLI2, "outro chat");
		postar("atend-a", msg(CLI).deMim().texto("outro chat"));
		esperarMensagens(numA, CLI, 3);
	}

	// port: test_spec04_atendimento.py::test_mensagem_de_outro_numero_do_bot_pelo_autor_ignorada
	@Test
	void ca12_7_mensagem_do_telefone_de_outro_numero_do_bot_e_ignorada() {
		postar("atend-a", msg(B_JID).texto("olá do outro número"));
		aquietarAtendimento();
		assertThat(conversaId(numA, B_JID)).isNull();
		assertThat(log.tem("INFO", "de outro número do bot na instância atend-a: ignorada")).as(log.tudo()).isTrue();
	}

	@Test
	void ca12_7_mensagem_de_outro_numero_do_bot_pelo_key_id_registrado_e_ignorada() {
		registrarEnviada(numB, "BOT-DE-B", null);
		postar("atend-a", msg(CLI, "BOT-DE-B").texto("oi"));
		aquietarAtendimento();
		assertThat(conversaId(numA, CLI)).isNull();
		assertThat(log.tem("INFO", "Mensagem BOT-DE-B de outro número do bot na instância atend-a: ignorada")).as(log.tudo()).isTrue();
	}

	// port: test_spec04_atendimento.py::test_mensagem_de_outro_numero_do_bot_em_curso_ignorada
	@Test
	void ca12_7_mensagem_de_outro_numero_do_bot_com_envio_em_curso_e_ignorada() throws Exception {
		jdbc.sql("UPDATE numero SET telefone = NULL WHERE id = ?").param(numB).update();
		var segurando = new CountDownLatch(1);
		var fim = new CountDownLatch(1);
		var t = new Thread(Propaga.run(() -> locks.comLock(numB, A_JID, () -> travas.comTrava(A_JID, numB, "texto do bot B", () -> {
			segurando.countDown();
			try {
				fim.await(10, java.util.concurrent.TimeUnit.SECONDS);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return null;
		}))));
		t.start();
		assertThat(segurando.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
		String desconhecido = "5500000000050" + SUFIXO;
		postar("atend-a", msg(desconhecido).texto("texto do bot B"));
		dormir(500);
		fim.countDown();
		t.join(10_000);
		aquietarAtendimento();
		assertThat(conversaId(numA, desconhecido)).isNull();
		assertThat(log.tem("INFO", "de outro número do bot na instância atend-a: ignorada")).as(log.tudo()).isTrue();
	}

	// port: test_spec04_atendimento.py::test_chat_consigo_mesmo_sem_telefone_e_evolution_fora
	@Test
	void ca12_7_fromme_sem_o_telefone_do_numero_e_com_a_evolution_fora_grava_o_warning_e_nada_muda() {
		jdbc.sql("UPDATE numero SET telefone = NULL WHERE id = ?").param(numA).update();
		evo.falhar("fetch", "500");
		clienteDiz("oi");
		esperarMensagens(numA, CLI, 1);
		atendenteDiz("nota pra mim");
		postar("atend-a", msg(A_JID).deMim().texto("nota pra mim 2"));
		aquietarAtendimento();
		assertThat(papeis(numA, CLI)).containsExactly("user");
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
		assertThat(conversaId(numA, A_JID)).as("o chat do próprio número não virou conversa").isNull();
		assertThat(log.tem("WARNING", "fromMe na instância atend-a sem o telefone do número (Evolution indisponível?): ignorado"))
				.as(log.tudo()).isTrue();
	}

	// port: test_spec04_atendimento.py::test_chat_consigo_mesmo_sem_telefone_gravado_usa_a_evolution
	@Test
	void ca12_7_sem_telefone_gravado_o_modulo_pergunta_a_evolution_e_o_chat_consigo_mesmo_nao_vira_conversa() {
		jdbc.sql("UPDATE numero SET telefone = NULL WHERE id = ?").param(numA).update();
		postar("atend-a", msg(A_JID).deMim().texto("nota"));
		aquietarAtendimento();
		assertThat(conversaId(numA, A_JID)).isNull();
		assertThat(evo.chamadas("fetch")).isNotEmpty();
	}

	// ---------------- CA12.9 ----------------

	// port: test_spec04_atendimento.py::test_conversa_nao_autorizada_ignorada
	@Test
	void ca12_9_conversa_nao_autorizada_grava_o_info_e_nao_trata() {
		clienteDiz("oi");
		esperarMensagens(numA, CLI, 1);
		long c = conversaId(numA, CLI);
		jdbc.sql("UPDATE conversa SET autorizada = FALSE WHERE id = ?").param(c).update();
		clienteDiz("de novo");
		atendenteDiz("resposta");
		aquietarAtendimento();
		assertThat(mensagensDe(numA, CLI)).hasSize(1);
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
		assertThat(log.tem("INFO", "Ignorada: conversa " + c + " não autorizada")).as(log.tudo()).isTrue();
	}

	// port: test_spec04_atendimento.py::test_pendente_antiga_continua_ignorada
	@Test
	void ca12_9_pendente_antiga_continua_ignorada() {
		jdbc.sql("INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, autorizada, criada_em) VALUES (?, ?, 'Antigo', "
				+ "'individual', 0, '2026-10-01T00:00:00')").params(numA, CLI).update();
		clienteDiz("oi");
		aquietarAtendimento();
		assertThat(mensagensDe(numA, CLI)).isEmpty();
		assertThat(contar("atendimento_conversa", "")).isZero();
	}

	// port: test_spec04_atendimento.py::test_conversa_antiga_com_destino_agente_nao_chama_claude
	@Test
	void ca12_9_destino_agente_ou_servico_grava_o_warning_e_nunca_chama_o_cerebro() {
		long agente = conversa(numA, CLI, "individual", 1, "AGENTE", agenteAtivo(), 0, null);
		long servico = conversa(numA, CLI2, "individual", 1, "SERVICO", semearServico(1), 0, null);
		clienteDiz("oi");
		postar("atend-a", msg(CLI).audio(500));
		atendenteDiz("oi");
		postar("atend-a", msg(CLI2).texto("oi servico"));
		aquietarAtendimento();
		assertThat(mensagensDe(numA, CLI)).isEmpty();
		assertThat(mensagensDe(numA, CLI2)).isEmpty();
		assertThat(contar("atendimento_conversa", "")).isZero();
		assertThat(log.tem("WARNING", "Conversa " + agente + " sem destino válido neste perfil ('AGENTE')")).as(log.tudo()).isTrue();
		assertThat(log.tem("WARNING", "Conversa " + servico + " sem destino válido neste perfil ('SERVICO')")).as(log.tudo()).isTrue();
		assertThat(envios()).isEmpty();
		assertThat(contar("uso", "")).isZero();
	}

	@Test
	void ca12_9_conversa_autorizada_sem_destino_grava_o_warning_com_none() {
		long c = conversa(numA, CLI, "individual", 1, null, null, 0, null);
		clienteDiz("oi");
		aquietarAtendimento();
		assertThat(mensagensDe(numA, CLI)).isEmpty();
		assertThat(log.tem("WARNING", "Conversa " + c + " sem destino válido neste perfil (None)")).as(log.tudo()).isTrue();
	}

	// port: roteamento.py:232-238 (D8): destino_modulo diferente de atendimento
	@Test
	void ca12_9_modulo_que_nao_e_o_atendimento_grava_o_warning_e_nao_trata() {
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, criada_em) "
				+ "VALUES (?, ?, 'individual', 'MODULO', NULL, 'outro_modulo', 1, '2026-10-01T00:00:00')").params(numA, CLI).update();
		long c = conversaId(numA, CLI);
		clienteDiz("oi");
		aquietarAtendimento();
		assertThat(mensagensDe(numA, CLI)).isEmpty();
		assertThat(log.tem("WARNING", "Conversa " + c + " aponta para o módulo 'outro_modulo', que não está registrado neste perfil"))
				.as(log.tudo()).isTrue();
	}

	@Test
	void ca12_9_o_processador_do_perfil_e_o_do_modulo_e_nao_o_padrao_da_spec_03() {
		var processador = contexto.getBean(br.com.confirmia.assistente.webhook.ProcessadorDoAtendimento.class);
		assertThat(processador).isInstanceOf(ProcessadorDoModulo.class);
		assertThat(List.of(contexto.getBeanNamesForType(br.com.confirmia.assistente.webhook.ProcessadorDoAtendimento.class))).hasSize(1);
	}

	@org.springframework.beans.factory.annotation.Autowired
	private org.springframework.context.ApplicationContext contexto;
}
