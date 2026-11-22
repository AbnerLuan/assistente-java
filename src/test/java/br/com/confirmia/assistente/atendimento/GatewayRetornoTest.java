package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;

/**
 * CA13.13, CA13.17 e CA13.18 pelo transporte inteiro: a tarefa chama a empresa real, o {@link GatewayFalso} devolve o recibo e a decisão
 * volta pelo {@code POST /gateway/retorno} (MockMvc). O retorno antes do recibo, o repetido, o fora de ordem, o destino divergente e o
 * isolamento por conversa e por número.
 */
@Timeout(180)
class GatewayRetornoTest extends BaseDoGateway {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		gateway(registro);
	}

	private static final String APAGAR_ACAO = "acao";

	private Map<String, Object> campos(Object... pares) {
		var m = new HashMap<String, Object>();
		for (int i = 0; i < pares.length; i += 2) {
			m.put((String) pares[i], pares[i + 1]);
		}
		return m;
	}

	// --- CA13.13 ---

	// port: test_spec28_gateway.py::test_ca28_5_10_responder_pelo_callback_sem_lock_nem_conexao_na_espera (a decisão, pela empresa real)
	@Test
	void ca13_13_concluido_com_responder_vira_a_decisao_pelo_validar_da_12b() throws Exception {
		var r = chamarComRetorno(PedidosDaEmpresa.pedidoV1(), Map.of("mensagens", List.of("Olá", "tudo bem?")));
		assertThat(r.acao()).isEqualTo("responder");
		assertThat(r.mensagens()).containsExactly("Olá", "tudo bem?");
		assertThat(r.erro()).isNull();
		assertThat(r.httpStatus()).isEqualTo(200);
		assertThat(r.transporte()).isEqualTo("gateway");
		assertThat(r.duracaoMs()).isNotNull();
	}

	// port: test_spec28_gateway.py::test_status_do_retorno_enviada_conclui_e_falha_envio_falha
	@ParameterizedTest(name = "ca13_13_status {0}")
	@ValueSource(strings = { "CONCLUIDO", "ENVIADA" })
	void ca13_13_concluido_ou_enviada_concluem(String status) throws Exception {
		assertThat(chamarComRetorno(PedidosDaEmpresa.pedidoV1(), Map.of("status", status)).acao()).isEqualTo("responder");
	}

	@ParameterizedTest(name = "ca13_13_acao {0}")
	@ValueSource(strings = { "nao_responder", "transferir" })
	void ca13_13_nao_responder_e_transferir_com_motivo_e_mensagem_cliente(String acao) throws Exception {
		var c = campos("acao", acao, "motivo", "cliente quer cancelar", "mensagemCliente", "Vou chamar alguém.", "mensagens", GatewayFalso.APAGAR);
		var r = chamarComRetorno(PedidosDaEmpresa.pedidoV1(), c);
		assertThat(r.acao()).isEqualTo(acao);
		assertThat(r.motivo()).isEqualTo("cliente quer cancelar");
		assertThat(r.mensagemCliente()).isEqualTo("transferir".equals(acao) ? "Vou chamar alguém." : null);
	}

	// port: test_spec28_gateway.py::test_ca28_13_falha_ia_no_retorno, test_status_do_retorno_enviada_conclui_e_falha_envio_falha
	@ParameterizedTest(name = "ca13_13_falha {0}")
	@ValueSource(strings = { "FALHA_IA", "FALHA_ENVIO" })
	void ca13_13_falha_ia_e_falha_envio_viram_falha_ia_com_o_motivo(String status) throws Exception {
		var r = chamarComRetorno(PedidosDaEmpresa.pedidoV1(), campos("status", status, "acao", GatewayFalso.APAGAR, "mensagens", GatewayFalso.APAGAR, "motivo", "modelo fora"));
		assertThat(r.erro()).isEqualTo("falha_ia");
		assertThat(r.motivo()).isEqualTo("modelo fora");
		assertThat(r.acao()).isNull();
	}

	static Stream<Arguments> foraDoContrato() {
		return Stream.of(
				Arguments.of(Map.of("status", "OUTRO"), "o campo status do retorno precisa ser CONCLUIDO, ENVIADA, FALHA_IA ou FALHA_ENVIO (veio OUTRO)"),
				Arguments.of(Map.of("status", "outro estranho"), "o campo status do retorno precisa ser CONCLUIDO, ENVIADA, FALHA_IA ou FALHA_ENVIO"),
				Arguments.of(Map.of("status", 7), "o campo status do retorno precisa ser CONCLUIDO, ENVIADA, FALHA_IA ou FALHA_ENVIO"),
				Arguments.of(Map.of("acao", "desconhecida"), null),
				Arguments.of(Map.of("mensagens", List.of("x", "x", "x", "x")), null),
				Arguments.of(Map.of("mensagens", List.of("x".repeat(10001))), null),
				Arguments.of(Map.of("mensagens", List.of()), null),
				Arguments.of(Map.of("mensagens", List.of("segredo-x", "")), null),
				Arguments.of(Map.of("mensagens", "texto solto"), null),
				Arguments.of(Map.of("mensagens", List.of(12)), null));
	}

	// port: test_spec28_gateway.py::test_ca28_13_retorno_fora_do_contrato_e_falha, test_retorno_fora_do_contrato_diz_o_detalhe_no_log_sem_conteudo, test_qa_spec28_ataques.py::test_ca28_13_mensagens_invalidas_do_retorno_sao_falha
	@ParameterizedTest(name = "ca13_13_fora_do_contrato #{index}")
	@MethodSource("foraDoContrato")
	void ca13_13_retorno_fora_do_contrato_da_fora_do_contrato_com_o_detalhe_sem_conteudo(Map<String, Object> campos, String detalhe) throws Exception {
		var r = chamarComRetorno(PedidosDaEmpresa.pedidoV1(), campos);
		assertThat(r.erro()).isEqualTo("fora_do_contrato");
		assertThat(r.acao()).isNull();
		if (detalhe != null) {
			assertThat(r.detalhe()).isEqualTo(detalhe);
		}
		String linha = log.linhas().stream().filter(l -> l.contains("Gateway da empresa (127.0.0.1)") && l.contains("fora_do_contrato")).findFirst().orElseThrow();
		assertThat(linha).contains("fora_do_contrato (");
		assertThat(log.tudo()).doesNotContain("segredo-x").doesNotContain("texto solto");
	}

	@Test
	void ca13_13_o_status_so_entra_no_detalhe_quando_tem_forma_de_codigo() throws Exception {
		assertThat(chamarComRetorno(PedidosDaEmpresa.pedidoV1(), Map.of("status", "OUTRO")).detalhe()).endsWith(" (veio OUTRO)");
		var r = chamarComRetorno(PedidosDaEmpresa.pedidoV1(), Map.of("status", "texto livre da empresa com segredo"));
		assertThat(r.detalhe()).isEqualTo("o campo status do retorno precisa ser CONCLUIDO, ENVIADA, FALHA_IA ou FALHA_ENVIO");
	}

	// port: test_qa_spec28_ataques.py::test_unicode_do_retorno_chega_ao_cliente_como_veio
	@Test
	void ca13_13_unicode_chega_como_veio() throws Exception {
		String texto = "Olá, tudo bem? 😀 ação — “aspas” ́ 日本語";
		var r = chamarComRetorno(PedidosDaEmpresa.pedidoV1(), Map.of("mensagens", List.of(texto)));
		assertThat(r.mensagens()).containsExactly(texto);
	}

	// --- CA13.17 ---

	// port: test_spec28_gateway.py::test_ca28_7_retorno_antes_do_recibo_vale
	@Test
	void ca13_17_o_retorno_que_chega_antes_do_recibo_vale_quando_o_recibo_confirma_o_mensagem_id() {
		var pedido = PedidosDaEmpresa.pedidoV1();
		gwFalso.proxima((t, env) -> {
			var r = retorno(GatewayFalso.corpoDoRetorno((String) env.get("idPedido"), Map.of()));
			assertThat(texto(r)).isEqualTo("{\"ok\":true}");
			t.responder(200, gwFalso.recibo(env));
		});
		var r = chamar(pedido);
		assertThat(r.erro()).isNull();
		assertThat(r.mensagens()).containsExactly(GatewayFalso.TEXTO);
		assertThat(esperas.descartes()).isEmpty();
	}

	// port: test_spec28_gateway.py::test_ca28_8_retorno_antes_do_recibo_com_outro_mensagem_id_e_descartado
	@Test
	void ca13_17_o_antecipado_de_outro_mensagem_id_e_descartado_quando_o_recibo_chega() throws Exception {
		var pedido = PedidosDaEmpresa.pedidoV1();
		gwFalso.proxima((t, env) -> {
			retorno(GatewayFalso.corpoDoRetorno((String) env.get("idPedido"), campos("mensagemId", "outro", "mensagens", List.of("errada"))));
			t.responder(200, gwFalso.recibo(env));
		});
		var f = chamarEmSegundoPlano(pedido, 77L);
		esperarAte(() -> esperas.descartes().stream().anyMatch(d -> "mensagem_id_diferente".equals(d.get("codigo"))), 15);
		enviarRetorno((String) pedido.get("pedido_id"), Map.of());
		var r = esperarResultado(f);
		assertThat(r.mensagens()).containsExactly(GatewayFalso.TEXTO);
		assertThat(log.tem("WARNING", "Gateway da empresa: retorno descartado (mensagem_id_diferente), pedido " + pedido.get("pedido_id"))).isTrue();
	}

	// port: test_qa_spec28_ataques.py::test_ca28_8_antes_do_recibo_o_que_bate_vence_o_sem_mensagem_id, test_volta1_cinco_errados_antes_do_recibo_e_o_certo_depois_vale
	@Test
	void ca13_17_antes_do_recibo_o_que_bate_vence_o_sem_mensagem_id() {
		var pedido = PedidosDaEmpresa.pedidoV1();
		gwFalso.proxima((t, env) -> {
			String id = (String) env.get("idPedido");
			try {
				retorno(GatewayFalso.corpoDoRetorno(id, campos("mensagemId", GatewayFalso.APAGAR, "mensagens", List.of("sem id"))));
				retorno(GatewayFalso.corpoDoRetorno(id, campos("mensagens", List.of("a que bate"))));
			}
			catch (Exception e) {
				throw new IllegalStateException(e);
			}
			t.responder(200, gwFalso.recibo(env));
		});
		var r = chamar(pedido);
		assertThat(r.mensagens()).containsExactly("a que bate");
		assertThat(esperas.registradas()).isZero();
		assertThat(esperas.descartes().stream().map(d -> d.get("codigo")).toList()).containsExactly("repetido");
	}

	// port: test_qa_spec28_ataques.py::test_volta1_cinco_errados_antes_do_recibo_e_o_certo_depois_vale (o limite de 5 guardados é do Python)
	@Test
	void ca13_17_cinco_errados_antes_do_recibo_nao_derrubam_o_certo_que_chega_depois() throws Exception {
		var pedido = PedidosDaEmpresa.pedidoV1();
		String id = (String) pedido.get("pedido_id");
		gwFalso.proxima((t, env) -> {
			for (int i = 0; i < EsperasDoGateway.MAX_ANTECIPADOS; i++) {
				try {
					retorno(GatewayFalso.corpoDoRetorno((String) env.get("idPedido"), campos("mensagemId", "x" + i, "mensagens", List.of("errada " + i))));
				}
				catch (Exception e) {
					throw new IllegalStateException(e);
				}
			}
			t.responder(200, gwFalso.recibo(env));
		});
		var f = chamarEmSegundoPlano(pedido, 77L);
		esperarRecibo(id);
		enviarRetorno(id, Map.of("mensagens", List.of("a certa")));
		var r = esperarResultado(f);
		assertThat(r.mensagens()).containsExactly("a certa");
		assertThat(esperas.descartes().stream().filter(d -> "mensagem_id_diferente".equals(d.get("codigo"))).count()).isEqualTo(EsperasDoGateway.MAX_ANTECIPADOS);
	}

	// port: test_spec28_gateway.py::test_ca28_8_9_repetidos_resolvem_uma_vez, test_ca28_9_callback_repetido_em_paralelo_no_fluxo_nao_envia_de_novo
	@Test
	void ca13_17_o_mesmo_retorno_5_vezes_em_serie_resolve_uma_vez_e_os_outros_dao_repetido() throws Exception {
		var pedido = PedidosDaEmpresa.pedidoV1();
		String id = (String) pedido.get("pedido_id");
		var f = chamarEmSegundoPlano(pedido, 77L);
		esperarRecibo(id);
		for (int i = 0; i < 5; i++) {
			assertThat(texto(retorno(GatewayFalso.corpoDoRetorno(id)))).isEqualTo("{\"ok\":true}");
		}
		assertThat(esperarResultado(f).acao()).isEqualTo("responder");
		var codigos = esperas.descartes().stream().map(d -> d.get("codigo")).toList();
		assertThat(codigos).hasSize(4).isSubsetOf("repetido", "pedido_desconhecido");
	}

	@Test
	void ca13_17_o_mesmo_retorno_5_vezes_ao_mesmo_tempo_resolve_uma_vez() throws Exception {
		var pedido = PedidosDaEmpresa.pedidoV1();
		String id = (String) pedido.get("pedido_id");
		var f = chamarEmSegundoPlano(pedido, 77L);
		esperarRecibo(id);
		String corpo = GatewayFalso.corpoDoRetorno(id);
		var respostas = emParalelo(java.util.stream.IntStream.range(0, 5).<java.util.concurrent.Callable<String>>mapToObj(i -> () -> texto(retorno(corpo))).toList());
		assertThat(respostas).containsOnly("{\"ok\":true}");
		assertThat(esperarResultado(f).acao()).isEqualTo("responder");
		assertThat(esperas.descartes().stream().filter(d -> "repetido".equals(d.get("codigo"))).count()).isLessThanOrEqualTo(4);
		assertThat(esperas.descartes()).hasSize(4);
	}

	// port: test_spec28_gateway.py::test_ca28_8_mensagem_id_diferente_depois_do_recibo_e_descartado
	@Test
	void ca13_17_depois_do_recibo_o_mensagem_id_diferente_e_descartado_e_o_certo_vale() throws Exception {
		var pedido = PedidosDaEmpresa.pedidoV1();
		String id = (String) pedido.get("pedido_id");
		var f = chamarEmSegundoPlano(pedido, 77L);
		esperarRecibo(id);
		enviarRetorno(id, campos("mensagemId", "outro", "mensagens", List.of("errada")));
		assertThat(f.isDone()).isFalse();
		enviarRetorno(id, Map.of());
		assertThat(esperarResultado(f).mensagens()).containsExactly(GatewayFalso.TEXTO);
		assertThat(esperas.descartes().getFirst().get("codigo")).isEqualTo("mensagem_id_diferente");
	}

	// port: test_spec28_gateway.py::test_volta1_retorno_antes_de_recibo_silencioso_e_descartado_e_nada_fica_pendurado
	@Test
	void ca13_17_com_recibo_que_nao_espera_retorno_os_antecipados_sao_descartados_e_nada_fica_pendurado() {
		gwFalso.proxima((t, env) -> {
			try {
				retorno(GatewayFalso.corpoDoRetorno((String) env.get("idPedido")));
			}
			catch (Exception e) {
				throw new IllegalStateException(e);
			}
			t.responder(200, gwFalso.recibo(env, "NAO_ASSOCIADO", Map.of()));
		});
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.silenciosa()).isTrue();
		assertThat(esperas.registradas()).isZero();
		assertThat(esperas.descartes()).extracting(d -> d.get("codigo")).containsExactly("repetido");
	}

	// port: test_qa_spec28_ataques.py::test_volta1_mensagem_id_de_tipo_errado_vale_o_mesmo_antes_e_depois_do_recibo
	@Test
	void ca13_17_mensagem_id_que_nao_e_texto_da_mensagem_id_diferente_antes_e_depois_do_recibo() throws Exception {
		var pedido = PedidosDaEmpresa.pedidoV1();
		String id = (String) pedido.get("pedido_id");
		var f = chamarEmSegundoPlano(pedido, 77L);
		esperarRecibo(id);
		enviarRetorno(id, campos("mensagemId", 123));
		enviarRetorno(id, campos("mensagemId", true));
		enviarRetorno(id, campos("mensagemId", List.of("x")));
		assertThat(f.isDone()).isFalse();
		assertThat(esperas.descartes()).extracting(d -> d.get("codigo")).containsOnly("mensagem_id_diferente").hasSize(3);
		enviarRetorno(id, Map.of());
		assertThat(esperarResultado(f).acao()).isEqualTo("responder");
	}

	// port: test_spec28_gateway.py::test_ca28_13_14_sem_retorno_no_prazo_e_retorno_atrasado_ignorado, test_ca28_14_reinicio_ignora_o_retorno_antigo_e_refaz_com_outro_id
	@Test
	void ca13_17_o_retorno_atrasado_e_o_de_um_pedido_anterior_a_um_reinicio_dao_pedido_desconhecido() throws Exception {
		var pedido = PedidosDaEmpresa.pedidoV1();
		String id = (String) pedido.get("pedido_id");
		var r = chamar(pedido);
		assertThat(r.erro()).isEqualTo("sem_retorno");
		assertThat(texto(retorno(GatewayFalso.corpoDoRetorno(id)))).isEqualTo("{\"ok\":true}");
		assertThat(esperas.descartes().getFirst().get("codigo")).isEqualTo("pedido_desconhecido");
		assertThat(esperas.descartes().getFirst().get("id_pedido")).isEqualTo(id);
		// o reinício perde as esperas: o antigo é desconhecido e o refeito tem outro idPedido
		esperas.zerar();
		var refeito = PedidosDaEmpresa.pedidoV1();
		assertThat(refeito.get("pedido_id")).isNotEqualTo(id);
		assertThat(chamarComRetorno(refeito, Map.of()).acao()).isEqualTo("responder");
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

	// --- CA13.18 ---

	// port: test_spec28_gateway.py::test_ca28_25_retorno_de_a_com_dado_de_b_e_recusado, test_ca28_25_valor_qualquer_que_nao_bate_e_recusado
	@ParameterizedTest(name = "ca13_18_divergente {0}")
	@ValueSource(strings = { "conversaId", "numeroRemetente", "numeroColaborador", "numeroComandos", "jid" })
	void ca13_18_identificador_diferente_do_pedido_da_destino_divergente_e_nada_e_enviado(String campo) throws Exception {
		long conversa = conversaDoPedido();
		var pedido = PedidosDaEmpresa.pedidoV1();
		String id = (String) pedido.get("pedido_id");
		var f = chamarEmSegundoPlano(pedido, conversa);
		esperarRecibo(id);
		for (Object ruim : new Object[] { true, "5500000000000", 999, "outra-coisa", List.of("x") }) {
			enviarRetorno(id, campos(campo, ruim));
		}
		assertThat(esperas.descartes()).extracting(d -> d.get("codigo")).hasSize(5).containsOnly("destino_divergente");
		assertThat(f.isDone()).isFalse();
		assertThat(envios()).as("nada é enviado").isEmpty();
		enviarRetorno(id, Map.of());
		assertThat(esperarResultado(f).acao()).isEqualTo("responder");
	}

	@Test
	void ca13_18_os_identificadores_certos_valem_e_um_int_e_comparado_como_texto() throws Exception {
		long conversa = conversaDoPedido();
		var pedido = PedidosDaEmpresa.pedidoV1();
		pedido.put("conversa", new HashMap<>(Map.of("id", "12345", "canal", "whatsapp")));
		var f = chamarEmSegundoPlano(pedido, conversa);
		String id = (String) pedido.get("pedido_id");
		esperarRecibo(id);
		enviarRetorno(id, campos("conversaId", 12345, "numeroRemetente", "5542999990001", "numeroColaborador", "5542991111000", "jid", CLI));
		assertThat(esperas.descartes()).isEmpty();
		assertThat(esperarResultado(f).acao()).isEqualTo("responder");
	}

	// port: test_spec28_gateway.py::test_ca28_15_26_cruzados_fora_de_ordem_e_repetidos, test_qa_spec28_ataques.py::test_ca28_15_26_mesmo_jid_em_dois_numeros_cada_um_pela_sua_instancia
	@SuppressWarnings("unchecked")
	@Test
	void ca13_18_pedidos_cruzados_de_duas_conversas_entregam_cada_decisao_a_sua_conversa() throws Exception {
		long ca = semearConversa(numA, CLI, "A", "ia");
		long cb = semearConversa(numA, CLI2, "B", "ia");
		var pa = PedidosDaEmpresa.pedidoV1();
		var pb = PedidosDaEmpresa.pedidoV1();
		@SuppressWarnings("unchecked")
		var clienteB = (Map<String, Object>) pb.get("cliente");
		clienteB.put("telefone", "5542999990002");
		((Map<String, Object>) pb.get("conversa")).put("id", "c-78");
		var fa = chamarEmSegundoPlano(pa, ca);
		var fb = chamarEmSegundoPlano(pb, cb);
		String ia = (String) pa.get("pedido_id");
		String ib = (String) pb.get("pedido_id");
		esperarRecibo(ia);
		esperarRecibo(ib);
		// o retorno de A com os dados de B não resolve A nem B
		enviarRetorno(ia, campos("numeroRemetente", "5542999990002", "mensagens", List.of("de A com dados de B")));
		enviarRetorno(ib, campos("numeroRemetente", "5542999990001", "mensagens", List.of("de B com dados de A")));
		assertThat(fa.isDone() || fb.isDone()).isFalse();
		// fora de ordem e repetidos
		enviarRetorno(ib, campos("mensagens", List.of("decisão de B")));
		enviarRetorno(ib, campos("mensagens", List.of("decisão de B de novo")));
		enviarRetorno(ia, campos("mensagens", List.of("decisão de A")));
		assertThat(esperarResultado(fa).mensagens()).containsExactly("decisão de A");
		assertThat(esperarResultado(fb).mensagens()).containsExactly("decisão de B");
		assertThat(esperas.descartes().stream().filter(d -> "destino_divergente".equals(d.get("codigo"))).count()).isEqualTo(2);
	}

	@Test
	void ca13_18_o_destino_do_envio_nunca_e_um_campo_do_retorno() throws Exception {
		var r = chamarComRetorno(PedidosDaEmpresa.pedidoV1(), campos("destino", "5500000000099@s.whatsapp.net", "numero", "5500000000099", "instancia", "atend-b"));
		assertThat(r.acao()).isEqualTo("responder");
		assertThat(r.toString()).doesNotContain("5500000000099");
	}
}
