package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.central.CentralFalsa;

/**
 * CA11a.5 (D4): conexão recusada (a porta do loopback está fechada) dá, em escrita e em leitura, o texto de central.py:266
 * ("nada foi enviado"), que NÃO é incerto, e o WARNING só com o nome da exceção. A mensagem da exceção do cliente (que pode trazer
 * a URL e o Bearer) não chega nem ao log nem ao modelo.
 */
@Timeout(300)
class CentralForaDoArTest extends BaseDaCentral {

	static final String NAO_CONECTOU = "Não consegui conectar à Central agora; nada foi enviado. Tente daqui a pouco.";

	@DynamicPropertySource
	static void portaFechada(DynamicPropertyRegistry registro) {
		sobrescreverUrlDaCentral(CentralFalsa.urlFechada());
	}

	private List<String> avisos() {
		return log.linhas().stream().filter(l -> l.startsWith("WARNING Central ")).toList();
	}

	@Test
	void ca11a_5_conexao_recusada_em_escrita_nao_e_incerta_e_diz_que_nada_foi_enviado() {
		Exception e = falha("central_lancar", args("central_lancar"));
		assertThat(ehErroCentral(e)).isTrue();
		assertThat(ehIncerto(e)).as("recusa: nada foi enviado, nao e incerto").isFalse();
		assertThat(e.getMessage()).isEqualTo(NAO_CONECTOU);
		assertThat(avisos()).containsExactly("WARNING Central POST /lancamentos: falha de conexão (ConnectError)");
	}

	@Test
	void ca11a_5_conexao_recusada_em_leitura_tem_o_mesmo_texto() {
		Exception e = falha("central_resumo", entrada());
		assertThat(ehIncerto(e)).isFalse();
		assertThat(e.getMessage()).isEqualTo(NAO_CONECTOU);
		assertThat(avisos()).containsExactly("WARNING Central GET /resumo: falha de conexão (ConnectError)");
	}

	@Test
	void ca11a_5_a_mensagem_da_excecao_nao_chega_ao_log_nem_ao_modelo() {
		falha("central_lancar", args("central_lancar"));
		var res = rodarPelaConversa(DONO, mid("RECUSA"), chamada("central_peso", args("central_peso")));
		assertThat(conteudo(res.getFirst())).isEqualTo("Erro: " + NAO_CONECTOU);
		String tudo = log.tudo().toLowerCase();
		assertThat(tudo).doesNotContain("refused").doesNotContain("recusad").doesNotContain("127.0.0.1").doesNotContain("bearer")
				.doesNotContain("connect to");
		for (var p : claude.pedidos()) {
			assertThat(p.texto().toLowerCase()).doesNotContain("refused").doesNotContain("127.0.0.1:");
		}
	}

	static List<String> nomes() {
		return NOMES;
	}

	// port: test_falha_vira_is_error_sem_derrubar[recusada]
	// port: test_qa_spec47.py::test_ca47_6_conexao_recusada_diz_que_nada_foi_enviado (spec 11c: as 37)
	@ParameterizedTest
	@MethodSource("nomes")
	void ca11a_5_cada_ferramenta_com_a_central_recusando_vira_is_error_e_o_laco_termina(String nome) {
		var res = rodarPelaConversa(DONO, mid("RECUSA16"), chamada(nome, args(nome)));
		assertThat(ultimaResposta()).isEqualTo("pronto");
		assertThat(res).hasSize(1);
		assertThat(ehErro(res.getFirst())).isTrue();
		assertThat(conteudo(res.getFirst())).isEqualTo("Erro: " + NAO_CONECTOU);
	}
}
