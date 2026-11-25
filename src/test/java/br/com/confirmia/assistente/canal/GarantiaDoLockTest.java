package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agentes.DisparoDeLembretes;
import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA08.12 (garantia 9, D5): o eco do envio espera o lock, encontra o key.id em mensagem_enviada e é ignorado; todo sendText
 * acontece com o lock da conversa seguro; enviarTexto sem o lock lança IllegalStateException. Fonte: canal.py:196-197,
 * test_spec02_canal.py (eco_reconhecido_mesmo_chegando_antes_do_retorno_do_envio, apagar_conversa_mantem_eco_reconhecido,
 * todo_envio_sob_o_lock).
 */
@Timeout(90)
class GarantiaDoLockTest extends BaseDoTratador {

	@Autowired
	private DisparoDeLembretes lembretes;

	// port: test_eco_reconhecido_mesmo_chegando_antes_do_retorno_do_envio
	@RepeatedTest(3)
	void ca08_12_o_eco_que_chega_antes_da_resposta_espera_o_lock_e_e_ignorado_depois_do_registro() {
		autorizada(CLIENTE);
		cerebro.responder("resposta do agente");
		var ecoJaAvaliado = new AtomicBoolean(true);
		var lockOcupadoNoEnvio = new AtomicBoolean();
		evo.antesDeResponderSendText((pedido, id) -> {
			lockOcupadoNoEnvio.set(locks.ocupado(idPrincipal, CLIENTE));
			// o eco fromMe com o mesmo key.id chega ANTES de a Evolution responder ao sendText
			postar(msg(CLIENTE, id).deMim().texto("resposta do agente"));
			esperarAte(() -> eventosRegistrados(idPrincipal, id) == 1, 10);
			dormir(400);
			ecoJaAvaliado.set(log.tem("DEBUG", "Eco do envio " + id + " ignorado"));
		});
		postar(msg(CLIENTE).texto("oi"));
		esperarAte(() -> log.tem("DEBUG", "Eco do envio BOT1 ignorado"), 10);

		assertThat(lockOcupadoNoEnvio.get()).as("o sendText acontece com o lock da conversa").isTrue();
		assertThat(ecoJaAvaliado.get()).as("o eco ficou parado no lock até o envio ser registrado").isFalse();
		assertThat(enviadasRegistradas(idPrincipal)).containsExactly("BOT1");
		aquietar();
		assertThat(cerebro.chamadas()).hasSize(1);
		assertThat(envios()).hasSize(1);
		assertThat(contar("conversa", "numero_id = ? AND jid <> ?", idPrincipal, SENTINELA)).isEqualTo(1);
	}

	// port: test_ca02_4_eco_do_envio_nao_chama_anthropic
	@Test
	void ca08_12_o_eco_depois_do_envio_tambem_e_ignorado_sem_tratar_nem_responder() {
		autorizada(CLIENTE);
		cerebro.responder("resposta do agente");
		postar(msg(CLIENTE).texto("oi"));
		esperarEnvios(1);
		postar(msg(CLIENTE, "BOT1").deMim().texto("resposta do agente"));
		esperarAte(() -> log.tem("DEBUG", "Eco do envio BOT1 ignorado"), 10);
		aquietar();
		assertThat(cerebro.chamadas()).hasSize(1);
		assertThat(envios()).hasSize(1);
	}

