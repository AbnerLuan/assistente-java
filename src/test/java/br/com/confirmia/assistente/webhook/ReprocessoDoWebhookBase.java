package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA da F3c: o ciclo do {@link ReprocessoDoWebhook} chamado direto (CAF3.27 a CAF3.29, garantia 8 e isolamento entre clientes), nos dois perfis. O relógio é
 * o de teste; cada teste cria e deixa a limpeza do banco levar os próprios clientes, e nunca conta o total deles.
 */
@ExtendWith(OutputCaptureExtension.class)
@Timeout(180)
abstract class ReprocessoDoWebhookBase extends BaseDaCaixa {

	@Test
	void caf3_28_sem_nenhum_vencido_o_ciclo_nao_faz_nada_e_a_laco_desligado_nos_testes_nao_roda_sozinho() {
		assertThat(ciclo()).isZero();
		reprocesso.start();
		assertThat(reprocesso.isRunning()).as("assistente.webhook.reprocesso.tarefas-de-fundo=false nos testes").isFalse();
		reprocesso.stop();
		assertThat(ciclo()).isZero();
	}

	@Test
	void caf3_28_os_vencidos_de_a_e_de_b_sao_tratados_cada_um_no_seu_cliente_e_na_fila_da_sua_conversa() {
		semearB();
		prepararEntrega(JID);
		semearRecebido(numeroId, "K28-A", 1, antes(30), corpoDe(JID, "K28-A", "oi de A"));
		semearRecebidoDeB("K28-B", 1, antes(30));
		semearRecebidoDeB("K28-B2", 1, antes(25));
		semearRecebido(numeroId, "K28-RECENTE", 1, antes(2), corpoDe(JID, "K28-RECENTE", "oi"));
		assertThat(ciclo()).as("os três vencidos; o recente não").isEqualTo(3);
		assertThat(esperarEntregas("K28-A", 1)).isTrue();
		assertThat(esperarEntregas("K28-B", 1)).isTrue();
		assertThat(esperarEntregas("K28-B2", 1)).isTrue();
		assertThat(destino().recebidas.stream().filter(m -> "K28-A".equals(m.waMsgId())).findFirst().get().numeroId()).isEqualTo(numeroId);
		assertThat(destino().recebidas.stream().filter(m -> m.waMsgId().startsWith("K28-B")).map(MensagemRecebida::numeroId).distinct().toList())
				.as("o evento de B nunca é tratado no número de A").containsExactly(NUMERO_DE_B);
		// o "tratado" de B só pode ser gravado se o laço ligou o cliente B: com o RLS, no cliente A o UPDATE não veria a linha
		assertThat(
				aguardar(() -> contarEmTodos("SELECT count(*) FROM webhook_evento WHERE tenant_id = 2 AND estado = 'tratado' AND corpo IS NULL") == 2, 30_000))
				.as("B tratado no cliente B").isTrue();
		assertThat(esperarEstado("K28-A", "tratado")).isTrue();
		assertThat(estadoDe("K28-RECENTE")).isEqualTo("recebido");
		assertThat(entregas("K28-RECENTE")).isZero();
		assertThat(contarEmTodos("SELECT count(*) FROM webhook_evento WHERE tenant_id = 1 AND wa_msg_id LIKE 'K28-B%'")).isZero();
	}

	@Test
	void caf4_22b_evento_da_suspensao_reprocessado_depois_de_ativo_continua_so_gravado(CapturedOutput saida) {
		prepararEntrega(JID);
		semearRecebido(numeroId, "K422-SUSP", 1, antes(30), corpoDe(JID, "K422-SUSP", "escrito na suspensão"));
		semearRecebido(numeroId, "K422-NORMAL", 1, antes(25), corpoDe(JID, "K422-NORMAL", "escrito já ativo"));
		jdbc.sql("UPDATE webhook_evento SET suspenso = true WHERE wa_msg_id = 'K422-SUSP'").update();
		assertThat(ciclo()).isEqualTo(2);
		assertThat(esperarEstado("K422-SUSP", "tratado")).isTrue();
		assertThat(esperarEstado("K422-NORMAL", "tratado")).isTrue();
		// o INFO sai uma vez por evento de mensagem tratado como suspenso: só o do evento marcado
		assertThat(saida.getAll().split(java.util.regex.Pattern.quote("evento de mensagem de cliente 1 (suspenso)"), -1)).as("uma vez").hasSize(2);
		assentar();
		// o evento da suspensão só foi gravado: nada de cérebro/tratamento, envio, atendimento_pedido nem agendamento nascido dele
		assertThat(entregas("K422-SUSP")).as("o doble do tratamento recebe a mensagem (a decisão de só gravar é dele)").isEqualTo(1);
		assertThat(contar("mensagem_enviada")).as("nenhum envio").isZero();
		assertThat(contar("uso")).as("nenhum turno de cérebro (custo zero)").isZero();
		assertThat(contar("atendimento_pedido")).as("nenhum atendimento_pedido").isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_conversa WHERE responder_em IS NOT NULL").query(Integer.class).single()).as("nenhum agendamento")
				.isZero();
	}

