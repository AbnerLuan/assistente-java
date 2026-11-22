package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.SmartLifecycle;

import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/**
 * CA16.15 (reinicio do processo no meio, sem mandar duas vezes: garantia 7) e CA16.16 (concorrencia entre trabalhadores: D6, D10), com
 * threads reais e barreira. "Reiniciar" e descartar o trabalhador e criar um NOVO {@link TrabalhadorDoEnvioEmMassa} sobre o mesmo banco
 * ({@code contexto.getAutowireCapableBeanFactory().createBean(...)}: o construtor nao tem efeito colateral; a trava da D4 so roda no
 * start()). A queda no meio do sendText e o cancelamento (D8) usam a falsa "segura". Nada espera tempo real: o relogio e o de teste.
 * Portados de test_ca26_5_* e test_ca26_* do desligamento.
 */
class ReinicioEConcorrenciaTest extends BaseDoEnvioEmMassa {

	@Autowired
	ApplicationContext contexto;

	private TrabalhadorDoEnvioEmMassa novoTrabalhador() {
		return contexto.getAutowireCapableBeanFactory().createBean(TrabalhadorDoEnvioEmMassa.class);
	}

	private void enviandoDesde(long loteId, int ordem, long segundosAtras) {
		jdbc.sql("UPDATE atendimento_envio_item SET estado = 'enviando', reservado_em = ?, tentativas = 1 WHERE lote_id = ? AND ordem = ?")
			.params(agoraMais(-segundosAtras), loteId, ordem).update();
	}

	// --- CA16.15 ---

	@Test
	void ca16_15_item_enviando_antigo_301_s_vira_incerto_interrompido_soma_uma_falha_e_nunca_e_reenviado() { // port: test_ca26_5_reinicio_item_enviando_antigo_...
		long id = novoLote("numeros", tels(1, 2));
		enviandoDesde(id, 0, 301);
		trabalhador.recuperarVencidos();
		var i = itens(id).get(0);
		assertThat(i.get("estado")).isEqualTo("incerto");
		assertThat(i.get("motivo")).isEqualTo("interrompido");
		assertThat(l(lote(id).get("falhas_seguidas"))).isEqualTo(1);
		ciclo();
		assertThat(enviados()).containsExactly(tel(2));
		for (int n = 0; n < 5; n++) {
			em(300);
		}
		assertThat(enviados()).containsExactly(tel(2));
		assertThat(itens(id).get(0).get("estado")).isEqualTo("incerto");
	}

	@Test
	void ca16_15_item_enviando_recente_10_s_espera_e_o_lote_nao_envia_o_proximo_ate_o_prazo() { // port: test_ca26_5_reinicio_item_enviando_recente_...
		long id = novoLote("numeros", tels(1, 2));
		enviandoDesde(id, 0, 10);
		em(60);
		assertThat(estados(id).getFirst()).isEqualTo("enviando");
		assertThat(totalDeEnvios()).isZero();
		em(231); // 10 + 60 + 231 = 301 s desde a reserva
		assertThat(estados(id).getFirst()).isEqualTo("incerto");
		em(30);
		assertThat(enviados()).containsExactly(tel(2));
	}

	@Test
	void ca16_15_fronteira_exata_300_s_ainda_nao_venceu_e_301_vence() { // port: test_ca26_5_fronteira_exata_dos_300s_...
		long id = novoLote("numeros", List.of(tel(1)));
		enviandoDesde(id, 0, 300);
		ciclo();
		assertThat(estados(id)).containsExactly("enviando");
		em(1);
		assertThat(estados(id)).containsExactly("incerto");
		assertThat(totalDeEnvios()).isZero();
	}

	@Test
	void ca16_15_queda_depois_do_sendtext_e_antes_do_registro_um_novo_trabalhador_recolhe_como_incerto_e_nao_reenvia() throws Exception {
		long id = novoLote("numeros", tels(1, 2)); // port: test_ca26_5_reinicio_depois_do_envio_e_antes_do_registro_nao_reenvia
		EvolutionFalsa.Segura segura = evo.segurar("sendtext");
		var f = CompletableFuture.supplyAsync(this::ciclo);
		assertThat(segura.aguardarChegada()).isTrue();
		// a queda: o envio em curso e cancelado (D8: interrupcao + abort do HTTP) e o trabalhador e descartado
		trabalhador.encerrar(Duration.ZERO);
		segura.soltar();
		try {
			f.get(30, TimeUnit.SECONDS);
		}
		catch (java.util.concurrent.ExecutionException cancelado) {
			// o ciclo cancelado pode terminar com excecao: o que vale e o banco
		}
		assertThat(estados(id)).as("depois do cancelamento nada e gravado: o item fica enviando, nunca volta a pendente")
			.containsExactly("enviando", "pendente");
		assertThat(totalDeEnvios()).isEqualTo(1);
		esperarAte(() -> locks.quantos() == 0 && travas.quantas() == 0, 15);
		// a nova subida: o mesmo banco, o relogio + 301 s
		var novo = novoTrabalhador();
		avancar(301);
		for (int n = 0; n < 6; n++) {
			novo.ciclo();
			avancar(200);
		}
		assertThat(estados(id)).containsExactly("incerto", "enviado");
		assertThat(itens(id).get(0).get("motivo")).isEqualTo("interrompido");
		assertThat(enviados().stream().filter(t -> t.equals(tel(1)))).hasSize(1);
		assertThat(enviados().stream().filter(t -> t.equals(tel(2)))).hasSize(1);
		assertThat(totalDeEnvios()).isEqualTo(2);
	}

