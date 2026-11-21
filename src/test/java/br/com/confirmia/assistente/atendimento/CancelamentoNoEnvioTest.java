package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

/**
 * CA12.35 e CA12.36 (D6): o desligamento no meio do envio e a marca {@code enviando} (agendador.py, ESPERA_ENVIO_NO_DESLIGAMENTO_S).
 * Portes de test_qa_spec06_envio.py (ca06_16) e test_qa_spec06_volta1.py (marca presa, encerrar). O prazo do desligamento é 1 s no
 * teste (15 s em produção) e o "envio que nunca volta" é a falsa segurando a resposta DEPOIS de registrar o sendText.
 */
@TestPropertySource(properties = "assistente.atendimento.espera-envio-no-desligamento=1s")
@Timeout(240)
class CancelamentoNoEnvioTest extends BaseDosPortesFinais {

	/** O sendText número {@code em} fica preso: a falsa o registrou (o cliente recebeu), mas a resposta HTTP só volta tarde. */
	private AtomicInteger prenderNoEnvio(int em, long ms) {
		var visto = new AtomicInteger();
		aposEnvio(em, id -> {
			visto.incrementAndGet();
			dormir(ms);
		});
		return visto;
	}

	private void depois() {
		for (int i = 0; i < 3; i++) {
			relogio.avancar(Duration.ofMinutes(30));
			rodarAgendador();
		}
	}

	private void aposDesligar() {
		evo.antesDeResponderSendText(null);
		estadoDoAgendador.zerar();
	}

	// port: test_qa_spec06_envio.py::test_qa_ca06_16_cancelado_depois_da_evolution_aceitar_a_primeira_nao_duplica
	@Test
	void ca12_35_desligado_depois_de_a_evolution_aceitar_a_primeira_na_subida_o_cliente_nao_recebe_de_novo() {
		responderCom("Oi! Abrimos sim.");
		ligar("ia_primeiro");
		cliente("vocês abrem sábado?");
		vencer();
		var preso = prenderNoEnvio(1, 3500);
		var tarefas = agendador.ciclo();
		esperarAte(() -> preso.get() > 0, 15);
		agendador.encerrar();
		assertThat(tarefas).allMatch(t -> !t.isAlive());
		assertThat(enviadasAo(CLI)).containsExactly("Oi! Abrimos sim.");
		aposDesligar();
		reiniciar();
		vencer();
		rodarAgendador();
		vencer(600);
		rodarAgendador();
		assertThat(enviadasAo(CLI)).as("resposta duplicada ao cliente depois do reinício").containsExactly("Oi! Abrimos sim.");
	}

