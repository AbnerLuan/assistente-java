package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;

/**
 * CA13.17 com 60 pedidos TLS simultâneos. Fica numa classe à parte porque os prazos curtos de teste (4 s no total, 1 s no /auth)
 * são do tamanho do custo de 60 handshakes em 2 núcleos (o CI): aqui os prazos valem 15 vezes, sem afrouxar nenhum outro teste.
 */
@Timeout(180)
@TestPropertySource(properties = "teste.prazos.fator=15")
class GatewayRetornoEmMassaTest extends BaseDoGateway {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		gateway(registro);
	}

	// port: test_spec28_gateway.py::test_ca28_23_quinhentas_esperas_resolvidas_em_ordem_aleatoria (o fluxo pela rede, com 60 pedidos)
	@Test
	void ca13_17_60_pedidos_simultaneos_com_retornos_em_ordem_aleatoria_entregam_cada_decisao_a_sua_tarefa() throws Exception {
		int n = 60;
		var ids = new ArrayList<String>();
		var futuros = new HashMap<String, CompletableFuture<Resultado>>();
		for (int i = 0; i < n; i++) {
			var p = PedidosDaEmpresa.pedidoV1();
			String id = (String) p.get("pedido_id");
			ids.add(id);
			futuros.put(id, chamarEmSegundoPlano(p, 1000 + i));
		}
		esperarAte(() -> ids.stream().allMatch(i -> esperas.mensagemIdDe(i) != null), 30);
		var ordem = new ArrayList<>(ids);
		Collections.shuffle(ordem, new java.util.Random(13));
		for (String id : ordem) {
			enviarRetorno(id, Map.of("mensagens", List.of("para " + id)));
		}
		for (String id : ids) {
			assertThat(esperarResultado(futuros.get(id)).mensagens()).containsExactly("para " + id);
		}
	}
}
