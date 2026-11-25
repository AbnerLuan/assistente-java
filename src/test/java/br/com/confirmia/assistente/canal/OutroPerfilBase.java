package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA08.6 (garantia 8, D4): o canal de uma instância do outro perfil não faz pedido nenhum em enviarTexto, digitando,
 * baixarMidia e idsDoBot, grava o ERROR de canal.py:191 com a ação e devolve a falha de cada operação. A do próprio perfil
 * chama normalmente. A Evolution é compartilhada pelos dois perfis; o AfterEach da base também confere que nenhum pedido
 * a instância do outro perfil chegou à falsa.
 */
@Timeout(60)
abstract class OutroPerfilBase extends BaseComEvolution {

	/** A instância que é do outro perfil: atend-alheia no PESSOAL, alheia no ATENDIMENTO. */
	private String alheia() {
		return atendimento() ? "alheia" : "atend-alheia";
	}

	private long numeroAlheio() {
		return semearNumero(alheia(), "Alheia", 0, 1, "conectado", null, "100000000000077@lid");
	}

	private boolean erroDaBarreira(String acao) {
		return log.tem("ERROR", "Instância " + alheia() + " é do outro perfil (o atendimento só opera atend-*): " + acao
				+ " recusado, a Evolution não foi chamada");
	}

	private long pedidosAEvolution() {
		return evo.pedidos().size();
	}

	@Test
	void ca08_6_enviar_texto_nao_chama_a_evolution_e_devolve_envio_false() {
		long id = numeroAlheio();
		long antes = pedidosAEvolution();
		var envio = enviar(canal(id), id, CLIENTE, "não pode sair", null);
		assertThat(envio).isEqualTo(new Envio(false, null));
		assertThat(envio.incerto()).isFalse();
		assertThat(envio.recusado()).isFalse();
		assertThat(pedidosAEvolution()).isEqualTo(antes);
		assertThat(evo.chamadas("sendtext")).isEmpty();
		assertThat(erroDaBarreira("enviar mensagem")).as(log.tudo()).isTrue();
		assertThat(enviadasRegistradas(id)).isEmpty();
		assertThat(emDuvida.quantos()).isZero();
	}

	@Test
	void ca08_6_digitando_nao_cria_laco_nem_pedido() throws Exception {
		long id = numeroAlheio();
		var canal = canal(id);
		try (var d = canal.digitando(CLIENTE)) {
			dormir(300);
			assertThat(evo.chamadas("presence")).isEmpty();
		}
		assertThat(evo.chamadas("presence")).isEmpty();
		assertThat(erroDaBarreira("mostrar 'digitando'")).as(log.tudo()).isTrue();
	}

	@Test
	void ca08_6_baixar_midia_devolve_vazio_sem_chamar() throws Exception {
		long id = numeroAlheio();
		byte[] bytes = canal(id).baixarMidia(chaveDaMensagem("M1"));
		assertThat(bytes).isEmpty();
		assertThat(evo.chamadas("midia")).isEmpty();
		assertThat(erroDaBarreira("baixar mídia")).as(log.tudo()).isTrue();
	}

	@Test
	void ca08_6_ids_do_bot_devolve_conjunto_vazio_sem_consultar_nem_gravar() {
		long id = numeroAlheio();
		var ids = canal(id).idsDoBot();
		assertThat(ids).isEmpty();
		assertThat(evo.chamadas("fetch")).isEmpty();
		assertThat(erroDaBarreira("buscar os ids do bot")).as(log.tudo()).isTrue();
		var linha = jdbc.sql("SELECT telefone, bot_lid FROM numero WHERE id = ?").param(id).query().listOfRows().getFirst();
		assertThat(linha.get("telefone")).isNull();
		assertThat(linha.get("bot_lid")).isEqualTo("100000000000077@lid");
	}

	// port: test_barreira_canal_real_concorrente_nunca_levanta
	@Test
	void ca08_6_cinquenta_chamadas_concorrentes_nunca_lancam() throws Exception {
		long id = numeroAlheio();
		var canal = canal(id);
		var pool = Executors.newFixedThreadPool(50);
		var largada = new CountDownLatch(1);
		var futuros = new ArrayList<Future<Object>>();
		try {
			for (int i = 0; i < 50; i++) {
				int n = i;
				Callable<Object> tarefa = () -> {
					largada.await();
					return switch (n % 4) {
						case 0 -> enviar(canal, id, jidN(30 + n), "m" + n, null);
						case 1 -> canal.idsDoBot();
						case 2 -> canal.baixarMidia(chaveDaMensagem("M" + n));
						default -> {
							try (var d = canal.digitando(CLIENTE)) {
								yield "digitando";
							}
						}
					};
				};
				futuros.add(pool.submit(Propaga.call(tarefa)));
			}
			largada.countDown();
			List<Object> resultados = new ArrayList<>();
			for (var f : futuros) {
				assertThatCode(() -> resultados.add(f.get(30, TimeUnit.SECONDS))).doesNotThrowAnyException();
			}
			assertThat(resultados).hasSize(50);
			for (int i = 0; i < 50; i++) {
				switch (i % 4) {
					case 0 -> assertThat(resultados.get(i)).isEqualTo(new Envio(false, null));
					case 1 -> assertThat((java.util.Set<?>) resultados.get(i)).isEmpty();
					case 2 -> assertThat((byte[]) resultados.get(i)).isEmpty();
					default -> assertThat(resultados.get(i)).isEqualTo("digitando");
				}
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(evo.pedidos()).isEmpty();
		assertThat(enviadasRegistradas(id)).isEmpty();
		// cada operação recusada grava o seu ERROR da barreira (canal.py:191)
		assertThat(log.quantos("ERROR", "Instância " + alheia() + " é do outro perfil")).isEqualTo(50);
	}

	@Test
	void ca08_6_controle_positivo_a_instancia_do_proprio_perfil_chama_normalmente() throws Exception {
		long beta = numeroBeta();
		var canal = canal(beta);
		assertThat(enviar(canal, beta, CLIENTE, "olá", null)).isEqualTo(new Envio(true, "BOT1"));
		evo.midia("audio!".getBytes());
		assertThat(canal.baixarMidia(chaveDaMensagem("M1"))).isEqualTo("audio!".getBytes());
		assertThat(canal.idsDoBot()).containsExactly(JID2);
		assertThat(evo.chamadas("sendtext").getFirst().caminho()).isEqualTo("/message/sendText/" + inst("beta"));
		assertThat(evo.chamadas("midia")).hasSize(1);
		assertThat(log.tem("ERROR", "é do outro perfil")).isFalse();
	}
}
