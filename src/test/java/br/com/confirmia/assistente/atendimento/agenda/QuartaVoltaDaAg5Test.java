package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.EnviosDaAgenda;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.atendimento.NumerosDoAgendador;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;

/**
 * Quarta volta da AG5: A1 e A2 (o pulo no fechamento da janela é sempre feito e o aviso à equipe é à parte, tentado até sair, sem corrida entre laços) e A3 (número parado durante a janela é
 * temporário; no fechamento os pendentes dele viram {@code pulada} com {@code numero_parado} e entram no aviso). A Evolution é a falsa do loopback.
 */
class QuartaVoltaDaAg5Test extends BaseDaConfirmacao {

	@Autowired
	PercursoDosClientes percurso;
	@Autowired
	PortaoDaAgenda portao;
	@Autowired
	ConsultasDaAgenda consultas;
	@Autowired
	EnviosDaAgenda enviosDaAgenda;
	@Autowired
	FreiosDaAgenda freios;
	@Autowired
	EnvioDoCompromisso envioDoCompromisso;
	@Autowired
	AvisosDoDia avisos;
	@Autowired
	ConversaParaOEnvio conversas;
	@Autowired
	NumerosDoAgendador numeros;
	@Autowired
	PropriedadesDasTarefasDoAtendimento tarefas;

	private LacoDaConfirmacao novoLaco() {
		return new LacoDaConfirmacao(percurso, portao, consultas, enviosDaAgenda, freios, envioDoCompromisso, avisos, conversas, numeros, relogio, tarefas);
	}

	private long avisosReservados() {
		return jdbc.sql("SELECT count(*) FROM agenda_aviso_do_dia WHERE tipo = 'teto'").query(Long.class).single();
	}

	private void emParalelo(int n) throws Exception {
		var largada = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(n);
		try {
			var futuros = new ArrayList<java.util.concurrent.Future<Integer>>();
			for (int i = 0; i < n; i++) {
				var laco = novoLaco();
				Callable<Integer> tarefa = () -> {
					largada.await();
					return laco.voltarEmCadaCliente();
				};
				futuros.add(pool.submit(tarefa));
			}
			largada.countDown();
			for (var f : futuros) {
				f.get(90, TimeUnit.SECONDS);
			}
		}
		finally {
			pool.shutdownNow();
		}
	}

	// --- A1: dois laços, um falha o POST do aviso: todos pulados e exatamente um aviso enviado depois ---

	@Test
	void a1_dois_lacos_no_fechamento_um_aviso_falha_todos_pulados_e_um_aviso_so_sai_depois() throws Exception {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		var ids = new ArrayList<Long>();
		for (int i = 0; i < 5; i++) {
			ids.add(compromisso("Pessoa " + i, null, conversaDe("554299999" + String.format("%04d", i) + SUFIXO, "P" + i), sexta(9 + i, 0), "marcado"));
		}
		relogio.definir(LocalDateTime.of(2026, 10, 15, 20, 0, 0));
		evo.roteiroDoSendText("400");
		emParalelo(2);
		for (long id : ids) {
			assertThat(estadoDoEnvio(id, "confirmacao")).as("o pulo não depende do aviso").isEqualTo("pulada");
			assertThat(motivoDoEnvio(id, "confirmacao")).isEqualTo("janela");
		}
		laco.voltarEmCadaCliente();
		laco.voltarEmCadaCliente();
		assertThat(enviadasAo(GRUPO_INTERNO)).as("uma tentativa recusada e uma que saiu; nunca mais que isso").hasSize(2);
		assertThat(enviadasAo(GRUPO_INTERNO).getLast()).contains("janela de envio fechou").contains("Pessoa 0").contains("Pessoa 4");
		assertThat(avisosReservados()).isEqualTo(1);
	}

	// --- A2: o aviso falha até a meia-noite e sai na manhã seguinte, antes do primeiro compromisso ---

	@Test
	void a2_aviso_que_falha_a_noite_toda_sai_de_manha_e_os_compromissos_ja_estavam_pulados() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		relogio.definir(LocalDateTime.of(2026, 10, 15, 20, 0, 0));
		evo.roteiroDoSendText("400", "400", "400");
		laco.voltarEmCadaCliente();
		assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("pulada");
		relogio.definir(LocalDateTime.of(2026, 10, 15, 23, 59, 0));
		laco.voltarEmCadaCliente();
		relogio.definir(LocalDateTime.of(2026, 10, 16, 8, 0, 0));
		laco.voltarEmCadaCliente();
		assertThat(avisosReservados()).as("três tentativas recusadas, nada gasto").isZero();
		relogio.definir(LocalDateTime.of(2026, 10, 16, 9, 0, 0));
		laco.voltarEmCadaCliente();
		assertThat(avisosReservados()).isEqualTo(1);
		assertThat(enviadasAo(GRUPO_INTERNO).getLast()).contains("Ana");
	}

	@Test
	void a2_depois_do_inicio_do_primeiro_compromisso_o_aviso_nao_e_mais_tentado() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		relogio.definir(LocalDateTime.of(2026, 10, 15, 20, 0, 0));
		evo.roteiroDoSendText("400");
		laco.voltarEmCadaCliente();
		assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("pulada");
		relogio.definir(LocalDateTime.of(2026, 10, 16, 10, 30, 0));
		laco.voltarEmCadaCliente();
		assertThat(avisosReservados()).isZero();
		assertThat(enviadasAo(GRUPO_INTERNO)).as("só a tentativa recusada da véspera").hasSize(1);
	}

	// --- A3: número parado durante a janela é temporário; no fechamento vira pulada numero_parado e entra no aviso ---

	@Test
	void a3_numero_parado_na_janela_nada_grava_e_no_fechamento_vira_numero_parado_e_o_aviso_sai_quando_religar() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		semearAg("UPDATE numero SET status = 'desconectado' WHERE id = " + numA);
		assertThat(laco.voltarEmCadaCliente()).isZero();
		assertThat(linhasDeEnvio(c, "confirmacao")).as("durante a janela nada é gravado").isEmpty();
		relogio.definir(LocalDateTime.of(2026, 10, 15, 20, 0, 0));
		laco.voltarEmCadaCliente();
		assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("pulada");
		assertThat(motivoDoEnvio(c, "confirmacao")).isEqualTo("numero_parado");
		assertThat(enviadasAo(GRUPO_INTERNO)).as("o número está fora do ar: o aviso espera").isEmpty();
		semearAg("UPDATE numero SET status = 'conectado' WHERE id = " + numA);
		relogio.definir(LocalDateTime.of(2026, 10, 16, 8, 0, 0));
		laco.voltarEmCadaCliente();
		var aviso = enviadasAo(GRUPO_INTERNO);
		assertThat(aviso).hasSize(1);
		assertThat(aviso.getFirst()).contains("Ana").contains("número fora do ar");
		assertThat(enviadasAo(CLI)).as("a confirmação do dia anterior nunca sai").isEmpty();
	}

	@Test
	void a3_numero_parado_que_religa_antes_do_fechamento_ainda_envia() {
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		semearAg("UPDATE numero SET status = 'desconectado' WHERE id = " + numA);
		laco.voltarEmCadaCliente();
		semearAg("UPDATE numero SET status = 'conectado' WHERE id = " + numA);
		assertThat(passarEVoltar(200)).isEqualTo(1);
		assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("enviada");
	}
}