	// port: test_apagar_conversa_mantem_eco_reconhecido
	@Test
	void ca08_12_apagar_a_conversa_mantem_o_registro_e_o_eco_depois_e_ignorado() {
		long c = autorizada(CLIENTE);
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, 'W1', ?, '2026-10-01T00:00:00')")
				.params(idPrincipal, c).update();
		jdbc.sql("INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em) VALUES (?, 'E1', '2026-10-01T00:00:00')")
				.param(idPrincipal).update();
		jdbc.sql("DELETE FROM conversa WHERE id = ?").param(c).update();
		assertThat(jdbc.sql("SELECT conversa_id FROM mensagem_enviada WHERE wa_msg_id = 'W1'").query().listOfRows().getFirst()
				.get("conversa_id")).isNull();
		postar(msg(CLIENTE, "W1").deMim().texto("resposta"));
		aquietar();
		assertThat(contar("conversa", "jid = ?", CLIENTE)).isZero();
		assertThat(contar("webhook_evento", "wa_msg_id = 'E1'")).isEqualTo(1);
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(envios()).isEmpty();
	}

	// port: test_ca02_4_fromme_sem_registro_tambem_ignorado_e_sem_pendente
	@Test
	void ca08_12_fromme_sem_registro_e_o_celular_ignorado_sem_pendente() {
		autorizada(CLIENTE);
		postar(msg(TERCEIRO).deMim().texto("eu escrevendo do celular"));
		postar(msg(CLIENTE).deMim().texto("escrevi do celular"));
		aquietar();
		assertThat(contar("conversa", "jid = ?", TERCEIRO)).isZero();
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(envios()).isEmpty();
	}

	// port: test_todo_envio_sob_o_lock
	@Test
	void ca08_12_todo_sendtext_desta_spec_acontece_com_o_lock_da_conversa_seguro() {
		long c = autorizada(CLIENTE);
		var registro = new CopyOnWriteArrayList<String>();
		evo.antesDeResponderSendText((p, id) -> registro.add(p.json().get("text").asString() + "|"
				+ locks.ocupado(idPrincipal, p.json().get("number").asString())));
		cerebro.responder("resposta normal");
		postar(msg(CLIENTE).texto("oi"));
		postar(msg(CLIENTE).texto("MEMORIA"));
		postar(msg(CLIENTE).audioSemDuracao());
		postar(msg(CLIENTE).audio(999));
		postar(msg(CLIENTE).imagem(null, "image/bmp"));
		esperarEnvios(5);
		// aviso de limite
		jdbc.sql("UPDATE conversa SET limite_diario_usd = 0.0001 WHERE id = ?").param(c).update();
		inserirUso(c, CLIENTE, 1.0, hoje() + "T09:00:00");
		postar(msg(CLIENTE).texto("mais uma"));
		esperarEnvios(6);
		// lembrete
		semearLembrete(c, "água", agoraMais(-60));
		lembretes.verificarUmaVez();
		esperarEnvios(7);
		assertThat(registro.size()).isGreaterThanOrEqualTo(7);
		assertThat(registro).allMatch(s -> s.endsWith("|true"), registro.toString());
		assertThat(registro).anyMatch(s -> s.startsWith("Limite diário"));
		assertThat(registro).anyMatch(s -> s.startsWith("⏰ Lembrete"));
		esperarAte(() -> locks.quantos() == 0, 10);
	}

	// --- D5: enviarTexto sem o lock é erro de programação ---

	@Test
	void ca08_12_enviar_texto_sem_o_lock_lanca_illegal_state_e_nao_chama_a_evolution() {
		var canal = canal(idPrincipal);
		assertThatThrownBy(() -> canal.enviarTexto(CLIENTE, "sem lock", null)).isInstanceOf(IllegalStateException.class);
		assertThat(evo.chamadas("sendtext")).isEmpty();
		assertThat(enviadasRegistradas(idPrincipal)).isEmpty();
	}

	@Test
	void ca08_12_lock_de_outro_jid_ou_de_outro_numero_nao_vale() {
		long beta = numeroBeta();
		var canal = canal(idPrincipal);
		locks.comLock(idPrincipal, TERCEIRO, () -> {
			assertThatThrownBy(() -> canal.enviarTexto(CLIENTE, "lock de outro jid", null)).isInstanceOf(IllegalStateException.class);
			return null;
		});
		locks.comLock(beta, CLIENTE, () -> {
			assertThatThrownBy(() -> canal.enviarTexto(CLIENTE, "lock de outro número", null)).isInstanceOf(IllegalStateException.class);
			return null;
		});
		assertThat(evo.chamadas("sendtext")).isEmpty();
	}

	@Test
	void ca08_12_lock_seguro_por_outra_thread_tambem_nao_vale() throws Exception {
		var canal = canal(idPrincipal);
		var segurando = new CountDownLatch(1);
		var soltar = new CountDownLatch(1);
		var dono = Thread.ofVirtual().start(Propaga.run(() -> locks.comLock(idPrincipal, CLIENTE, () -> {
			segurando.countDown();
			try {
				soltar.await(20, TimeUnit.SECONDS);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
			}
			return null;
		})));
		try {
			assertThat(segurando.await(5, TimeUnit.SECONDS)).isTrue();
			// a vaga é de quem a segura: esta thread não é a dona e não pode ficar esperando (nem enviar)
			assertThatThrownBy(() -> canal.enviarTexto(CLIENTE, "de outra thread", null)).isInstanceOf(IllegalStateException.class);
		}
		finally {
			soltar.countDown();
			dono.join(10_000);
		}
		assertThat(evo.chamadas("sendtext")).isEmpty();
	}

	@Test
	void ca08_12_com_o_lock_da_conversa_o_envio_sai_e_a_variante_sem_lock_existe() {
		var canal = canal(idPrincipal);
		assertThat(enviar(canal, idPrincipal, CLIENTE, "com lock", null)).isEqualTo(new Envio(true, "BOT1"));
		// o desvio explícito, com o motivo no código (D5), nunca confere o lock
		assertThat(canal.enviarTextoSemLock(CLIENTE, "sem lock de propósito", null)).isEqualTo(new Envio(true, "BOT2"));
		assertThat(enviadasRegistradas(idPrincipal)).containsExactly("BOT1", "BOT2");
	}

	@Test
	void ca08_12_o_envio_nao_segura_conexao_do_banco_durante_o_post_e_registra_antes_de_soltar_o_lock() {
		var estado = new java.util.concurrent.atomic.AtomicReference<List<String>>();
		evo.antesDeResponderSendText((p, id) -> estado.set(enviadasRegistradas(idPrincipal)));
		enviar(canal(idPrincipal), idPrincipal, CLIENTE, "oi", null);
		// durante o POST ainda não há registro; depois dele (ainda sob o lock) há
		assertThat(estado.get()).isEmpty();
		assertThat(enviadasRegistradas(idPrincipal)).containsExactly("BOT1");
	}
}
