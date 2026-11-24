package br.com.confirmia.assistente.base.rede;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.base.rede.RedeSegura.Motivo;
import br.com.confirmia.assistente.base.teste.ResolvedorPorTabela;

/**
 * Revisão de segurança da spec 05: o endereço conferido e o que o cliente HTTP conecta têm de ser o mesmo. Userinfo com
 * '@' extra e barra invertida fazem o parser do Python e o do Java verem hosts diferentes (SSRF por diferença de parser).
 */
class RedeSeguraPedidoTest {

	private final ResolvedorPorTabela dns = new ResolvedorPorTabela();
	private final RedeSegura rede = new RedeSegura(dns);

	@ParameterizedTest
	@ValueSource(strings = {"http://93.184.216.34@127.0.0.1/", "http://93.184.216.34:80@127.0.0.1/hook",
			"http://u:p@127.0.0.1/", "http://93.184.216.34\\@127.0.0.1/", "http://93.184.216.34@@127.0.0.1/", "http://a@93.184.216.34@127.0.0.1/"})
	void userinfo_com_ip_interno_depois_do_arroba_nunca_passa(String url) {
		assertThat(rede.conferirPedido(url, false)).as(url).isPresent();
	}

	@ParameterizedTest
	@ValueSource(strings = {"http://127.0.0.1\\@93.184.216.34/",
			"http://127.0.0.1:80\\@93.184.216.34/x", "http://evil.exemplo.test\\.93.184.216.34/"})
	void barra_invertida_nunca_deixa_o_pedido_sair_para_host_diferente_do_conferido(String url) {
		assertThat(rede.conferirPedido(url, false)).as(url).contains(Motivo.URL_INVALIDA);
	}

	@Test
	void url_normal_publica_continua_passando_e_com_liberacao_nada_muda() {
		assertThat(rede.conferirPedido("https://93.184.216.34:8443/hook?x=1", false)).isEmpty();
		assertThat(rede.conferirPedido("http://93.184.216.34/hook", false)).isEmpty();
		assertThat(rede.conferirPedido("http://127.0.0.1\\@93.184.216.34/", true)).isEmpty();
		assertThat(rede.conferirPedido("http://127.0.0.1/hook", false)).contains(Motivo.REDE_INTERNA);
	}
}
