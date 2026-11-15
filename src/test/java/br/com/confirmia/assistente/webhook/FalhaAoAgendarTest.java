package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;

/**
 * CA03.2 / garantia 4: se o executor do webhook rejeita a tarefa (ex.: depois de um shutdownNow) ou a submissão lança
 * qualquer RuntimeException, o pedido autenticado responde 200 {"ok": true}, nunca 500, e o erro é logado sem o token.
 */
@ExtendWith(OutputCaptureExtension.class)
class FalhaAoAgendarTest extends BaseDoReceptor {

	@MockitoBean(name = "threadsDoWebhook")
	ExecutorService executor;

	@BeforeEach
	void zerarExecutor() {
		reset(executor);
	}

	private void conferir(MvcResult r, CapturedOutput saida) {
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).toString()).isEqualTo("{\"ok\":true}");
		assertThat(saida.getAll()).containsIgnoringCase("ERROR");
		assertThat(saida.getAll()).doesNotContain(token(principal()));
		assertThat(tratador.recebidas).isEmpty();
	}

	@Test
	void ca03_2_executor_rejeita_a_tarefa_da_200_ok_e_loga_erro_sem_token(CapturedOutput saida) {
		doThrow(new RejectedExecutionException("executor encerrado")).when(executor).execute(any());
		prepararEntrega(JID);
		conferir(postarMensagem(principal(), payload(JID, "REJ1", "oi")), saida);
	}

	@Test
	void ca03_2_submissao_lanca_runtime_exception_da_200_ok_e_loga_erro_sem_token(CapturedOutput saida) {
		doThrow(new IllegalStateException("falha qualquer")).when(executor).execute(any());
		prepararEntrega(JID);
		conferir(postarMensagem(principal(), payload(JID, "REJ2", "oi")), saida);
	}

	@Test
	void ca03_2_executor_rejeita_e_o_pedido_seguinte_continua_respondendo_200() {
		doThrow(new RejectedExecutionException("executor encerrado")).when(executor).execute(any());
		for (int i = 0; i < 3; i++) {
			MvcResult r = postarMensagem(principal(), payload(JID, "REJ3-" + i, "oi"));
			assertThat(status(r)).isEqualTo(200);
			assertThat(corpo(r).toString()).isEqualTo("{\"ok\":true}");
		}
	}

	@Test
	void ca03_1_com_executor_rejeitando_o_token_errado_continua_401() {
		doThrow(new RejectedExecutionException("executor encerrado")).when(executor).execute(any());
		MvcResult r = postar("/webhook/evolution/" + principal() + "/errado", json(payload(JID, "REJ4", "oi")));
		assertThat(status(r)).isEqualTo(401);
		assertThat(corpo(r).toString()).isEqualTo("{\"ok\":false}");
	}
}