	@Test
	void ca16_15_o_cancelamento_nunca_vira_conexao_que_nao_abriu() throws Exception {
		long id = novoLote("numeros", List.of(tel(1)));
		EvolutionFalsa.Segura segura = evo.segurar("sendtext");
		var f = CompletableFuture.supplyAsync(this::ciclo);
		assertThat(segura.aguardarChegada()).isTrue();
		trabalhador.encerrar(Duration.ZERO);
		segura.soltar();
		try {
			f.get(30, TimeUnit.SECONDS);
		}
		catch (java.util.concurrent.ExecutionException ignorado) {
			// ok
		}
		assertThat(itens(id).get(0).get("estado")).isEqualTo("enviando");
		assertThat(l(itens(id).get(0).get("tentativas"))).isEqualTo(1);
		for (int n = 0; n < 5; n++) {
			em(61);
		}
		assertThat(totalDeEnvios()).as("antes do prazo de 300 s ninguem reenvia").isEqualTo(1);
	}

	@Test
	void ca16_15_desligamento_espera_o_envio_que_termina_dentro_do_prazo() throws Exception { // port: test_ca26_5_desligamento_espera_o_envio_...
		long id = novoLote("numeros", tels(1, 2));
		EvolutionFalsa.Segura segura = evo.segurar("sendtext");
		var ciclo = CompletableFuture.supplyAsync(this::ciclo);
		assertThat(segura.aguardarChegada()).isTrue();
		assertThat(trabalhador.quantosEmCurso()).isEqualTo(1);
		var desligando = CompletableFuture.runAsync(() -> trabalhador.encerrar(Duration.ofSeconds(20)));
		segura.soltar();
		desligando.get(30, TimeUnit.SECONDS);
		ciclo.get(30, TimeUnit.SECONDS);
		assertThat(estados(id)).containsExactly("enviado", "pendente");
		assertThat(trabalhador.quantosEmCurso()).isZero();
	}

	@Test
	void ca16_15_desligamento_cancela_o_que_nao_termina_no_prazo_de_20_s_do_monotonico_e_o_item_fica_enviando() throws Exception {
		long id = novoLote("numeros", tels(1, 2)); // port: test_ca26_5_desligamento_durante_o_envio_cancela_depois_do_prazo_...
		EvolutionFalsa.Segura segura = evo.segurar("sendtext");
		var ciclo = CompletableFuture.supplyAsync(this::ciclo);
		assertThat(segura.aguardarChegada()).isTrue();
		var desligando = CompletableFuture.runAsync(() -> trabalhador.encerrar(Duration.ofSeconds(20)));
		// o prazo e contado no Monotonico, nunca em espera real. O encerrar pode ler o inicio do prazo depois do primeiro avanco (o
		// runAsync nao tem hora para comecar): avanca de novo ate ele voltar
		long limite = System.nanoTime() + Duration.ofSeconds(30).toNanos();
		while (!desligando.isDone() && System.nanoTime() < limite) {
			relogio.monotonico().avancar(Duration.ofSeconds(21));
			Thread.onSpinWait();
		}
		desligando.get(30, TimeUnit.SECONDS);
		segura.soltar();
		try {
			ciclo.get(30, TimeUnit.SECONDS);
		}
		catch (java.util.concurrent.ExecutionException cancelado) {
			// ok
		}
		assertThat(estados(id)).containsExactly("enviando", "pendente");
		assertThat(totalDeEnvios()).isEqualTo(1);
		esperarAte(() -> locks.quantos() == 0 && travas.quantas() == 0, 15);
		assertThat(trabalhador.quantosEmCurso()).isZero();
		// proxima subida: antes do prazo continua enviando; depois vira incerto e nunca e reenviado
		em(200);
		assertThat(estados(id).getFirst()).isEqualTo("enviando");
		avancar(300);
		for (int n = 0; n < 3; n++) {
			em(200);
		}
		assertThat(estados(id)).containsExactly("incerto", "enviado");
		assertThat(enviados().stream().filter(t -> t.equals(tel(1)))).hasSize(1);
	}

	@Test
	void ca16_15_encerrar_sem_nada_em_curso_volta_logo() { // port: test_ca26_5_encerrar_sem_nada_em_curso_volta_logo
		long antes = System.nanoTime();
		trabalhador.encerrar(Duration.ofMillis(10));
		assertThat(System.nanoTime() - antes).isLessThan(Duration.ofSeconds(5).toNanos());
		assertThat(trabalhador.quantosEmCurso()).isZero();
	}

