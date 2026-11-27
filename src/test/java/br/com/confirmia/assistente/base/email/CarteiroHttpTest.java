package br.com.confirmia.assistente.base.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** Spec C, C2, D17, CAC.15: o adaptador do Resend contra um servidor falso no loopback (5xx, demora acima do prazo, conexão recusada, 4xx, cabeçalhos e corpo). Nenhuma rede real. */
@ExtendWith(OutputCaptureExtension.class)
class CarteiroHttpTest {

	private static final String CHAVE_SECRETA = "re_chave-sintetica-do-teste-0001";

	private static CarteiroResend carteiro(String url, Duration prazo) {
		return new CarteiroResend(url + "/", CHAVE_SECRETA, "Deu Retorno <nao-responda@deuretorno.com.br>", "suporte@deuretorno.com.br", prazo);
	}

	private static Email email() {
		return new Email("destinatario-sintetico@exemplo.test", "Assunto", "<p>oi</p>", "oi", "verificacao:42");
	}

	@Test
	void um_2xx_e_enviado_com_bearer_idempotency_key_e_corpo_do_resend(CapturedOutput saida) throws IOException {
		try (var falso = new ResendFalso()) {
			carteiro(falso.url(), Duration.ofSeconds(2)).enviar(email());
			assertThat(falso.pedidos()).hasSize(1);
			var pedido = falso.pedidos().getFirst();
			assertThat(pedido.caminho()).isEqualTo("/emails");
			assertThat(pedido.autorizacao()).isEqualTo("Bearer " + CHAVE_SECRETA);
			assertThat(pedido.chave()).isEqualTo("verificacao:42");
			assertThat(pedido.corpo()).contains("\"from\":\"Deu Retorno <nao-responda@deuretorno.com.br>\"", "\"to\":[\"destinatario-sintetico@exemplo.test\"]",
					"\"subject\":\"Assunto\"", "\"html\":", "\"text\":\"oi\"", "\"reply_to\":\"suporte@deuretorno.com.br\"");
			// o id do provedor vai para o log; o destinatário e a chave, nunca
			assertThat(saida.getAll()).contains("id-falso-1").doesNotContain("destinatario-sintetico").doesNotContain(CHAVE_SECRETA);
		}
	}

	@Test
	void a_mesma_chave_repetida_nao_cria_segundo_email() throws IOException {
		try (var falso = new ResendFalso()) {
			var carteiro = carteiro(falso.url(), Duration.ofSeconds(2));
			carteiro.enviar(email());
			carteiro.enviar(email());
			assertThat(falso.pedidos()).hasSize(2);
			assertThat(falso.emailsCriados()).isEqualTo(1);
		}
	}

	@Test
	void erro_5xx_e_429_sao_falha_temporaria_e_4xx_e_permanente_sem_o_corpo_no_log(CapturedOutput saida) throws IOException {
		try (var falso = new ResendFalso()) {
			var carteiro = carteiro(falso.url(), Duration.ofSeconds(2));
			for (int codigo : new int[]{500, 503, 429}) {
				falso.status = codigo;
				assertThatThrownBy(() -> carteiro.enviar(email())).isInstanceOfSatisfying(FalhaNoEnvio.class, f -> assertThat(f.temporaria()).isTrue());
			}
			falso.status = 422;
			assertThatThrownBy(() -> carteiro.enviar(email())).isInstanceOfSatisfying(FalhaNoEnvio.class, f -> {
				assertThat(f.temporaria()).isFalse();
				assertThat(f.getMessage()).doesNotContain("destinatario-sintetico").doesNotContain(CHAVE_SECRETA);
			});
			assertThat(saida.getAll()).contains("validation_error").doesNotContain("mensagem-que-nao-vai-para-o-log").doesNotContain("destinatario-sintetico");
		}
	}

	@Test
	void demora_acima_do_prazo_e_conexao_recusada_sao_falha_temporaria() throws IOException {
		try (var falso = new ResendFalso()) {
			falso.atraso = 1500;
			var devagar = carteiro(falso.url(), Duration.ofMillis(300));
			long inicio = System.nanoTime();
			assertThatThrownBy(() -> devagar.enviar(email())).isInstanceOfSatisfying(FalhaNoEnvio.class, f -> assertThat(f.temporaria()).isTrue());
			assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofMillis(1400));
		}
		// a porta que acabou de fechar recusa a conexão
		String urlFechada;
		try (var falso = new ResendFalso()) {
			urlFechada = falso.url();
		}
		var recusada = carteiro(urlFechada, Duration.ofSeconds(1));
		assertThatThrownBy(() -> recusada.enviar(email())).isInstanceOfSatisfying(FalhaNoEnvio.class, f -> assertThat(f.temporaria()).isTrue());
	}

	@Test
	void o_carteiro_desligado_nao_envia() {
		var desligado = new CarteiroDesligado();
		assertThat(desligado.ligado()).isFalse();
		assertThatThrownBy(() -> desligado.enviar(email())).isInstanceOf(FalhaNoEnvio.class);
	}
}
