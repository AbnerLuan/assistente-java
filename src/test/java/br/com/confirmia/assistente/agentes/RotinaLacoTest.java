package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;

/**
 * CA11b.13 (D9, central.py:1292-1326): o laco espera o intervalo ANTES de cada volta (inclusive da primeira), sobrevive a excecao
 * da volta, roda uma volta por vez, e a RotinaDaCentral e criada so no PESSOAL configurado, na mesma fase do DisparoDeLembretes.
 * Intervalo de 1,5 s nos testes. Tempo real: leva ~30 s.
 */
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(300)
class RotinaLacoTest extends BaseDaRotinaViva {

	@Autowired
	private DisparoDeLembretes disparoDeLembretes;

	// port: test_ciclo_de_vida_pessoal_configurado_cria_e_encerra_a_tarefa
	@Test
	void ca11b_13_pessoal_configurado_cria_a_rotina_que_sobe_e_encerra_sem_consultar_na_subida() {
		rotina.start();
		assertThat(rotina.isRunning()).isTrue();
		assertThat(central.pedidos()).as("nada e consultado na subida: espera o intervalo antes da primeira volta").isEmpty();
		rotina.stop();
		assertThat(rotina.isRunning()).isFalse();
	}

	@Test
	void ca11b_13_a_rotina_para_na_mesma_fase_do_disparo_de_lembretes_da_spec_08() {
		assertThat(rotina.getPhase()).isEqualTo(disparoDeLembretes.getPhase());
		assertThat(rotina.isAutoStartup()).isTrue();
	}

	// port: test_laco_espera_o_intervalo_e_nao_morre_com_excecao (a espera antes da primeira volta)
	@Test
	void ca11b_13_o_laco_espera_o_intervalo_antes_da_primeira_volta() throws Exception {
		falsa.lembretes.add(item());
		long inicio = System.nanoTime();
		rotina.start();
		dormir(600);
		assertThat(consultasDeLembrete()).as("ainda dentro do intervalo").isZero();
		assertThat(tentativas()).isZero();
		aguardar(() -> consultasDeLembrete() >= 1, 15);
		double segundos = (System.nanoTime() - inicio) / 1e9;
		assertThat(segundos).as("a primeira volta so depois do intervalo de 1,5 s").isGreaterThanOrEqualTo(1.3);
		aguardar(() -> !textos().isEmpty(), 10);
		assertThat(textos()).containsExactly("Lembrete: Pagar IPVA (vence hoje, alta)");
	}

	// port: test_laco_espera_o_intervalo_e_nao_morre_com_excecao
	@Test
	void ca11b_13_o_laco_sobrevive_a_excecao_da_volta_e_registra_o_erro() {
		// a data fora de 1..9999 em UTC derruba a volta dos lembretes (D8): o laco segue
		var ruim = item();
		ruim.put("lembrarEm", "9999-12-31T23:59:59-03:00");
		falsa.lembretes.add(ruim);
		rotina.start();
		aguardar(() -> consultasDeLembrete() >= 3, 30);
		assertThat(rotina.isRunning()).isTrue();
		assertThat(log.tem("ERROR", "Falha ao verificar os lembretes da Central")).isTrue();
		assertThat(tentativas()).isZero();
	}

	// "uma volta por vez no processo": um envio de 3,5 s (acima do intervalo) segura as voltas seguintes
	@Test
	void ca11b_13_uma_volta_por_vez_o_envio_lento_segura_as_voltas_seguintes() throws Exception {
		falsa.lembretes.add(item(1, "A", LEMB));
		falsa.lembretes.add(item(2, "B", LEMB));
		resultadosDeEnvio("atraso:3500");
		rotina.start();
		aguardar(() -> falsa.ordem.contains("envio:ok"), 15);
		int consultas = consultasDeLembrete();
		dormir(2500);
		assertThat(consultasDeLembrete()).as("nenhuma outra volta enquanto uma esta em curso").isEqualTo(consultas);
		assertThat(evo.maxSimultaneoPara(DONO)).isEqualTo(1);
		aguardar(() -> textos().size() == 2, 20);
		assertThat(textos()).containsExactly("Lembrete: A", "Lembrete: B");
	}

	// port: test_ca34_5_o_laco_da_rotina_chama_as_revisoes, test_ca34_7_pessoal_cria_a_tarefa_que_inclui_as_revisoes
	// a tarefa e uma so (D1 da 34): as revisoes entram na mesma volta, e o intervalo de 10 min segura as consultas seguintes
	@Test
	void ca11b_13_o_laco_da_rotina_chama_as_revisoes_na_mesma_volta_e_o_intervalo_de_10_min_segura_as_seguintes() {
		falsa.pendentes.add(rev());
		falsa.lembretes.add(item());
		rotina.start();
		aguardar(() -> textos().size() == 2, 20);
		assertThat(textos()).containsExactly("Lembrete: Pagar IPVA (vence hoje, alta)", TEXTO_REV);
		aguardar(() -> consultasDeLembrete() >= 3, 20);
		assertThat(consultasDeRevisao()).as("o intervalo de 10 min segura as voltas seguintes").isEqualTo(1);
	}

	// port: test_encerrar_sem_laco_e_imediato
	@Test
	void ca11b_13_encerrar_sem_laco_e_imediato_e_pode_repetir() {
		long inicio = System.nanoTime();
		rotina.stop();
		rotina.stop();
		assertThat((System.nanoTime() - inicio) / 1e9).isLessThan(2.0);
		assertThat(rotina.isRunning()).isFalse();
	}
}