	// port: test_qa_spec06_envio.py::test_qa_ca06_16_cancelado_no_envio_da_segunda_nao_refaz
	@Test
	void ca12_35_cancelado_no_envio_da_segunda_a_subida_nao_refaz_nada() {
		prepararDuas();
		var preso = prenderNoEnvio(2, 3500);
		var tarefas = agendador.ciclo();
		esperarAte(() -> preso.get() > 0, 15);
		agendador.encerrar();
		assertThat(tarefas).allMatch(t -> !t.isAlive());
		aposDesligar();
		reiniciar();
		vencer(600);
		rodarAgendador();
		assertThat(enviadasAo(CLI)).containsExactlyElementsOf(DUAS);
		assertThat(empresa.quantos()).isEqualTo(1);
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_encerrar_com_envio_que_nunca_volta
	@Test
	void ca12_36_encerrar_com_envio_que_nunca_volta_marca_interrompido_no_envio_uma_vez() {
		long c = prepararDuas();
		var preso = prenderNoEnvio(1, 3500);
		var tarefas = agendador.ciclo();
		esperarAte(() -> preso.get() > 0, 15);
		long t0 = System.nanoTime();
		agendador.encerrar();
		assertThat((System.nanoTime() - t0) / 1_000_000).isLessThan(5000);
		assertThat(tarefas).allMatch(t -> !t.isAlive());
		aposDesligar();
		assertThat(reiniciar()).isEqualTo(1);
		assertThat(reiniciar()).isZero();
		depois();
		assertThat(enviadasAo(CLI)).containsExactly(DUAS.get(0));
		var p = pedidosDe(c).getFirst();
		assertThat(pedidosDe(c)).hasSize(1);
		assertThat(p.get("descartada_motivo")).isEqualTo("interrompido_no_envio");
		assertThat(num(p.get("enviadas"))).isZero();
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_encerrar_espera_o_envio_terminar
	@Test
	void ca12_36_encerrar_espera_o_envio_em_curso_terminar() {
		long c = prepararDuas();
		var comecou = new AtomicInteger();
		aposEnvio(1, id -> comecou.incrementAndGet());
		evo.atrasar("sendtext", 50);
		var tarefas = agendador.ciclo();
		esperarAte(() -> !pedidosDe(c).isEmpty() && "enviando".equals(pedidosDe(c).getFirst().get("descartada_motivo")), 15);
		agendador.encerrar();
		assertThat(tarefas).allMatch(t -> !t.isAlive());
		assertThat(enviadasAo(CLI)).containsExactlyElementsOf(DUAS);
		var p = pedidosDe(c).getFirst();
		assertThat(pedidosDe(c)).hasSize(1);
		assertThat(num(p.get("enviadas"))).isEqualTo(2);
		assertThat(p.get("descartada_motivo")).isNull();
		aposDesligar();
		assertThat(reiniciar()).isZero();
		depois();
		assertThat(enviadasAo(CLI)).containsExactlyElementsOf(DUAS);
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_encerrar_cancelado_durante_a_espera
	@Test
	void ca12_36_o_proprio_encerrar_interrompido_durante_a_espera_o_envio_termina_e_nada_duplica() {
		long c = prepararDuas();
		evo.atrasar("sendtext", 100);
		var tarefas = agendador.ciclo();
		esperarAte(() -> !pedidosDe(c).isEmpty() && "enviando".equals(pedidosDe(c).getFirst().get("descartada_motivo")), 15);
		var fim = new Thread(agendador::encerrar);
		fim.start();
		dormir(20);
		fim.interrupt();
		try {
			fim.join(20_000);
		}
		catch (InterruptedException interrompida) {
			Thread.currentThread().interrupt();
		}
		esperar(tarefas);
		aposDesligar();
		reiniciar();
		depois();
		assertThat(enviadasAo(CLI)).containsExactlyElementsOf(DUAS);
		assertThat(pedidosDe(c)).hasSize(1);
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_cancelado_entre_a_primeira_e_a_segunda
	@Test
	void ca12_36_cancelado_entre_a_primeira_e_a_segunda_fica_com_uma_enviada_e_interrompido_no_envio() {
		long c = prepararDuas();
		var preso = prenderNoEnvio(2, 3500);
		var tarefas = agendador.ciclo();
		esperarAte(() -> preso.get() > 0, 15);
		agendador.encerrar();
		assertThat(tarefas).allMatch(t -> !t.isAlive());
		aposDesligar();
		reiniciar();
		reiniciar();
		depois();
		assertThat(enviadasAo(CLI)).containsExactlyElementsOf(DUAS);
		var p = pedidosDe(c).getFirst();
		assertThat(pedidosDe(c)).hasSize(1);
		assertThat(num(p.get("enviadas"))).isEqualTo(1);
		assertThat(p.get("descartada_motivo")).isEqualTo("interrompido_no_envio");
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_excecao_ao_gravar_depois_da_evolution_aceitar
	@Test
	void ca12_35_excecao_ao_gravar_depois_da_evolution_aceitar_a_segunda_nao_sai_e_nada_e_refeito() {
		long c = prepararDuas();
		// o "disco cheio": o banco recusa a gravação da mensagem da IA (um gatilho no SQLite temporário do teste)
		jdbc.sql("CREATE TRIGGER falha_gravar_ia BEFORE INSERT ON mensagem WHEN NEW.papel = 'assistant' BEGIN SELECT RAISE(ABORT, "
				+ "'disco cheio'); END").update();
		try {
			rodarAgendador();
		}
		finally {
			jdbc.sql("DROP TRIGGER IF EXISTS falha_gravar_ia").update();
		}
		assertThat(enviadasAo(CLI)).containsExactly(DUAS.get(0));
		depois();
		assertThat(enviadasAo(CLI)).containsExactly(DUAS.get(0));
		reiniciar();
		depois();
		assertThat(enviadasAo(CLI)).as("refez o pedido que já tinha saído").containsExactly(DUAS.get(0));
		assertThat(pedidosDe(c).getFirst().get("descartada_motivo")).isEqualTo("interrompido_no_envio");
		responderCom("nova");
		cliente("oi de novo");
		vencer();
		rodarAgendador();
		depois();
		assertThat(enviadasAo(CLI)).isEqualTo(List.of(DUAS.get(0), "nova"));
	}

	// port: test_revisao_final_05_07.py::test_d_reserva_e_solta_em_descarte_e_cancelamento, test_qa_revisao_final.py::test_qa_rf_d_reserva_nunca_fica_presa (cancelamento)
	@Test
	void ca12_33_a_reserva_do_limite_vale_durante_o_envio_e_e_solta_no_cancelamento() {
		ligar("ia_primeiro");
		responderCom("uma", "duas");
		cliente("oi");
		vencer();
		var vistas = new java.util.concurrent.CopyOnWriteArrayList<Integer>();
		aposEnvio(1, id -> {
			vistas.add(estadoDoAgendador.reservadas(numA));
			dormir(3500);
		});
		var tarefas = agendador.ciclo();
		esperarAte(() -> !vistas.isEmpty(), 15);
		agendador.encerrar();
		assertThat(tarefas).allMatch(t -> !t.isAlive());
		assertThat(vistas).containsExactly(2);
		assertThat(estadoDoAgendador.reservadas(numA)).isZero();
		aposDesligar();
		responderCom("oi Pedro");
		clienteEm("atend-a", numA, CLI2, "oi");
		vencer();
		rodarAgendador();
		assertThat(linhaDe(conversaId(numA, CLI2)).get("motivo_transferencia")).isNotEqualTo("limite_hora");
	}
}
