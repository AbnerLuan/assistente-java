package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * CA13.21 (garantia 5) no gateway: client id, client secret, chave, token de retorno e o Bearer (atual e recentes) nunca aparecem em log,
 * em nenhuma tabela, na resposta do callback, no que a Evolution falsa recebe nem na mensagem de erro, mesmo quando a empresa os ecoa.
 * No texto ao cliente só o segredo INTEIRO vira {@code [credencial]}; o motivo e o mensagemId são mascarados também por pedaço.
 */
@Timeout(240)
class SegredosDaEmpresaTest extends BaseDoGateway {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		gateway(registro);
	}

	private List<String> segredos() {
		return List.of(GatewayFalso.CLIENT_ID, GatewayFalso.CLIENT_SECRET, GatewayFalso.CHAVE_B64, GatewayFalso.RETORNO_TOKEN,
				GatewayFalso.PREFIXO_BEARER + "1");
	}

	private void semSegredo(String texto, String onde) {
		for (String s : segredos()) {
			assertThat(texto).as(onde + " não pode ter " + s.substring(0, 6)).doesNotContain(s);
		}
	}

	// port: test_spec28_gateway.py::test_ca28_18_segredos_fora_de_log_banco_api_e_mensagem_mesmo_ecoados, test_qa_spec28_ataques.py::test_ca28_18_mensagem_id_do_recibo_com_segredo_gravado_mascarado
	@Test
	void ca13_21_ecoados_pela_empresa_os_segredos_nao_chegam_a_log_banco_whatsapp_nem_resposta() throws Exception {
		ligar("ia_primeiro");
		cliente("Oi, quero saber do meu pedido");
		vencer();
		String eco = "recebi " + GatewayFalso.CLIENT_SECRET + " e " + GatewayFalso.CLIENT_ID + " e " + GatewayFalso.RETORNO_TOKEN.substring(3, 20) + " e "
				+ GatewayFalso.PREFIXO_BEARER + "1";
		gwFalso.proxima((t, e) -> t.responder(200, gwFalso.recibo(e, "ENVIADA_IA", Map.of("mensagemId", "emp-" + GatewayFalso.CLIENT_SECRET))));
		var tarefas = agendador.ciclo();
		String id = esperarIntegracoes(1);
		esperarRecibo(id);
		enviarRetorno(id, Map.of("mensagemId", "emp-" + GatewayFalso.CLIENT_SECRET, "acao", "transferir", "mensagens", GatewayFalso.APAGAR, "motivo", eco,
				"mensagemCliente", "Chamando alguém (" + GatewayFalso.CLIENT_SECRET + ")"));
		esperar(tarefas);
		var resp = retorno("{\"payload\":\"x\"}");
		semSegredo(texto(resp), "resposta");
		semSegredo(log.tudo(), "log");
		semSegredo(tudoDoBanco(), "banco");
		semSegredo(evo.pedidos().stream().map(p -> p.corpo() == null ? "" : p.corpo()).reduce("", String::concat), "Evolution");
		assertThat(enviadasAo(CLI)).containsExactly("Chamando alguém ([credencial])");
		assertThat((String) pedidoUnico().get("motivo")).contains("[credencial]");
		assertThat((String) pedidoUnico().get("gateway_mensagem_id")).contains("[credencial]");
	}

	// port: test_spec28_gateway.py::test_ca28_18_texto_ao_cliente_nao_e_picotado_por_pedaco_de_segredo, test_qa_spec28_ataques.py::test_volta1_pedaco_de_segredo_no_texto_ao_cliente_nao_vai_ao_log
	@Test
	void ca13_21_no_texto_ao_cliente_so_o_segredo_inteiro_e_trocado_e_o_motivo_e_mascarado_por_pedaco() throws Exception {
		// "Vou te atender" tem trecho comum com o client id legível, mas segue igual ao cliente
		String frase = "Vou te atender agora, o bot da empresa já viu seu pedido " + GatewayFalso.CLIENT_ID.substring(0, 6) + ".";
		var r = chamarComRetorno(PedidosDaEmpresa.pedidoV1(), Map.of("mensagens", List.of(frase, "inteiro: " + GatewayFalso.CLIENT_ID)));
		assertThat(r.mensagens().getFirst()).isEqualTo(frase);
		assertThat(r.mensagens().get(1)).isEqualTo("inteiro: [credencial]");
		// o motivo só existe em transferir e nao_responder (no responder o contrato o descarta, como o endpoint.py)
		r = chamarComRetorno(PedidosDaEmpresa.pedidoV1(), Map.of("acao", "transferir", "motivo", "ecoou " + GatewayFalso.CLIENT_ID.substring(0, 12)));
		assertThat(r.motivo()).doesNotContain(GatewayFalso.CLIENT_ID.substring(0, 12)).contains("[credencial]");
		assertThat(log.tudo()).doesNotContain(GatewayFalso.CLIENT_ID.substring(0, 12));
	}

	// port: test_qa_spec28_ataques.py::test_ca28_18_bearer_do_pedido_renovado_durante_a_espera_e_ecoado_nao_vaza
	@Test
	void ca13_21_o_bearer_antigo_ecoado_depois_da_renovacao_tambem_e_mascarado() throws Exception {
		gwFalso.validade = 100;
		var pedido = PedidosDaEmpresa.pedidoV1();
		String id = (String) pedido.get("pedido_id");
		var f = chamarEmSegundoPlano(pedido, 77L);
		esperarRecibo(id);
		relogio.avancar(java.time.Duration.ofSeconds(90));
		tokenDoGateway.obterToken();
		assertThat(gwFalso.logins.get()).isEqualTo(2);
		enviarRetorno(id, Map.of("acao", "nao_nada", "motivo", "ecoou " + GatewayFalso.PREFIXO_BEARER + "1 e " + GatewayFalso.PREFIXO_BEARER + "2"));
		var r = esperarResultado(f);
		semSegredo(String.valueOf(r), "resultado");
		semSegredo(log.tudo(), "log");
	}

	@Test
	void ca13_21_o_log_do_pedido_do_gateway_segue_o_formato_e_o_detalhe_e_um_texto_fixo() throws Exception {
		var pedido = PedidosDaEmpresa.pedidoV1();
		String id = (String) pedido.get("pedido_id");
		var r = chamarComRetorno(pedido, Map.of("acao", "voar"));
		assertThat(r.erro()).isEqualTo("fora_do_contrato");
		assertThat(log.linhas()).anyMatch(l -> l.matches("INFO Gateway da empresa \\(127\\.0\\.0\\.1\\): pedido " + id
				+ ", conversa 77, modo real, HTTP 200, \\d+ ms, recibo ENVIADA_IA, fora_do_contrato \\(.+\\)"));
	}

	@Test
	void ca13_21_excecao_inesperada_no_gateway_vira_interno_com_o_error_so_com_o_tipo() {
		var pedido = PedidosDaEmpresa.pedidoV1();
		// o gateway só serializa o envelope v2 (campos conhecidos): a bomba entra num deles, e o toString dela explode ao montar os ids
		pedido.put("conversa", Map.of("id", new EndpointSincronoTest.BombaComSegredo()));
		var r = chamar(pedido);
		assertThat(r.erro()).isEqualTo("interno");
		assertThat(log.linhas())
				.anyMatch(l -> l.matches("(?s)ERROR Gateway da empresa: falha inesperada no pedido " + pedido.get("pedido_id") + " \\(\\w+\\).*")
						&& !l.contains("SEGREDO-DA-BOMBA"));
		assertThat(log.tudo()).doesNotContain("SEGREDO-DA-BOMBA");
	}
}
