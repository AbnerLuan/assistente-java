package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import tools.jackson.databind.JsonNode;

/**
 * CA13.9: o envelope do contrato v2 a partir do pedido v1 já montado pela 12b (gateway.py:431-465), conferido contra o que o Python
 * monta (9 pedidos do oráculo), na ordem das chaves, com o nono dígito do telefone só no envelope e sem {@code jid}.
 */
class EnvelopeDoGatewayTest {

	static Stream<Arguments> casos() {
		var l = new ArrayList<Arguments>();
		for (JsonNode c : Oraculo13a.linhas("envelope")) {
			l.add(Arguments.of(c.get("nome").asString(), c.get("pedido"), c.get("envelope")));
		}
		return l.stream();
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> mapa(JsonNode no) {
		return (Map<String, Object>) Oraculo13a.objeto(no);
	}

	// port: test_spec28_gateway.py::test_ca28_4_envelope_a_partir_do_pedido_montado, test_ca28_4_sem_telefone_e_sem_nome_os_campos_saem
	@ParameterizedTest(name = "ca13_9_envelope_{0}")
	@MethodSource("casos")
	void ca13_9_envelope_igual_ao_do_python_com_a_mesma_ordem_de_chaves(String nome, JsonNode pedido, JsonNode esperado) {
		var envelope = EnvelopeDoGateway.montar(mapa(pedido));
		assertThat(Oraculo13a.JSON.writeValueAsString(envelope)).isEqualTo(Oraculo13a.JSON.writeValueAsString(esperado));
		assertThat(envelope).doesNotContainKey("jid");
	}

	@Test
	void ca13_9_as_chaves_do_envelope_completo_na_ordem_do_contrato() {
		JsonNode completo = Oraculo13a.linhas("envelope").getFirst();
		var envelope = EnvelopeDoGateway.montar(mapa(completo.get("pedido")));
		assertThat(List.copyOf(envelope.keySet())).containsExactly("versao", "acao", "idPedido", "modo", "enviadoEm", "conversaId",
				"numeroColaborador", "nomeColaborador", "numeroRemetente", "nome", "mensagem", "dentroDoHorario", "fuso", "historico",
				"novasAPartirDe");
		assertThat(envelope.get("versao")).isEqualTo(2);
		assertThat(envelope.get("acao")).isEqualTo("RECEBER_MENSAGEM_WHATSAPP");
	}

	// port: test_nono_digito_empresa.py::test_nono_v2_envelope_normaliza_telefones_e_nao_tem_jid
	@Test
	void ca13_9_telefone_de_12_digitos_vira_13_so_no_envelope_e_o_pedido_de_entrada_nao_muda() {
		var pedido = PedidosDaEmpresa.pedidoV1(PedidosDaEmpresa.novoId(), "554299998888", "real");
		@SuppressWarnings("unchecked")
		var cliente = (Map<String, Object>) pedido.get("cliente");
		cliente.put("telefone", "554299990001");
		var envelope = EnvelopeDoGateway.montar(pedido);
		assertThat(envelope.get("numeroColaborador")).isEqualTo("5542999998888");
		assertThat(envelope.get("numeroRemetente")).isEqualTo("5542999990001");
		assertThat(cliente.get("telefone")).isEqualTo("554299990001");
		@SuppressWarnings("unchecked")
		var atendente = (Map<String, Object>) pedido.get("atendente");
		assertThat(atendente.get("telefone")).isEqualTo("554299998888");
	}

	@Test
	void ca13_9_a_mensagem_junta_com_quebra_so_os_textos_do_cliente_a_partir_das_novas() {
		JsonNode completo = Oraculo13a.linhas("envelope").getFirst();
		var envelope = EnvelopeDoGateway.montar(mapa(completo.get("pedido")));
		// m-4 (cliente), m-5 (áudio sem texto: fora), m-6 (cliente)
		assertThat(envelope.get("mensagem")).isEqualTo("quero o pedido\n😀 acentuação");
	}

	@Test
	void ca13_9_sem_telefone_do_atendente_nao_ha_numero_colaborador_e_sem_nome_nao_ha_nome() {
		var pedido = PedidosDaEmpresa.pedidoV1(PedidosDaEmpresa.novoId(), null, "real");
		@SuppressWarnings("unchecked")
		var cliente = (Map<String, Object>) pedido.get("cliente");
		cliente.remove("nome_whatsapp");
		var envelope = EnvelopeDoGateway.montar(pedido);
		assertThat(envelope).doesNotContainKeys("numeroColaborador", "nome");
		assertThat(envelope).containsKeys("numeroRemetente", "nomeColaborador");
	}
}
