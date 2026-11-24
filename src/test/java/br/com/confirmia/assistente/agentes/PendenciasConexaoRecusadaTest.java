package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.central.CentralFalsa;

/**
 * CA11b.5 (segue o CA11a.5): conexao recusada (a porta do loopback esta fechada) nas cinco ferramentas novas: ErroCentral que NAO e
 * incerto, com o texto de central.py:266 ("nada foi enviado"), e o WARNING so com o nome da excecao.
 */
@Timeout(300)
class PendenciasConexaoRecusadaTest extends BaseDaRotina {

	static final String NAO_CONECTOU = "Não consegui conectar à Central agora; nada foi enviado. Tente daqui a pouco.";

	@DynamicPropertySource
	static void portaFechada(DynamicPropertyRegistry registro) {
		sobrescreverUrlDaCentral(CentralFalsa.urlFechada());
	}

	// port: test_conexao_recusada_nada_foi_enviado
	@ParameterizedTest
	@MethodSource("br.com.confirmia.assistente.agentes.PendenciasCentralTest#novas")
	void ca11b_5_conexao_recusada_nao_e_incerta_e_diz_que_nada_foi_enviado(String nome) {
		Exception e = falha(nome, PendenciasCentralTest.argsDe(nome));
		assertThat(ehErroCentral(e)).isTrue();
		assertThat(ehIncerto(e)).isFalse();
		assertThat(e.getMessage()).isEqualTo(NAO_CONECTOU);
		assertThat(log.linhas().stream().filter(l -> l.startsWith("WARNING Central ")).toList()).hasSize(1)
				.allMatch(l -> l.endsWith("falha de conexão (ConnectError)"));
		assertThat(log.tudo().toLowerCase()).doesNotContain("refused").doesNotContain("127.0.0.1").doesNotContain("bearer");
	}
}