	@Test
	void ca16_15_o_trabalhador_e_um_smart_lifecycle_e_o_stop_chama_o_encerrar() {
		var novo = novoTrabalhador();
		assertThat(novo).isInstanceOf(SmartLifecycle.class);
		var chamado = new boolean[1];
		((SmartLifecycle) novo).stop(() -> chamado[0] = true);
		assertThat(chamado[0]).isTrue();
		assertThat(novo.quantosEmCurso()).isZero();
	}

	// --- CA16.16 ---

	@RepeatedTest(20)
	void ca16_16_tres_ciclos_simultaneos_no_mesmo_lote_um_processa_a_soma_da_1_e_a_falsa_registra_um_sendtext() { // port: test_ca26_5_dois_ciclos_concorrentes_...
		long id = novoLote("numeros", tels(1, 3));
		var tarefas = new ArrayList<Callable<Integer>>();
		for (int i = 0; i < 3; i++) {
			tarefas.add(trabalhador::ciclo);
		}
		var r = emParalelo(tarefas);
		assertThat(r.stream().mapToInt(Integer::intValue).sum()).isEqualTo(1);
		assertThat(enviados()).containsExactly(tel(1));
		assertThat(estados(id)).containsExactly("enviado", "pendente", "pendente");
	}

	@RepeatedTest(20)
	void ca16_16_tres_trabalhadores_diferentes_no_mesmo_banco_enviam_uma_vez() { // D10: a garantia vale tambem entre processos
		long id = novoLote("numeros", tels(1, 3));
		var tarefas = new ArrayList<Callable<Integer>>();
		for (int i = 0; i < 3; i++) {
			var t = novoTrabalhador();
			tarefas.add(t::ciclo);
		}
		var r = emParalelo(tarefas);
		assertThat(r.stream().mapToInt(Integer::intValue).sum()).isEqualTo(1);
		assertThat(enviados()).containsExactly(tel(1));
		assertThat(estados(id)).containsExactly("enviado", "pendente", "pendente");
	}

	@Test
	void ca16_16_dois_rodar_simultaneos_com_a_pausa_de_teste_e_o_relogio_parado_cada_lote_envia_o_primeiro_item_uma_vez() throws Exception { // port: test_ca26_5_dois_trabalhadores_rodar_...
		sorteio.intervalo = 30;
		long a = novoLote("numeros", tels(1, 2));
		long b = novoLote("numero_id", numB, "numeros", tels(1, 2));
		pausa.paraDepoisDe = 4;
		var segundo = novoTrabalhador();
		var t1 = new Thread(trabalhador::rodar, "rodar-1");
		var t2 = new Thread(segundo::rodar, "rodar-2");
		t1.start();
		t2.start();
		t1.join(Duration.ofSeconds(60));
		t2.join(Duration.ofSeconds(60));
		assertThat(t1.isAlive() || t2.isAlive()).as("a PausaDeTeste interrompeu os dois lacos").isFalse();
		assertThat(estados(a)).containsExactly("enviado", "pendente");
		assertThat(estados(b)).containsExactly("enviado", "pendente");
		assertThat(envios()).extracting(Enviado::instancia, e -> e.number().replaceAll("@.*$", "")).containsExactlyInAnyOrder(
				org.assertj.core.groups.Tuple.tuple("atend-a", tel(1)), org.assertj.core.groups.Tuple.tuple("atend-b", tel(1)));
	}

	@RepeatedTest(20)
	void ca16_16_outro_processo_marca_o_item_enviado_durante_a_verificacao_nada_e_enviado() { // port: test_ca26_5_outro_processo_ja_enviou_...
		long id = novoLote("numeros", List.of(tel(1)));
		evo.aoReceber("numeros", p -> jdbc.sql("UPDATE atendimento_envio_item SET estado = 'enviado' WHERE lote_id = ?").param(id).update());
		ciclo();
		assertThat(totalDeEnvios()).isZero();
		assertThat(estados(id)).containsExactly("enviado");
	}

	@Test
	void ca16_16_ciclos_e_criacoes_concorrentes_em_lotes_de_dois_numeros_nunca_duplicam() {
		long a = novoLote("numeros", tels(1, 3));
		long b = novoLote("numero_id", numB, "numeros", tels(1, 3));
		var tarefas = new ArrayList<Callable<Integer>>();
		for (int i = 0; i < 4; i++) {
			tarefas.add(trabalhador::ciclo);
		}
		emParalelo(tarefas);
		assertThat(envios()).hasSize(2);
		assertThat(estados(a).stream().filter(e -> e.equals("enviado"))).hasSize(1);
		assertThat(estados(b).stream().filter(e -> e.equals("enviado"))).hasSize(1);
	}

	@Test
	void ca16_16_trabalhador_tem_a_assinatura_esperada() {
		assertThat(trabalhador.ciclo()).isGreaterThanOrEqualTo(0);
		List<String> metodos = java.util.Arrays.stream(TrabalhadorDoEnvioEmMassa.class.getMethods()).map(m -> m.getName()).toList();
		assertThat(metodos).contains("ciclo", "rodar", "encerrar", "recuperarVencidos", "pausarDesconectados", "tomar", "devidos", "quantosEmCurso");
	}
}
