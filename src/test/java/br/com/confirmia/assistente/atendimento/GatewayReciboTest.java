package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * CA13.12: o recibo do {@code /integracao} (gateway.py:747-777, :827-842): status HTTP, corpo grande, recibo inválido com o WARNING só com
 * nomes de campo, cifra inválida, os status de recibo que esperam o retorno, os silenciosos e a falha.
 */
@Timeout(180)
class GatewayReciboTest extends BaseDoGateway {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		gateway(registro);
	}

	private static final String SEGREDO_X = "segredo-x";

	/** O recibo cifrado com {@code dados} sobre o padrão ({@code mensagemId=m1}, {@code ENVIADA_IA}); {@link GatewayFalso#APAGAR} tira o campo. */
	private static GatewayFalso.RespostaDeIntegracao reciboCom(Object... pares) {
		return (t, envelope) -> {
			var d = new LinkedHashMap<String, Object>();
			d.put("idPedido", envelope.get("idPedido"));
			d.put("mensagemId", "m1");
			d.put("status", "ENVIADA_IA");
			for (int i = 0; i < pares.length; i += 2) {
				d.put((String) pares[i], pares[i + 1]);
			}
			d.values().removeIf(v -> v == GatewayFalso.APAGAR);
			t.responder(200, Oraculo13a.JSON.writeValueAsString(Map.of("payload", CifraDeTeste.cifrar(d, GatewayFalso.CHAVE))));
		};
	}

	record Caso(String nome, GatewayFalso.RespostaDeIntegracao resposta, String erro, int http) {
		@Override
		public String toString() {
			return nome;
		}
	}

	static Stream<Arguments> invalidos() {
		var l = new ArrayList<Caso>();
		l.add(new Caso("cifra_com_outra_chave",
				(t, e) -> t.responder(200, Oraculo13a.JSON.writeValueAsString(Map.of("payload", CifraDeTeste.cifrar(Map.of("a", 1), new byte[32])))),
				"cifra_invalida", 200));
		l.add(new Caso("nao_json", (t, e) -> t.responder(200, "nao json"), "recibo_invalido", 200));
		l.add(new Caso("sem_payload", (t, e) -> t.responder(200, "{\"outro\":1}"), "recibo_invalido", 200));
		l.add(new Caso("payload_nao_texto", (t, e) -> t.responder(200, "{\"payload\":123}"), "recibo_invalido", 200));
		l.add(new Caso("status_fora", reciboCom("status", "ACEITO"), "recibo_invalido", 200));
		l.add(new Caso("status_concluido", reciboCom("status", "CONCLUIDO"), "recibo_invalido", 200));
		l.add(new Caso("id_pedido_diferente", reciboCom("idPedido", "outro-id"), "recibo_invalido", 200));
		l.add(new Caso("mensagem_id_vazio", reciboCom("mensagemId", ""), "recibo_invalido", 200));
		l.add(new Caso("mensagem_id_201", reciboCom("mensagemId", "x".repeat(201)), "recibo_invalido", 200));
		l.add(new Caso("mensagem_id_ausente", reciboCom("mensagemId", GatewayFalso.APAGAR), "recibo_invalido", 200));
		l.add(new Caso("mensagem_id_surrogate", reciboCom("mensagemId", "ab\uD800cd"), "recibo_invalido", 200));
		l.add(new Caso("mensagem_id_numero", reciboCom("mensagemId", 123), "recibo_invalido", 200));
		l.add(new Caso("grande", (t, e) -> t.responder(200, "x".repeat(257 * 1024).getBytes(StandardCharsets.UTF_8)), "resposta_grande", 200));
		l.add(new Caso("500", (t, e) -> t.responder(500), "http_5xx", 500));
		l.add(new Caso("503", (t, e) -> t.responder(503), "http_5xx", 503));
		l.add(new Caso("404", (t, e) -> t.responder(404), "http_4xx", 404));
		l.add(new Caso("429", (t, e) -> t.responder(429), "http_4xx", 429));
		l.add(new Caso("302", (t, e) -> t.redirecionar(302, "https://127.0.0.1:1/x"), "http_inesperado", 302));
		l.add(new Caso("204", (t, e) -> t.responder(204), "http_inesperado", 204));
		return l.stream().map(Arguments::of);
	}

	// port: test_spec28_gateway.py::test_ca28_13_recibo_e_http_fora_do_contrato_sao_falha
	@ParameterizedTest(name = "ca13_12_recibo {0}")
	@MethodSource("invalidos")
	void ca13_12_recibo_e_http_fora_do_contrato_sao_falha(Caso caso) {
		gwFalso.proxima(caso.resposta());
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.erro()).isEqualTo(caso.erro());
		assertThat(r.httpStatus()).isEqualTo(caso.http());
		assertThat(r.transporte()).isEqualTo("gateway");
		assertThat(esperas.registradas()).as("nada fica registrado").isZero();
		assertThat(r.acao()).isNull();
	}

	record CasoDeLog(String nome, GatewayFalso.RespostaDeIntegracao resposta, String motivo, String campos) {
		@Override
		public String toString() {
			return nome;
		}
	}

	static Stream<Arguments> invalidosComLog() {
		return Stream.of(
				new CasoDeLog("nao_json", (t, e) -> t.responder(200, "nao json"), "corpo não é JSON", "-"),
				new CasoDeLog("sem_payload", (t, e) -> t.responder(200, "{\"outro\":\"" + SEGREDO_X + "\"}"), "corpo sem o campo payload em texto", "outro"),
				new CasoDeLog("status_concluido", reciboCom("status", "CONCLUIDO", "acao", "responder"), "status CONCLUIDO não é de recibo",
						"acao,idPedido,mensagemId,status"),
				new CasoDeLog("status_livre", reciboCom("status", SEGREDO_X), "status ausente ou fora do padrão", "idPedido,mensagemId,status"),
				new CasoDeLog("status_ausente", reciboCom("status", GatewayFalso.APAGAR), "status ausente ou fora do padrão", "idPedido,mensagemId"),
				new CasoDeLog("mensagem_id_ausente", reciboCom("mensagemId", GatewayFalso.APAGAR), "mensagemId ausente ou vazio", "idPedido,status"),
				new CasoDeLog("mensagem_id_201", reciboCom("mensagemId", "x".repeat(201)), "mensagemId fora do limite", "idPedido,mensagemId,status"),
				new CasoDeLog("id_diferente", reciboCom("idPedido", SEGREDO_X), "idPedido diferente do enviado", "idPedido,mensagemId,status"))
				.map(Arguments::of);
	}

	// port: test_spec28_gateway.py::test_recibo_invalido_diz_no_log_o_motivo_e_os_campos_sem_valores
	@ParameterizedTest(name = "ca13_12_log {0}")
	@MethodSource("invalidosComLog")
	void ca13_12_recibo_invalido_diz_no_log_o_motivo_e_os_campos_sem_valores(CasoDeLog caso) {
		gwFalso.proxima(caso.resposta());
		var pedido = PedidosDaEmpresa.pedidoV1();
		var r = chamar(pedido);
		assertThat(r.erro()).isEqualTo("recibo_invalido");
		String linha = log.linhas().stream().filter(l -> l.contains("recibo fora do contrato")).findFirst().orElseThrow();
		assertThat(linha).startsWith("WARNING Gateway da empresa: recibo fora do contrato no pedido " + pedido.get("pedido_id") + ": ")
				.endsWith(": " + caso.motivo() + " (campos: " + caso.campos() + ")");
		assertThat(log.tudo()).doesNotContain(SEGREDO_X).doesNotContain("xxxxxxxx");
	}

	@Test
	void ca13_12_os_campos_do_log_do_recibo_sao_ate_10_e_so_com_forma_de_nome() {
		var extra = new ArrayList<Object>();
		extra.add("status");
		extra.add("CONCLUIDO");
		for (int i = 0; i < 14; i++) {
			extra.add("campo" + (char) ('a' + i));
			extra.add(1);
		}
		extra.add("não é nome!");
		extra.add(1);
		extra.add("1comecaComDigito");
		extra.add(1);
		gwFalso.proxima(reciboCom(extra.toArray()));
		chamar(PedidosDaEmpresa.pedidoV1());
		String linha = log.linhas().stream().filter(l -> l.contains("recibo fora do contrato")).findFirst().orElseThrow();
		String campos = linha.substring(linha.lastIndexOf("(campos: ") + 9, linha.length() - 1);
		assertThat(campos.split(",")).hasSize(10).allMatch(c -> c.matches("[A-Za-z_][A-Za-z0-9_]{0,39}"));
		assertThat(linha).doesNotContain("não é nome").doesNotContain("1comeca");
	}

	// port: test_spec28_gateway.py::test_status_de_autenticacao_esperam_o_retorno_como_enviada_ia, test_recibos_recebida_e_enviada_esperam_o_retorno
	@ParameterizedTest(name = "ca13_12_espera_retorno {0}")
	@ValueSource(strings = {"ENVIADA_IA", "RECEBIDA", "ENVIADA", "AGUARDANDO_AUTENTICACAO", "AUTENTICADO"})
	void ca13_12_esses_status_de_recibo_esperam_o_retorno(String status) throws Exception {
		gwFalso.statusRecibo = status;
		var r = chamarComRetorno(PedidosDaEmpresa.pedidoV1(), Map.of());
		assertThat(r.erro()).isNull();
		assertThat(r.acao()).isEqualTo("responder");
		assertThat(r.mensagens()).containsExactly(GatewayFalso.TEXTO);
		assertThat(r.gatewayStatus()).isEqualTo(status);
		assertThat(r.gatewayMensagemId()).startsWith("emp-");
		assertThat(r.aceitoEm()).isNotNull();
		assertThat(r.retornoEm()).isNotNull();
		assertThat(r.transporte()).isEqualTo("gateway");
		assertThat(r.silenciosa()).isFalse();
		assertThat(esperas.descartes()).isEmpty();
	}

	// port: test_spec28_gateway.py::test_ca28_12_recibo_silencioso_no_real (o Resultado do recibo silencioso)
	@ParameterizedTest(name = "ca13_12_silencioso {0}")
	@ValueSource(strings = {"NAO_ASSOCIADO", "FALHA_CADASTRO"})
	void ca13_12_nao_associado_e_falha_cadastro_dao_transferir_silencioso(String status) {
		gwFalso.statusRecibo = status;
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.acao()).isEqualTo("transferir");
		assertThat(r.silenciosa()).isTrue();
		assertThat(r.motivo()).isEqualTo(status.equals("NAO_ASSOCIADO") ? "nao_associado" : "falha_cadastro");
		assertThat(r.erro()).isNull();
		assertThat(r.mensagemCliente()).isNull();
		assertThat(r.gatewayStatus()).isEqualTo(status);
		assertThat(r.retornoEm()).isNull();
	}

	// port: test_spec28_gateway.py::test_recibo_falha_envio_e_falha_como_falha_ia
	@ParameterizedTest(name = "ca13_12_falha {0}")
	@ValueSource(strings = {"FALHA_IA", "FALHA_ENVIO"})
	void ca13_12_falha_ia_e_falha_envio_dao_falha_ia_com_o_motivo_pelo_motivo_da_12b(String status) {
		gwFalso.proxima((t, e) -> t.responder(200, gwFalso.recibo(e, status, Map.of("motivo", "  modelo\nfora do ar  "))));
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.erro()).isEqualTo("falha_ia");
		assertThat(r.gatewayStatus()).isEqualTo(status);
		assertThat(r.motivo()).isEqualTo("modelo fora do ar");
		assertThat(r.acao()).isNull();
		gwFalso.proxima((t, e) -> t.responder(200, gwFalso.recibo(e, status, Map.of())));
		assertThat(chamar(PedidosDaEmpresa.pedidoV1()).motivo()).isEqualTo(ContratoDaResposta.SEM_MOTIVO);
	}

	// port: test_spec28_gateway.py::test_ca28_18_segredos_fora_de_log_banco_api_e_mensagem_mesmo_ecoados (o gateway_mensagem_id passa pelo sem_segredo)
	@Test
	void ca13_12_o_gateway_mensagem_id_gravado_passa_pelo_sem_segredo_por_pedaco() {
		String eco = "emp-" + GatewayFalso.CLIENT_SECRET + "-fim";
		gwFalso.proxima((t, e) -> t.responder(200, gwFalso.recibo(Map.of("idPedido", e.get("idPedido")), "NAO_ASSOCIADO", Map.of("mensagemId", eco))));
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.gatewayMensagemId()).doesNotContain(GatewayFalso.CLIENT_SECRET).contains("[credencial]").startsWith("emp-").endsWith("-fim");
	}

	// port: test_qa_spec28_ataques.py::test_ca28_5_redirecionamento_nao_e_seguido (CA13.20: o 3xx de qualquer chamada)
	@Test
	void ca13_20_o_3xx_do_auth_e_do_integracao_nao_e_seguido_e_a_falsa_do_destino_nao_recebe_nada() throws Exception {
		try (var destino = new ServidorFalso(true, TlsDeTeste.CONFIADO)) {
			destino.acao(t -> t.responder(200, "{}"));
			gwFalso.proxima((t, e) -> t.redirecionar(307, destino.url() + "/integracao"));
			var r = chamar(PedidosDaEmpresa.pedidoV1());
			assertThat(r.erro()).isEqualTo("http_inesperado");
			assertThat(r.httpStatus()).isEqualTo(307);
			assertThat(destino.pedidos()).isEmpty();
			gwFalso.zerar();
			tokenDoGateway.zerar();
			gwFalso.statusAuth = 302;
			assertThat(chamar(PedidosDaEmpresa.pedidoV1()).erro()).isEqualTo("auth_fora_do_contrato");
			assertThat(destino.pedidos()).isEmpty();
		}
	}

	@SuppressWarnings("unused")
	private static final List<String> NADA = List.of();
}
