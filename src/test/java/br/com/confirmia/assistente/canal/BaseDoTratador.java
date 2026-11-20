package br.com.confirmia.assistente.canal;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

/**
 * {@link BaseDeEnvio} com os ganchos da spec 10 trocados por doubles @Primary (D11): o cérebro, o encaminhamento ao
 * serviço e o transcritor gravam o que receberam e podem bloquear, lançar ou responder pelo canal do contexto.
 */
@Import(BaseDoTratador.Duplos.class)
public abstract class BaseDoTratador extends BaseComEvolution {

	@TestConfiguration
	public static class Duplos {

		@Bean
		@Primary
		CerebroDeTeste cerebroDeTeste() {
			return new CerebroDeTeste();
		}

		@Bean
		@Primary
		ServicoDeTeste servicoDeTeste() {
			return new ServicoDeTeste();
		}

		@Bean
		@Primary
		TranscritorDeTeste transcritorDeTeste() {
			return new TranscritorDeTeste();
		}
	}

	@Autowired
	protected CerebroDeTeste cerebro;
	@Autowired
	protected ServicoDeTeste servico;
	@Autowired
	protected TranscritorDeTeste transcritor;

	@BeforeEach
	void zerarDuplos() {
		cerebro.zerar();
		servico.zerar();
		transcritor.zerar();
	}

	@AfterEach
	void soltarDuplos() {
		cerebro.liberarTudo();
	}

	protected void esperarEnvios(int n) {
		esperarAte(() -> envios().size() >= n, 10);
	}

	protected void esperarCerebro(int n) {
		esperarAte(() -> cerebro.chamadas().size() >= n, 10);
	}

	/** O texto de um envio novo à Evolution falsa depois do que já havia (a resposta de um comando, uma recusa, um aviso). */
	protected String respostaA(Msg m) {
		int antes = envios().size();
		postar(m);
		esperarEnvios(antes + 1);
		return envios().get(antes).text();
	}

	/** O CLIENTE (individual autorizada no principal) manda o texto e o bot responde por comando ou recusa. */
	protected String comando(String texto) {
		return respostaA(msg(CLIENTE).texto(texto));
	}
}
