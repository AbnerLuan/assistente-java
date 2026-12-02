package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.EnviosDaAgenda;
import br.com.confirmia.assistente.atendimento.NumerosDoAgendador;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;

/**
 * CAG5.1 (a confirmação sai no máximo uma vez por compromisso e início): com a confirmação enviada o compromisso não recebe outra, mesmo com mais voltas; a reserva que o processo deixou
 * para trás vira {@code incerta} na subida e nunca é reenviada; e dois laços ao mesmo tempo (duas instâncias) mandam uma só.
 */
class ConfirmacaoUmaVezTest extends BaseDaConfirmacao {

	@Autowired
	PercursoDosClientes percurso;
	@Autowired
	br.com.confirmia.assistente.agenda.PortaoDaAgenda portao;
	@Autowired
	ConsultasDaAgenda consultas;
	@Autowired
	EnviosDaAgenda envios;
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

	@Test
	void cag5_1_a_confirmacao_sai_uma_vez_e_grava_a_mensagem_o_envio_e_o_evento() {
		long conversa = conversaDe(CLI, "Ana");
		long c = compromisso("Ana Souza", null, conversa, sexta(10, 0), "marcado");

		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).hasSize(1);
		assertThat(enviadasAo(CLI).getFirst()).startsWith("Oi, Ana! Confirmando seu horário de Corte amanhã, sexta, 16/10, às 10:00.")
				.endsWith("Pode confirmar respondendo *sim*? Se precisar mudar, é só falar aqui.");
		assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("enviada");
		assertThat(eventosDoSistema(c, "confirmacao_pedida")).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM mensagem WHERE conversa_id = ? AND papel = 'atendente'").param(conversa).query(Long.class).single())
				.isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM mensagem_enviada").query(Long.class).single()).as("o canal gravou a mensagem_enviada")
				.isGreaterThanOrEqualTo(1);

		// mais voltas, com o espaçamento já vencido: nada novo
		assertThat(passarEVoltar(200)).isZero();
		assertThat(passarEVoltar(200)).isZero();
		assertThat(enviadasAo(CLI)).hasSize(1);
		assertThat(linhasDeEnvio(c, "confirmacao")).hasSize(1);
		assertThat(eventosDoSistema(c, "confirmacao_pedida")).isEqualTo(1);
	}

	@Test
	void cag5_1_a_reserva_que_a_queda_deixou_vira_incerta_na_subida_e_nunca_e_reenviada() {
		long conversa = conversaDe(CLI, "Ana");
		long c = compromisso("Ana", null, conversa, sexta(10, 0), "marcado");
		// o processo caiu entre a reserva e o POST: a linha ficou "reservada"
		semearAg("INSERT INTO agenda_envio (numero_id, compromisso_id, tipo, referencia_inicio, reservada_em, estado) VALUES (" + numA + ", " + c
				+ ", 'confirmacao', '"
				+ sexta(10, 0) + "', '" + relogio.instant() + "', 'reservada')");

		assertThat(laco.recuperarNaSubida()).isEqualTo(1);
		assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("incerta");
		assertThat(passarEVoltar(300)).isZero();
		assertThat(enviadasAo(CLI)).as("a incerta nunca é reenviada").isEmpty();
		assertThat(linhasDeEnvio(c, "confirmacao")).hasSize(1);
	}

	@Test
	void cag5_1_a_reserva_reservada_velha_vira_incerta_na_propria_volta() {
		long conversa = conversaDe(CLI, "Ana");
		long c = compromisso("Ana", null, conversa, sexta(10, 0), "marcado");
		semearAg("INSERT INTO agenda_envio (numero_id, compromisso_id, tipo, referencia_inicio, reservada_em, estado) VALUES (" + numA + ", " + c
				+ ", 'confirmacao', '"
				+ sexta(10, 0) + "', '" + relogio.instant().minus(Duration.ofMinutes(10)) + "', 'reservada')");
		assertThat(laco.voltarEmCadaCliente()).isZero();
		assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("incerta");
		assertThat(enviadasAo(CLI)).isEmpty();
	}

	@Test
	void cag5_1_dois_lacos_ao_mesmo_tempo_mandam_uma_confirmacao_so() throws Exception {
		long conversa = conversaDe(CLI3, "Carlos");
		long c = compromisso("Carlos", null, conversa, sexta(11, 0), "marcado");
		var outro = new LacoDaConfirmacao(percurso, portao, consultas, envios, freios, envioDoCompromisso, avisos, conversas, numeros, relogio, tarefas);
		var largada = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(2);
		try {
			Future<Integer> a = pool.submit(() -> {
				largada.await();
				return laco.voltarEmCadaCliente();
			});
			Future<Integer> b = pool.submit(() -> {
				largada.await();
				return outro.voltarEmCadaCliente();
			});
			largada.countDown();
			int total = a.get(60, TimeUnit.SECONDS) + b.get(60, TimeUnit.SECONDS);
			assertThat(total).as("um dos laços enviou, o outro perdeu a reserva").isEqualTo(1);
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(enviadasAo(CLI3)).hasSize(1);
		assertThat(linhasDeEnvio(c, "confirmacao")).hasSize(1);
		assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("enviada");
		assertThat(eventosDoSistema(c, "confirmacao_pedida")).isEqualTo(1);
	}
}