	@Test
	void caf3_28_a_ordem_de_chegada_na_conversa_e_a_ordem_do_reprocesso() {
		prepararEntrega(JID);
		semearRecebido(numeroId, "K28-O3", 1, antes(20), corpoDe(JID, "K28-O3", "terceira"));
		semearRecebido(numeroId, "K28-O1", 1, antes(40), corpoDe(JID, "K28-O1", "primeira"));
		semearRecebido(numeroId, "K28-O2", 1, antes(30), corpoDe(JID, "K28-O2", "segunda"));
		assertThat(ciclo()).isEqualTo(3);
		assertThat(aguardar(() -> destino().recebidas.size() == 3, 30_000)).isTrue();
		assertThat(destino().recebidas.stream().map(MensagemRecebida::waMsgId).toList()).containsExactly("K28-O1", "K28-O2", "K28-O3");
	}

	@Test
	void caf3_28_cliente_suspenso_ou_encerrado_fica_fora_do_reprocesso() {
		var banco = PostgresDeTeste.compartilhado();
		for (long cliente : new long[]{3, 4}) {
			String situacao = cliente == 3 ? "suspenso" : "encerrado";
			banco.semearComoDono(cliente, "INSERT INTO cliente (id, nome, situacao) VALUES (" + cliente + ", 'C" + cliente + "', '" + situacao + "')");
			long numero = 300 + cliente;
			banco.semearComoDono(cliente,
					"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (" + numero + ", '" + inst("c" + cliente)
							+ "', 'C', false, true, 'desconhecido', now())");
			banco.semearComoDono(cliente, "INSERT INTO conversa (id, numero_id, jid, tipo_jid, criada_em) VALUES (" + numero + ", " + numero + ", '" + JID
					+ "', 'individual', now())");
			banco.semearComoDono(cliente,
					"INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em, estado, corpo, tentativas, tentativa_em) VALUES (" + numero
							+ ", 'K28-FORA-" + cliente + "', '" + antes(60) + "', 'recebido', CAST('"
							+ corpoDe(JID, "K28-FORA-" + cliente, "oi").replace("'", "''")
							+ "' AS jsonb), 1, '" + antes(60) + "')");
		}
		prepararEntrega(JID);
		semearRecebido(numeroId, "K28-ATIVO", 1, antes(60), corpoDe(JID, "K28-ATIVO", "oi"));
		assertThat(ciclo()).isEqualTo(1);
		assertThat(esperarEntregas("K28-ATIVO", 1)).isTrue();
		assentar();
		assertThat(entregas("K28-FORA-3")).isZero();
		assertThat(entregas("K28-FORA-4")).isZero();
		assertThat(contarEmTodos("SELECT count(*) FROM webhook_evento WHERE wa_msg_id LIKE 'K28-FORA-%' AND estado = 'recebido' AND tentativas = 1"))
				.isEqualTo(2);
	}

	@Test
	void caf3_28_numero_desativado_depois_da_chegada_termina_tratado_sem_tratar() {
		prepararEntrega(JID);
		long inativo = semearNumero(inst("inativo"), 0);
		jdbc.sql(
				"INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em, estado, corpo, tentativas, tentativa_em) VALUES (?, 'K28-INATIVO', ?, 'recebido', "
						+ "CAST(? AS jsonb), 1, ?)")
				.params(inativo, antes(30), corpoDe(JID, "K28-INATIVO", "oi"), antes(30)).update();
		assertThat(ciclo()).as("não foi para a fila").isZero();
		assertThat(estadoDe("K28-INATIVO")).isEqualTo("tratado");
		assertThat(linha("K28-INATIVO").get("sem_corpo")).isEqualTo(Boolean.TRUE);
		assentar();
		assertThat(destino().recebidas).isEmpty();
	}

	@Test
	void caf3_27_vencido_sem_corpo_nunca_roda_loga_error_e_vira_falhou_nas_tentativas(CapturedOutput saida) {
		prepararEntrega(JID);
		jdbc.sql(
				"INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em, estado, corpo, tentativas, tentativa_em) VALUES (?, 'K27-SEMCORPO', ?, 'recebido', "
						+ "NULL, 1, ?)")
				.params(numeroId, antes(60), antes(60)).update();
		assertThat(ciclo()).as("tomou, não enfileirou").isZero();
		assertThat(estadoDe("K27-SEMCORPO")).isEqualTo("recebido");
		assertThat(tentativasDe("K27-SEMCORPO")).isEqualTo(2);
		vencer();
		assertThat(ciclo()).isZero();
		assertThat(estadoDe("K27-SEMCORPO")).as("a terceira tentativa que falha vira falhou").isEqualTo("falhou");
		assertThat(saida.getAll()).contains("sem corpo para reprocessar");
		vencer();
		assertThat(ciclo()).isZero();
		assentar();
		assertThat(destino().recebidas).isEmpty();
	}

