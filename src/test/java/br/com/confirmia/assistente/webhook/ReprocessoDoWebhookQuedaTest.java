package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;

/**
 * QA da F3c, CAF3.28: a queda do processo. O executor do webhook recusa tudo (o que o desligamento com a fila fechada faz): o evento já está na caixa
 * ({@code recebido}), a resposta é 200 e nada é tratado. "A aplicação sobe de novo": o executor volta a aceitar e uma volta do reprocesso trata o que
 * ficou, de A e de B, cada um no seu cliente.
 */
@ExtendWith(OutputCaptureExtension.class)
@Timeout(120)
class ReprocessoDoWebhookQuedaTest extends BaseDaCaixa {

	@MockitoBean(name = "threadsDoWebhook")
	ExecutorService executor;

	@BeforeEach
	void executorRecusando() {
		reset(executor);
		doThrow(new RejectedExecutionException("desligando")).when(executor).execute(any());
	}

	private void executorVoltou() {
		reset(executor);
		doAnswer(chamada -> {
			Runnable tarefa = ContextoDoCliente.propagar(chamada.getArgument(0, Runnable.class));
			Thread.ofVirtual().start(tarefa);
			return null;
		}).when(executor).execute(any());
	}

	@Test
	void caf3_28_o_que_chegou_com_a_fila_fechada_fica_recebido_na_caixa_e_a_subida_trata_de_a_e_de_b(CapturedOutput saida) {
		semearB();
		prepararEntrega(JID);
		chegou(principal(), payload(JID, "K28-QUEDA-A", TEXTO_SECRETO));
		chegou(inst("b"), payload(JID, "K28-QUEDA-B", TEXTO_SECRETO));
		assentar();
		assertThat(destino().recebidas).as("a fila recusou").isEmpty();
		assertThat(estadoDe("K28-QUEDA-A")).isEqualTo("recebido");
		assertThat(contarEmTodos(
				"SELECT count(*) FROM webhook_evento WHERE wa_msg_id = 'K28-QUEDA-B' AND tenant_id = 2 AND estado = 'recebido' AND corpo IS NOT NULL"))
				.isEqualTo(1);
		assertThat(saida.getAll()).contains("ERROR").doesNotContain(TEXTO_SECRETO);
		// a subida: antes do prazo o ciclo espera (o outro processo pode ainda estar tratando); depois, trata
		executorVoltou();
		assertThat(ciclo()).isZero();
		vencer();
		assertThat(ciclo()).isEqualTo(2);
		assertThat(esperarEntregas("K28-QUEDA-A", 1)).isTrue();
		assertThat(esperarEntregas("K28-QUEDA-B", 1)).isTrue();
		assertThat(destino().recebidas.stream().filter(m -> "K28-QUEDA-B".equals(m.waMsgId())).findFirst().get().numeroId()).isEqualTo(NUMERO_DE_B);
		assertThat(esperarEstado("K28-QUEDA-A", "tratado")).isTrue();
		assertThat(aguardar(() -> contarEmTodos("SELECT count(*) FROM webhook_evento WHERE wa_msg_id = 'K28-QUEDA-B' AND tenant_id = 2 AND estado = 'tratado' "
				+ "AND corpo IS NULL") == 1, 30_000)).isTrue();
	}

	@Test
	void caf3_28_o_executor_recusando_no_reprocesso_deixa_o_evento_recebido_e_a_volta_seguinte_o_toma_de_novo(CapturedOutput saida) {
		prepararEntrega(JID);
		semearRecebido(numeroId, "K28-RECUSA", 1, antes(60), corpoDe(JID, "K28-RECUSA", TEXTO_SECRETO));
		assertThat(ciclo()).as("tomou e não conseguiu enfileirar").isZero();
		assertThat(estadoDe("K28-RECUSA")).isEqualTo("recebido");
		assertThat(tentativasDe("K28-RECUSA")).isEqualTo(2);
		assertThat(saida.getAll()).contains("Falha ao reprocessar o evento K28-RECUSA").doesNotContain(TEXTO_SECRETO);
		executorVoltou();
		vencer();
		assertThat(ciclo()).isEqualTo(1);
		assertThat(esperarEntregas("K28-RECUSA", 1)).isTrue();
		assertThat(esperarEstado("K28-RECUSA", "tratado")).isTrue();
	}

	@Test
	void caf3_28_a_fila_recusando_tres_voltas_seguidas_esgota_as_tentativas_sem_tratar() {
		prepararEntrega(JID);
		semearRecebido(numeroId, "K28-RECUSA-3", 1, antes(60), corpoDe(JID, "K28-RECUSA-3", "oi"));
		for (int volta = 0; volta < 4; volta++) {
			ciclo();
			vencer();
		}
		assertThat(estadoDe("K28-RECUSA-3")).as("evento venenoso do ponto de vista da fila: não roda para sempre").isEqualTo("falhou");
		assertThat(destino().recebidas).isEmpty();
	}
}
