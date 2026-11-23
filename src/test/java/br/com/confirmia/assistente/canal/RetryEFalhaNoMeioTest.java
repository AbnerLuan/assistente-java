package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.web.servlet.MvcResult;

/**
 * CA08.14 (D6, garantia 7): a idempotência é o dedupe do evento antes de qualquer efeito: o mesmo key.id entregue de novo
 * produz no máximo um tratamento. CA08.15 (garantia 4): falha no meio do envio nunca muda o 200 e não é refeita pelo retry.
 * Fonte: test_dedupe_20_eventos_iguais_simultaneos, test_aviso_que_nao_chegou_e_tentado_de_novo,
 * test_evolution_fora_do_ar_no_envio_nao_derruba_o_worker.
 */
@Timeout(120)
class RetryEFalhaNoMeioTest extends BaseDoTratador {

	@org.springframework.beans.factory.annotation.Autowired
	private br.com.confirmia.assistente.agentes.DisparoDeLembretes lembretes;

	private String json(String id, String texto) {
		return msg(CLIENTE, id).texto(texto).json();
	}

	private void umaSoVez(long c, String respostaEsperada) {
		assertThat(contar("webhook_evento", "numero_id = ? AND wa_msg_id = 'M1'", idPrincipal)).isEqualTo(1);
		assertThat(envios()).hasSize(1);
		assertThat(envios().getFirst().text()).isEqualTo(respostaEsperada);
		assertThat(enviadasRegistradas(idPrincipal)).containsExactly("BOT1");
	}

	// ---- CA08.14 ----

	@Test
	void ca08_14_o_mesmo_anotar_entregue_duas_vezes_em_sequencia_trata_uma_vez() {
		long c = autorizada(CLIENTE);
		postar(msg(CLIENTE, "M1").texto("ANOTAR x"));
		esperarEnvios(1);
		var r = postarJson(principal(), json("M1", "ANOTAR x"));
		assertThat(status(r)).isEqualTo(200);
		assertThat(texto(r).replace(" ", "")).isEqualTo("{\"ok\":true}");
		aquietar();
		assertThat(fatos(c)).containsExactly("x");
		umaSoVez(c, "Anotado como fato 1.");
		assertThat(log.tem("INFO", "Evento M1 repetido na instância " + principal() + ": ignorado")).isTrue();
	}

	@RepeatedTest(3)
	void ca08_14_vinte_entregas_simultaneas_inclusive_com_o_primeiro_ainda_no_sendtext_tratam_uma_vez() throws Exception {
		long c = autorizada(CLIENTE);
		evo.antesDeResponderSendText((p, id) -> dormir(600));
		var largada = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(20);
		try {
			var fs = new ArrayList<Future<MvcResult>>();
			for (int i = 0; i < 20; i++) {
				int n = i;
				fs.add(pool.submit(() -> {
					largada.await();
					if (n >= 10) {
						dormir(150); // parte chega com o primeiro já dentro do sendText
					}
					return postarJson(principal(), json("M1", "ANOTAR x"));
				}));
			}
			largada.countDown();
			for (var f : fs) {
				var r = f.get(30, TimeUnit.SECONDS);
				assertThat(status(r)).isEqualTo(200);
				assertThat(texto(r).replace(" ", "")).isEqualTo("{\"ok\":true}");
			}
		}
		finally {
			pool.shutdownNow();
		}
		esperarEnvios(1);
		aquietar();
		assertThat(fatos(c)).containsExactly("x");
		umaSoVez(c, "Anotado como fato 1.");
	}

	@Test
	void ca08_14_o_mesmo_limpar_entregue_varias_vezes_limpa_uma_vez() {
		long c = autorizada(CLIENTE);
		jdbc.sql("UPDATE conversa SET resumo_versao = 0 WHERE id = ?").param(c).update();
		postar(msg(CLIENTE, "M1").texto("LIMPAR"));
		esperarEnvios(1);
		for (int i = 0; i < 5; i++) {
			postarJson(principal(), json("M1", "LIMPAR"));
		}
		aquietar();
		assertThat(conversaDe(c).get("resumo_versao")).as("limpar_contexto sobe a versão a cada execução").isEqualTo(1);
		umaSoVez(c, "Histórico limpo. Começando do zero.");
	}