	@Test
	void caf3_27_corpo_que_nao_e_um_objeto_nunca_derruba_o_ciclo_nem_fica_recebido_para_sempre() {
		prepararEntrega(JID);
		int n = 0;
		for (String corpo : new String[]{"\"so um texto\"", "[1,2,3]", "null", "42", "{}", "{\"event\":5}", "{\"data\":\"x\"}"}) {
			semearRecebido(numeroId, "K27-ESQ-" + n++, 1, antes(60), corpo);
		}
		for (int volta = 0; volta < 6; volta++) {
			ciclo();
			assentar();
			vencer();
		}
		assertThat(jdbc.sql("SELECT count(*) FROM webhook_evento WHERE estado = 'recebido'").query(Integer.class).single())
				.as("tratado ou falhou, nunca preso em recebido").isZero();
		assertThat(destino().recebidas).as("nenhum deles é mensagem").isEmpty();
	}

	@Test
	void caf3_27_o_ciclo_trata_no_maximo_cem_por_cliente_por_volta_e_o_resto_fica_para_a_seguinte() {
		prepararEntrega(JID);
		for (int i = 0; i < 130; i++) {
			String id = String.format("K27-LOTE-%03d", i);
			semearRecebido(numeroId, id, 1, antes(60), corpoDe(JID, id, "oi"));
		}
		assertThat(ciclo()).isEqualTo(100);
		assertThat(ciclo()).as("os 30 que sobraram").isEqualTo(30);
		assertThat(ciclo()).isZero();
		assertThat(aguardar(() -> destino().recebidas.size() == 130, 60_000)).isTrue();
		assertThat(aguardar(() -> jdbc.sql("SELECT count(*) FROM webhook_evento WHERE estado = 'tratado'").query(Integer.class).single() == 130, 60_000))
				.isTrue();
		assertThat(destino().recebidas.stream().map(MensagemRecebida::waMsgId).distinct().count()).as("cada um uma vez").isEqualTo(130);
	}

	@RepeatedTest(3)
	void caf3_29_duas_threads_e_duas_voltas_cada_uma_tratam_cada_evento_uma_vez_so() throws Exception {
		prepararEntrega(JID);
		for (int i = 0; i < 6; i++) {
			String id = "K29-V" + i;
			semearRecebido(numeroId, id, 1, antes(60), corpoDe(JID, id, "oi"));
		}
		List<Callable<Integer>> tarefas = new ArrayList<>();
		for (int t = 0; t < 2; t++) {
			tarefas.add(() -> reprocesso.ciclo() + reprocesso.ciclo());
		}
		var tomados = emParaleloSemCliente(tarefas);
		assertThat(tomados.stream().mapToInt(Integer::intValue).sum()).as("cada vencido foi tomado por uma thread só").isEqualTo(6);
		assertThat(aguardar(() -> destino().recebidas.size() >= 6, 30_000)).isTrue();
		assentar();
		assertThat(destino().recebidas).hasSize(6);
		assertThat(destino().recebidas.stream().map(MensagemRecebida::waMsgId).distinct().count()).isEqualTo(6);
		for (int i = 0; i < 6; i++) {
			assertThat(tentativasDe("K29-V" + i)).isEqualTo(2);
		}
	}

	@Test
	void garantia_8_o_reprocesso_passa_pelo_lock_da_conversa() throws Exception {
		Assumptions.assumeFalse(ehAtendimento(), "o doble do ATENDIMENTO não toma o lock: o caso real está em ReprocessoDoAtendimentoRealTest");
		prepararEntrega(JID);
		semearRecebido(numeroId, "K-LOCK", 1, antes(60), corpoDe(JID, "K-LOCK", "oi"));
		var segurando = new CountDownLatch(1);
		var solto = new CountDownLatch(1);
		Thread dono = Thread.ofPlatform().start(() -> locks.comLock(numeroId, JID, () -> {
			segurando.countDown();
			try {
				solto.await(30, TimeUnit.SECONDS);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
			}
			return null;
		}));
		assertThat(segurando.await(10, TimeUnit.SECONDS)).isTrue();
		assertThat(ciclo()).isEqualTo(1);
		assentar();
		assertThat(entregas("K-LOCK")).as("com o lock da conversa ocupado, o turno espera").isZero();
		assertThat(estadoDe("K-LOCK")).isEqualTo("recebido");
		solto.countDown();
		dono.join(10_000);
		assertThat(esperarEntregas("K-LOCK", 1)).isTrue();
		assertThat(esperarEstado("K-LOCK", "tratado")).isTrue();
	}

	@Test
	void caf3_28_um_cliente_com_a_falha_na_volta_nao_impede_o_outro() {
		// A tem um vencido cujo número sumiu do mapa de números (corpo ruim) e B tem um normal: o de B é tratado
		semearB();
		prepararEntrega(JID);
		semearRecebido(numeroId, "K28-RUIM", 1, antes(60), "\"so um texto\"");
		semearRecebidoDeB("K28-BOM", 1, antes(60));
		ciclo();
		assertThat(esperarEntregas("K28-BOM", 1)).isTrue();
		assertThat(aguardar(() -> contarEmTodos("SELECT count(*) FROM webhook_evento WHERE wa_msg_id = 'K28-BOM' AND estado = 'tratado'") == 1, 30_000))
				.isTrue();
	}
}
