package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * CA13.22 (síncrono) e CA13.6/CA13.20 pelo agendador: o fluxo da 12b contra a EmpresaFalsa ({@code test_ca28_1_sincrono_continua_no_endpoint_v1}),
 * e o callback no síncrono e no PESSOAL: 404 fixo.
 */
@Timeout(240)
class SincronoPeloAgendadorTest extends BaseDaEmpresa {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		sincrono(registro);
	}

	// port: test_spec28_gateway.py::test_ca28_1_sincrono_continua_no_endpoint_v1, test_spec05_endpoint_sombra.py::test_ca05_1_resposta_responder_grava_mensagens
	@Test
	void ca13_22_o_sincrono_segue_o_fluxo_da_12b_com_a_empresa_falsa() {
		falsa.responderCom(p -> EmpresaFalsa.corpo(EmpresaFalsa.idDoPedido(p), "responder", Map.of("mensagens", List.of("Oi! Abrimos sim."))));
		ligar("ia_primeiro");
		cliente("vocês abrem sábado?");
		vencer();
		rodarAgendador();
		assertThat(falsa.quantos()).isEqualTo(1);
		assertThat(falsa.pedidosJson().getFirst().get("modo")).isEqualTo("real");
		assertThat(enviadasAo(CLI)).containsExactly("Oi! Abrimos sim.");
		var p = pedidoUnico();
		assertThat(p.get("acao")).isEqualTo("responder");
		assertThat(p.get("transporte")).isIn(null, "sincrono");
		assertThat(p.get("pedido_id")).isEqualTo(EmpresaFalsa.idDoPedido(falsa.pedidos().getFirst()));
		assertThat(p.get("http_status")).isEqualTo(200);
		assertThat(gwNaoFoiChamado()).isTrue();
	}

	private boolean gwNaoFoiChamado() {
		return gwFalso.requisicoes().isEmpty();
	}

	// port: test_spec28_gateway.py::test_ca28_7_no_sincrono_e_fora_do_atendimento_404, test_spec28b_bearer.py::test_ca28b_5_sincrono_e_fora_do_atendimento_404
	@Test
	void ca13_19_no_sincrono_o_callback_da_404_com_ou_sem_token_e_get_da_405() throws Exception {
		for (String token : new String[] { GatewayFalso.RETORNO_TOKEN, "errado" }) {
			var r = retorno(GatewayFalso.corpoDoRetorno("x"), token);
			assertThat(r.getResponse().getStatus()).isEqualTo(404);
			assertThat(texto(r)).isEqualTo("{\"detail\":\"Not Found\"}");
		}
		var sem = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/gateway/retorno").content("{}")).andReturn();
		assertThat(sem.getResponse().getStatus()).isEqualTo(404);
		var barra = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/gateway/retorno/").content("{}")).andReturn();
		assertThat(barra.getResponse().getStatus()).isEqualTo(404);
		var get = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/gateway/retorno")).andReturn();
		assertThat(get.getResponse().getStatus()).isEqualTo(405);
		assertThat(texto(get)).isEqualTo("{\"detail\":\"Method Not Allowed\"}");
	}
}
