package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/**
 * CAF2.21 (spec F2, F2b, D10), a parte do gateway: a chave de retorno é uma por instalação, então o retorno com a chave da instalação liga o
 * cliente da instalação (o tratamento roda nele, sem {@code SemClienteNoContexto}) e com outra chave dá o 401 de hoje. O pedido chega a uma thread
 * sem cliente: é a rota que resolve o próprio cliente (a rota não tem sessão do painel).
 */
class GatewayEntreClientesTest extends BaseDoGateway {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		gateway(registro);
	}

	private MvcResult retornar(String authorization, String corpo) {
		return ForaDoContexto.chamar(() -> {
			var req = MockMvcRequestBuilders.post("/gateway/retorno").contentType(MediaType.APPLICATION_JSON).content(corpo);
			if (authorization != null) {
				req.header("Authorization", authorization);
			}
			return mvc.perform(req).andReturn();
		});
	}

	@Test
	void caf2_21_a_chave_da_instalacao_liga_o_cliente_da_instalacao_e_o_tratamento_roda_nele() {
		var r = retornar("Bearer " + GatewayFalso.RETORNO_TOKEN, GatewayFalso.corpoDoRetorno("pedido-sem-espera"));
		assertThat(r.getResponse().getStatus()).isEqualTo(200);
		assertThat(texto(r)).isEqualTo("{\"ok\":true}");
		// o retorno foi tratado até o fim (a fila de descartes é onde ele cai); falha de contexto só apareceria no log, e a resposta seria 200 do mesmo jeito
		assertThat(esperas.descartes().stream().map(d -> d.get("codigo")).toList()).containsExactly("pedido_desconhecido");
		assertThat(log.tudo()).doesNotContain("falha ao tratar").doesNotContain("SemClienteNoContexto");
	}

	@Test
	void caf2_21_outra_chave_ou_a_sessao_do_painel_da_o_401_de_hoje_e_nao_trata_nada() {
		for (String authorization : List.of("Bearer " + GatewayFalso.RETORNO_TOKEN + "x", "Bearer chave-de-outra-instalacao", "Bearer " + tokenDoDono(),
				"Bearer " + tokenDoUsuario(criarUsuario("gw-usuario", java.util.Map.of("logs", "ver"))), "Bearer ")) {
			var r = retornar(authorization, GatewayFalso.corpoDoRetorno("pedido-x"));
			assertThat(r.getResponse().getStatus()).as(authorization).isEqualTo(401);
			assertThat(texto(r)).isEqualTo("{\"ok\":false}");
		}
		assertThat(esperas.descartes()).isEmpty();
		assertThat(log.tudo()).doesNotContain("SemClienteNoContexto");
	}
}