	@Test
	void ca08_14_o_mesmo_evento_no_limite_diario_da_um_aviso_so() {
		long c = autorizada(CLIENTE);
		jdbc.sql("UPDATE conversa SET limite_diario_usd = 0 WHERE id = ?").param(c).update();
		postar(msg(CLIENTE, "M1").texto("oi"));
		esperarEnvios(1);
		for (int i = 0; i < 5; i++) {
			postarJson(principal(), json("M1", "oi"));
		}
		aquietar();
		umaSoVez(c, LimiteDiarioTest.AVISO);
		assertThat(cerebro.chamadas()).isEmpty();
	}

	@Test
	void ca08_14_retry_depois_de_um_envio_que_falhou_tambem_nao_reprocessa() {
		long c = autorizada(CLIENTE);
		evo.falhar("sendtext", "500");
		postar(msg(CLIENTE, "M1").texto("ANOTAR x"));
		esperarEnvios(1);
		esperarAte(() -> log.tem("ERROR", "Falha ao enviar mensagem pela Evolution"), 10);
		evo.curar("sendtext");
		postarJson(principal(), json("M1", "ANOTAR x"));
		postarJson(principal(), json("M1", "ANOTAR x"));
		aquietar();
		assertThat(fatos(c)).containsExactly("x");
		assertThat(envios()).as("sem retry: o evento já está em webhook_evento").hasSize(1);
		assertThat(enviadasRegistradas(idPrincipal)).isEmpty();
	}

	@Test
	void ca08_14_o_dedupe_e_por_numero_o_mesmo_id_em_dois_numeros_trata_nos_dois() {
		long beta = numeroBeta();
		autorizada(CLIENTE);
		autorizadaEm(beta, CLIENTE);
		postar(inst("teste"), msg(CLIENTE, "M1").texto("ANOTAR x"));
		postar(inst("beta"), msg(CLIENTE, "M1").texto("ANOTAR x"));
		esperarEnvios(2);
		assertThat(contar("fato", "")).isEqualTo(2);
	}

	// ---- CA08.15 ----

