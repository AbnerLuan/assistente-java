package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agentes.DisparoDeLembretes;
import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA08.13 (D7): dois eventos da mesma conversa entram no lock na ordem de chegada (FilaDaConversa); conversas diferentes não
 * se bloqueiam; o mesmo jid em dois números não compartilha lock nem fila; um lembrete da conversa espera o lock.
 * Fonte: test_10_conversas_simultaneas_nao_se_bloqueiam, test_mesma_conversa_em_serie_historico_alternado,
 * test_mesmo_jid_em_dois_numeros_nao_compartilham_lock, test_concorrencia_lembretes.py.
 */
@Timeout(120)
class OrdemEConcorrenciaTest extends BaseDoTratador {

	@Autowired
	private DisparoDeLembretes lembretes;

	@RepeatedTest(5)
	void ca08_13_dez_anotar_da_mesma_conversa_dao_os_fatos_e_as_respostas_na_ordem() {
		long c = autorizada(CLIENTE);
		// a Evolution demora um pouco em cada sendText: uma inversão de ordem ou uma sobreposição apareceria
		evo.antesDeResponderSendText((p, id) -> dormir(20));
		for (int k = 1; k <= 10; k++) {
			postar(msg(CLIENTE).texto("ANOTAR item " + k));
		}
		esperarEnvios(10);
		aquietar();
		List<String> esperadosFatos = new ArrayList<>();
		List<String> esperadasRespostas = new ArrayList<>();
		for (int k = 1; k <= 10; k++) {
			esperadosFatos.add("item " + k);
			esperadasRespostas.add("Anotado como fato " + k + ".");
		}
		assertThat(fatos(c)).isEqualTo(esperadosFatos);
		assertThat(textosEnviados()).isEqualTo(esperadasRespostas);
		assertThat(evo.maxSimultaneoPara(CLIENTE)).isEqualTo(1);
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca08_13_com_o_cerebro_lento_a_mesma_conversa_e_em_serie_e_na_ordem() {
		autorizada(CLIENTE);
		var retencao = cerebro.segurar(ch -> ch.entrada().texto().equals("m1"));
		postar(msg(CLIENTE).texto("m1"));
		assertThat(retencao.aguardarEntrada()).isTrue();
		postar(msg(CLIENTE).texto("m2"));
		postar(msg(CLIENTE).texto("m3"));
		aquietarSemSentinela();
		assertThat(cerebro.textos()).as("m2 e m3 esperam o lock de m1").containsExactly("m1");
		retencao.liberar();
		esperarCerebro(3);
		assertThat(cerebro.textos()).containsExactly("m1", "m2", "m3");
	}

	private void aquietarSemSentinela() {
		dormir(500);
	}

	// port: test_10_conversas_simultaneas_nao_se_bloqueiam
	@Test
	void ca08_13_dez_conversas_diferentes_com_o_cerebro_bloqueado_entram_todas_ao_mesmo_tempo() {
		var jids = new ArrayList<String>();
		for (int i = 0; i < 10; i++) {
			String jid = jidN(30 + i);
			jids.add(jid);
			autorizada(jid);
		}
		var todosDentro = new CountDownLatch(10);
		var soltar = new CountDownLatch(1);
		cerebro.aoReceber(ch -> {
			todosDentro.countDown();
			try {
				soltar.await(30, TimeUnit.SECONDS);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
			}
		});
		for (String jid : jids) {
			postar(msg(jid).texto("oi " + jid));
		}
		try {
			boolean entraramTodas;
			try {
				entraramTodas = todosDentro.await(10, TimeUnit.SECONDS);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
				entraramTodas = false;
			}
			assertThat(entraramTodas).as("em série, só a primeira entraria").isTrue();
			assertThat(locks.quantos()).isEqualTo(10);
		}
		finally {
			soltar.countDown();
		}
		esperarCerebro(10);
	}

	// port: test_mesmo_jid_em_dois_numeros_nao_compartilham_lock
	@Test
	void ca08_13_o_mesmo_jid_em_dois_numeros_nao_compartilha_lock_nem_fila() {
		long beta = numeroBeta();
		autorizada(CLIENTE);
		autorizadaEm(beta, CLIENTE);
		var retencao = cerebro.segurar(ch -> ch.entrada().texto().equals("do teste"));
		postar(inst("teste"), msg(CLIENTE).texto("do teste"));
		assertThat(retencao.aguardarEntrada()).isTrue();
		postar(inst("beta"), msg(CLIENTE).texto("do beta"));
		esperarCerebro(2);
		assertThat(cerebro.textos()).containsExactlyInAnyOrder("do teste", "do beta");
		assertThat(locks.ocupado(idPrincipal, CLIENTE)).isTrue();
		retencao.liberar();
	}

	@Test
	void ca08_13_dois_numeros_respondendo_ao_mesmo_jid_ao_mesmo_tempo_nunca_tem_dois_sendtext_abertos() {
		long beta = numeroBeta();
		autorizada(CLIENTE);
		autorizadaEm(beta, CLIENTE);
		evo.antesDeResponderSendText((p, id) -> dormir(250));
		cerebro.responder("resposta");
		postar(inst("teste"), msg(CLIENTE).texto("oi"));
		postar(inst("beta"), msg(CLIENTE).texto("oi"));
		esperarEnvios(2);
		aquietar();
		assertThat(envios()).extracting(BaseDeEnvio.Enviado::instancia).containsExactlyInAnyOrder(inst("teste"), inst("beta"));
		assertThat(evo.maxSimultaneoPara(CLIENTE)).as("a trava de envio é por jid de destino").isEqualTo(1);
	}

	// port: test_lembrete_de_uma_conversa_nao_espera_o_lock_de_outra
	@Test
	void ca08_13_lembrete_da_conversa_disparado_durante_o_tratamento_espera_o_lock_e_sai_depois_da_resposta() throws Exception {
		long c = autorizada(CLIENTE);
		cerebro.responder("resposta do agente");
		var retencao = cerebro.segurar(ch -> true);
		postar(msg(CLIENTE).texto("oi"));
		assertThat(retencao.aguardarEntrada()).isTrue();
		semearLembrete(c, "água", agoraMais(-60));
		var ciclo = Thread.ofVirtual().start(Propaga.run(lembretes::verificarUmaVez));
		dormir(700);
		assertThat(envios()).as("o lembrete espera o lock da conversa").isEmpty();
		retencao.liberar();
		esperarEnvios(2);
		ciclo.join(35_000);
		assertThat(textosEnviados()).containsExactly("resposta do agente", "⏰ Lembrete: água");
	}

	// port: test_10_conversas_simultaneas_nao_se_bloqueiam (30 conversas)
	@Test
	void ca08_13_eventos_de_conversas_diferentes_chegando_juntos_sao_todos_tratados() throws Exception {
		var jids = new ArrayList<String>();
		for (int i = 0; i < 30; i++) {
			String jid = jidN(30 + i);
			jids.add(jid);
			autorizada(jid);
		}
		var pool = Executors.newFixedThreadPool(30);
		var largada = new CountDownLatch(1);
		try {
			var fs = new ArrayList<Future<?>>();
			for (String jid : jids) {
				fs.add(pool.submit(Propaga.call(() -> {
					largada.await();
					postar(msg(jid).texto("ANOTAR " + jid));
					return null;
				})));
			}
			largada.countDown();
			for (var f : fs) {
				f.get(30, TimeUnit.SECONDS);
			}
		}
		finally {
			pool.shutdownNow();
		}
		esperarEnvios(30);
		assertThat(contar("fato", "")).isEqualTo(30);
		// O lock é solto logo depois do envio (o sendText já chegou à falsa): a última conversa pode ainda estar saindo dele
		esperarAte(() -> locks.quantos() == 0, 10);
	}
}
