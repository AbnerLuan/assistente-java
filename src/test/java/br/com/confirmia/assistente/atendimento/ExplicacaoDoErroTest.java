package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;

/** CA13.30: cada código de erro do endpoint e do gateway dá o texto do Python, sem o valor da credencial. */
class ExplicacaoDoErroTest {

	private static final String SEGREDO = "SEGREDO-UNITARIO-13B";

	private static ConfigDaEmpresa config() {
		return new ConfigDaEmpresa("sincrono", "http://127.0.0.1:1/x", "X-Chave", SEGREDO, 10, "", "", "", new byte[0], "", "", "");
	}

	private final ExplicacaoDoErro explicacao = new ExplicacaoDoErro(config(), PrazosDaEmpresa.PADRAO);

	private static Resultado com(String erro, Integer http) {
		var r = Resultado.comErro(erro);
		return http == null ? r : r.comHttp(http);
	}

	// port: test_spec17_integracao.py::test_v1_explicar_cada_codigo_inteiro_e_sem_credencial / test_v1_explicar_sem_erro_e_none
	@Test
	void ca13_30_o_endpoint_explica_cada_codigo_e_nunca_traz_o_valor_da_credencial() {
		assertThat(explicacao.doEndpoint(com("conexao", null), Duration.ofSeconds(30)))
			.isEqualTo("não foi possível conectar ao endpoint (conexão recusada, endereço que não responde ou certificado inválido)");
		assertThat(explicacao.doEndpoint(com("timeout", null), Duration.ofSeconds(30))).isEqualTo("o endpoint não respondeu em 30 segundos");
		assertThat(explicacao.doEndpoint(com("http_4xx", 401), Duration.ofSeconds(30)))
			.isEqualTo("o endpoint respondeu HTTP 401: a credencial foi recusada; confira o valor do cabeçalho X-Chave no servidor");
		assertThat(explicacao.doEndpoint(com("http_4xx", 403), Duration.ofSeconds(30))).contains("X-Chave").doesNotContain(SEGREDO);
		assertThat(explicacao.doEndpoint(com("http_4xx", 422), Duration.ofSeconds(30))).isEqualTo("o endpoint respondeu HTTP 422: recusou o pedido");
		assertThat(explicacao.doEndpoint(com("http_5xx", 502), Duration.ofSeconds(30))).isEqualTo("o endpoint respondeu HTTP 502: erro no servidor da empresa");
		assertThat(explicacao.doEndpoint(com("http_inesperado", 301), Duration.ofSeconds(30)))
			.isEqualTo("o endpoint respondeu HTTP 301; o contrato espera 200 (redirecionamento não é seguido)");
		assertThat(explicacao.doEndpoint(com("resposta_grande", 200), Duration.ofSeconds(30))).isEqualTo("a resposta passou de 256 KB");
		assertThat(explicacao.doEndpoint(com("interno", null), Duration.ofSeconds(30))).isEqualTo("falha inesperada ao chamar o endpoint");
		assertThat(explicacao.doEndpoint(com(null, null), Duration.ofSeconds(30))).isNull();
	}

	@Test
	void ca13_30_os_tres_de_contrato_devolvem_o_detalhe_da_12b_ou_o_texto_padrao() {
		for (String codigo : List.of("json_invalido", "pedido_id_diferente", "fora_do_contrato")) {
			assertThat(explicacao.doEndpoint(com(codigo, 200), Duration.ofSeconds(30))).isEqualTo("a resposta está fora do contrato");
		}
		var comDetalhe = ContratoDaResposta.validar("isto nao e json".getBytes(), "pid");
		assertThat(comDetalhe.erro()).isEqualTo("json_invalido");
		assertThat(explicacao.doEndpoint(comDetalhe, Duration.ofSeconds(30))).isEqualTo(comDetalhe.detalhe());
	}

	@Test
	void ca13_30_o_prazo_sai_como_o_g_do_python() {
		assertThat(ExplicacaoDoErro.g(Duration.ofSeconds(30))).isEqualTo("30");
		assertThat(ExplicacaoDoErro.g(Duration.ofMillis(500))).isEqualTo("0.5");
		assertThat(ExplicacaoDoErro.g(Duration.ofMillis(2500))).isEqualTo("2.5");
	}

	// port: test_spec28_gateway.py::test_ca28_21_testar_login_recusado (textos de gateway.explicar)
	@Test
	void ca13_31_o_gateway_explica_cada_codigo() {
		var e = explicacao;
		var trinta = Duration.ofSeconds(30);
		assertThat(e.doGateway("auth_4xx", 401, trinta)).isEqualTo("o login no gateway foi recusado (HTTP 401): confira o client id e o client secret no servidor");
		assertThat(e.doGateway("auth_5xx", 502, trinta)).isEqualTo("o login no gateway respondeu HTTP 502: erro no servidor da empresa");
		assertThat(e.doGateway("auth_timeout", null, trinta)).isEqualTo("o login no gateway não respondeu em 15 segundos");
		assertThat(e.doGateway("auth_fora_do_contrato", 200, trinta)).isEqualTo("a resposta do login está fora do contrato (token ou segundosParaExpiracao)");
		assertThat(e.doGateway("auth_conexao", null, trinta)).startsWith("não foi possível conectar ao gateway para o login");
		assertThat(e.doGateway("conexao", null, trinta)).startsWith("não foi possível conectar ao gateway (");
		assertThat(e.doGateway("timeout", null, trinta)).isEqualTo("o gateway não respondeu em 30 segundos");
		assertThat(e.doGateway("http_4xx", 404, trinta)).isEqualTo("o gateway respondeu HTTP 404: recusou o pedido");
		assertThat(e.doGateway("http_5xx", 500, trinta)).isEqualTo("o gateway respondeu HTTP 500: erro no servidor da empresa");
		assertThat(e.doGateway("http_inesperado", 302, trinta)).isEqualTo("o gateway respondeu HTTP 302; o contrato espera 200 (redirecionamento não é seguido)");
		assertThat(e.doGateway("resposta_grande", 200, trinta)).isEqualTo("a resposta passou de 256 KB");
		assertThat(e.doGateway("cifra_invalida", 200, trinta)).isEqualTo("o recibo não decifra com a chave AES configurada");
		assertThat(e.doGateway("recibo_invalido", 200, trinta)).isEqualTo("o recibo está fora do contrato (status, mensagemId ou idPedido)");
		assertThat(e.doGateway("qualquer", null, trinta)).isEqualTo("falha inesperada ao chamar o gateway");
		assertThat(e.doGateway(null, null, trinta)).isNull();
	}
}