	// port: test_evolution_fora_do_ar_no_envio_nao_derruba_o_worker
	@Test
	void ca08_15_evolution_fora_durante_uma_rajada_o_processamento_seguinte_continua() {
		long c = autorizada(CLIENTE);
		evo.falhar("sendtext", "recusada");
		for (int k = 1; k <= 5; k++) {
			postar(msg(CLIENTE).texto("ANOTAR f" + k));
		}
		esperarAte(() -> fatos(c).size() == 5, 20);
		aquietar();
		assertThat(fatos(c)).containsExactly("f1", "f2", "f3", "f4", "f5");
		evo.curar("sendtext");
		assertThat(comando("MEMORIA")).startsWith("Fatos guardados:\n1. f1");
		// o envio da resposta acontece sob o lock, que só é solto depois de o teste já ter lido a resposta
		esperarAte(() -> locks.quantos() == 0, 15);
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca08_15_anotar_com_envio_com_erro_500_o_fato_fica_e_o_lock_e_solto() {
		long c = autorizada(CLIENTE);
		evo.falhar("sendtext", "500");
		var inicio = System.nanoTime();
		postar(msg(CLIENTE, "M1").texto("ANOTAR x"));
		assertThat((System.nanoTime() - inicio) / 1e9).as("o webhook já respondeu 200").isLessThan(3.0);
		esperarAte(() -> log.tem("ERROR", "Falha ao enviar mensagem pela Evolution (instância " + principal() + ") para " + CLIENTE), 10);
		// o log de erro sai ANTES de o envio ser registrado como em dúvida (CanalEvolution): espera-se o registro e o lock solto
		esperarAte(() -> emDuvida.quantos() == 1, 10);
		esperarAte(() -> locks.quantos() == 0, 10);
		assertThat(fatos(c)).containsExactly("x");
		assertThat(emDuvida.quantos()).isEqualTo(1);
		assertThat(enviadasRegistradas(idPrincipal)).isEmpty();
		evo.curar("sendtext");
		// o lock foi solto: a próxima mensagem da conversa é tratada
		assertThat(comando("MEMORIA")).isEqualTo("Fatos guardados:\n1. x");
	}

	// CA08.15, timeout de 15 s: leva ~15 s de relógio real
	@Test
	void ca08_15_anotar_com_o_sendtext_em_timeout_o_fato_fica_o_envio_fica_em_duvida_e_o_eco_e_ignorado() {
		long c = autorizada(CLIENTE);
		evo.falhar("sendtext", "timeout");
		var inicio = System.nanoTime();
		postar(msg(CLIENTE, "M1").texto("ANOTAR x"));
		assertThat((System.nanoTime() - inicio) / 1e9).as("o webhook responde antes do timeout do envio").isLessThan(5.0);
		esperarAte(() -> log.tem("ERROR", "Falha ao enviar mensagem pela Evolution (instância " + principal() + ") para " + CLIENTE), 30);
		// o log de erro sai ANTES de o envio ser registrado como em dúvida (CanalEvolution): espera-se o registro e o lock solto
		esperarAte(() -> emDuvida.quantos() == 1, 10);
		esperarAte(() -> locks.quantos() == 0, 10);
		assertThat(fatos(c)).containsExactly("x");
		assertThat(emDuvida.quantos()).isEqualTo(1);
		assertThat(enviadasRegistradas(idPrincipal)).isEmpty();
		esperarAte(() -> locks.quantos() == 0, 10);
		// o fromMe desse envio, que chega depois e sem registro, é ignorado como mensagem do celular
		evo.curar("sendtext");
		int antes = evo.chamadas("sendtext").size();
		postar(msg(CLIENTE, "BOT-QUE-SAIU").deMim().texto("Anotado como fato 1."));
		aquietar();
		assertThat(evo.chamadas("sendtext").size()).isEqualTo(antes + 1); // só a da sentinela
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(fatos(c)).containsExactly("x");
		assertThat(comando("MEMORIA")).isEqualTo("Fatos guardados:\n1. x");
	}

	// CA08.10 (PESSOAL): um fromMe com o mesmo texto de um envio em dúvida NÃO consome o registro
	// port: test_qa_rf_a_pessoal_nao_consome_o_registro
	@Test
	void ca08_10_no_pessoal_um_fromme_com_o_mesmo_texto_nao_consome_o_registro() {
		autorizada(CLIENTE);
		emDuvida.registrar(idPrincipal, CLIENTE, "texto qualquer");
		int mensagensAntes = contar("mensagem", "");
		postar(msg(CLIENTE).deMim().texto("texto qualquer"));
		aquietar();
		assertThat(emDuvida.quantos()).isEqualTo(1);
		assertThat(contar("mensagem", "")).isEqualTo(mensagensAntes);
		assertThat(cerebro.chamadas()).isEmpty();
	}

	// port: test_lembrete_falha_de_envio_tenta_de_novo
	@Test
	void ca08_15_lembrete_com_envio_falhando_nao_marca_e_sai_no_ciclo_seguinte() {
		long c = autorizada(CLIENTE);
		long l = semearLembrete(c, "remédio", agoraMais(-60));
		evo.falhar("sendtext", "500");
		lembretes.verificarUmaVez();
		assertThat(jdbc.sql("SELECT disparado_em FROM lembrete WHERE id = ?").param(l).query().listOfRows().getFirst().get("disparado_em")).isNull();
		evo.curar("sendtext");
		lembretes.verificarUmaVez();
		assertThat(jdbc.sql("SELECT disparado_em FROM lembrete WHERE id = ?").param(l).query().listOfRows().getFirst().get("disparado_em"))
			.isEqualTo(agoraMais(0));
		assertThat(textosEnviados()).containsExactly("⏰ Lembrete: remédio", "⏰ Lembrete: remédio");
	}
}
