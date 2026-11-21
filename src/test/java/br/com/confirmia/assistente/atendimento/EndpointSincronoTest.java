package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;
import tools.jackson.databind.JsonNode;

/**
 * CA13.3 a CA13.7 e CA13.20 do síncrono (endpoint.py:240-395) contra a {@link EmpresaFalsa}: o pedido, a empresa fora do ar, o
 * prazo total, a resposta malformada, o "nunca lança" e o log por pedido. Sem credencial na URL nem AUTH_VALOR (os de autenticação
 * estão em EndpointCredencialNaUrlTest e EndpointCabecalhoTest). Prazos de teste: 1 s de conexão, 2 s de leitura, 4 s no total.
 */
@Timeout(120)
class EndpointSincronoTest extends BaseDaEmpresa {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		sincrono(registro);
	}

	private static final String PADRAO_INFO = "INFO Endpoint da empresa (127.0.0.1): pedido %s, conversa 77, modo real, HTTP %s, \\d+ ms, %s";

	// --- CA13.3 ---

	// port: test_spec05_endpoint_sombra.py::test_ca05_3_request_segue_o_contrato (o cliente HTTP: método, caminho, cabeçalhos, corpo)
	@Test
	void ca13_3_o_pedido_sai_com_post_v1_responder_content_type_e_idempotency_key() {
		var pedido = PedidosDaEmpresa.pedidoV1();
		var r = chamar(pedido);
		assertThat(r.erro()).isNull();
		var p = falsa.pedidos().getFirst();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.alvo()).isEqualTo("/base/v1/responder");
		assertThat(p.header("content-type")).isEqualTo("application/json");
		assertThat(p.header("idempotency-key")).isEqualTo(pedido.get("pedido_id"));
		assertThat(p.header("authorization")).as("sem AUTH_VALOR, sem cabeçalho de autenticação").isNull();
		assertThat(falsa.quantos()).isEqualTo(1);
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_3_sem_credencial_nao_manda_cabecalho_e_sem_nome_nem_telefone
	@Test
	void ca13_3_sem_auth_valor_nenhum_cabecalho_de_autenticacao_sai() {
		chamar(PedidosDaEmpresa.pedidoV1());
		var cab = falsa.pedidos().getFirst().cabecalhos().keySet();
		assertThat(cab).doesNotContain("authorization", "x-api-key", "x-auth-token");
	}

	// port: test_nono_digito_empresa.py::test_nono_v1_* (o corpo v1 é o json.dumps(ensure_ascii=False) do pedido da 12b)
	@Test
	void ca13_3_o_corpo_e_o_json_dumps_do_python_byte_a_byte() {
		for (JsonNode c : Oraculo13a.linhas("corpo_v1")) {
			@SuppressWarnings("unchecked")
			var pedido = (Map<String, Object>) Oraculo13a.objeto(c.get(0));
			String esperado = c.get(1).asString();
			assertThat(ClienteDoEndpoint.corpoJson(pedido)).isEqualTo(esperado);
		}
		var pedido = PedidosDaEmpresa.pedidoV1();
		@SuppressWarnings("unchecked")
		var cliente = (Map<String, Object>) pedido.get("cliente");
		cliente.put("nome_whatsapp", "Maria Conceição 😀 \"x\"");
		chamar(pedido);
		assertThat(falsa.pedidos().getFirst().texto()).isEqualTo(ClienteDoEndpoint.corpoJson(pedido)).contains("Conceição 😀").contains("\"pedido_id\": \"");
	}

	@Test
	void ca13_3_200_valido_vira_a_decisao_do_contrato_com_http_status_e_duracao() {
		falsa.responderCom(p -> EmpresaFalsa.corpo(EmpresaFalsa.idDoPedido(p), "responder", Map.of("mensagens", List.of("Olá", "tudo bem?"))));
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.acao()).isEqualTo("responder");
		assertThat(r.mensagens()).containsExactly("Olá", "tudo bem?");
		assertThat(r.erro()).isNull();
		assertThat(r.httpStatus()).isEqualTo(200);
		assertThat(r.duracaoMs()).isNotNull();
	}

	// port: test_spec05_endpoint_sombra.py::test_tolerancias_campos_a_mais_motivo_e_mensagem_cliente (o transferir e o nao_responder pelo cliente HTTP)
	@Test
	void ca13_3_transferir_e_nao_responder_chegam_pelo_validar_da_12b() {
		falsa.responderCom(p -> EmpresaFalsa.corpo(EmpresaFalsa.idDoPedido(p), "transferir", Map.of("mensagem_cliente", "Já chamo alguém", "extra", 1)));
		var t = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(t.acao()).isEqualTo("transferir");
		assertThat(t.mensagemCliente()).isEqualTo("Já chamo alguém");
		falsa.responderCom(p -> EmpresaFalsa.corpo(EmpresaFalsa.idDoPedido(p), "nao_responder", Map.of()));
		assertThat(chamar(PedidosDaEmpresa.pedidoV1()).acao()).isEqualTo("nao_responder");
	}

	// --- CA13.4 (a empresa fora do ar que cabe neste contexto) ---

	// port: test_qa_spec05_endpoint.py::test_qa_conexao_fechada_no_meio_vira_conexao (e a spec 05: resposta cortada)
	@Test
	void ca13_4_conexao_fechada_no_meio_da_resposta_da_conexao_sem_nova_tentativa() {
		falsa.cortarNoMeio();
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.erro()).isEqualTo("conexao");
		assertThat(r.acao()).isNull();
		assertThat(falsa.quantos()).as("só ConnectError repete").isEqualTo(1);
		assertThat(esperaDaNovaTentativa.pedidas()).isEmpty();
	}

	// --- CA13.5 ---

	// port: test_spec05_endpoint_sombra.py::test_ca05_6_falhas_viram_erro_sem_excecao_e_sem_nova_tentativa (timeout)
	@Test
	void ca13_5_a_falsa_que_nunca_responde_da_timeout_na_leitura() {
		falsa.silencio();
		long inicio = System.nanoTime();
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.erro()).isEqualTo("timeout");
		assertThat(r.httpStatus()).isNull();
		assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofSeconds(8));
		assertThat(falsa.quantos()).isEqualTo(1);
	}

	// port: test_qa_spec05_endpoint.py::test_qa_gotejamento_nao_renova_o_prazo_total, test_qa_spec05_volta1.py::test_qa_v1_corpo_gotejando_estoura_o_prazo_total
	@Test
	void ca13_5_um_byte_a_cada_pouco_nao_renova_o_prazo_e_da_timeout_no_prazo_total() {
		byte[] corpo = (" ".repeat(60) + "{}").getBytes(StandardCharsets.UTF_8);
		falsa.gotejar(corpo, 1, 300, new int[1]);
		long inicio = System.nanoTime();
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();
		assertThat(r.erro()).isEqualTo("timeout");
		assertThat(ms).as("estourou no prazo total de 4 s, não na leitura de 2 s (cada byte chega em 300 ms)").isBetween(3500L, 9000L);
	}

	// port: test_qa_spec05_volta1.py::test_qa_v1_prazo_total_inclui_a_nova_tentativa_e_a_espera (o prazo que estoura DURANTE a espera: ver EndpointPortaFechadaTest)
	@Test
	void ca13_5_o_prazo_padrao_de_producao_e_300_s_total_e_10_s_de_conexao_e_300_s_de_leitura() {
		var p = PrazosDaEmpresa.PADRAO;
		assertThat(p.total()).isEqualTo(Duration.ofSeconds(300));
		assertThat(p.conexao()).isEqualTo(Duration.ofSeconds(10));
		assertThat(p.leituraSincrono()).isEqualTo(Duration.ofSeconds(300));
		assertThat(p.leituraGateway()).isEqualTo(Duration.ofSeconds(30));
		assertThat(p.auth()).isEqualTo(Duration.ofSeconds(15));
		assertThat(p.integracao()).isEqualTo(Duration.ofSeconds(30));
		assertThat(ClienteDoEndpoint.ESPERA_NOVA_TENTATIVA).isEqualTo(Duration.ofSeconds(5));
		assertThat(ClienteDoEndpoint.LIMITE_CORPO).isEqualTo(256 * 1024);
	}

	// port: test_qa_spec05_volta1.py::test_qa_v1_cancelamento_propaga_e_nao_vira_timeout
	@Test
	void ca13_5_o_cancelamento_propaga_como_interrupcao_nao_vira_timeout_e_aborta_a_conexao() throws Exception {
		falsa.silencio();
		var erro = new AtomicReference<Throwable>();
		var resultado = new AtomicReference<Resultado>();
		var thread = Thread.ofVirtual().unstarted(() -> {
			try {
				resultado.set(chamar(PedidosDaEmpresa.pedidoV1()));
			}
			catch (Throwable t) {
				erro.set(t);
			}
		});
		thread.start();
		esperarAte(() -> falsa.quantos() >= 1, 15);
		long inicio = System.nanoTime();
		thread.interrupt();
		thread.join(Duration.ofSeconds(5));
		assertThat(thread.isAlive()).as("a interrupção aborta o HTTP em curso").isFalse();
		assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofSeconds(3));
		assertThat(erro.get()).as("propaga, não vira Resultado(timeout)").isInstanceOf(CancellationException.class);
		assertThat(resultado.get()).isNull();
		assertThat(esperaDaNovaTentativa.pedidas()).isEmpty();
	}

	// --- CA13.6 ---

	// port: test_spec05_endpoint_sombra.py::test_ca05_6_falhas_viram_erro_sem_excecao_e_sem_nova_tentativa (json_invalido, pedido_id_diferente, fora_do_contrato)
	@ParameterizedTest(name = "ca13_6_corpo {0}")
	@ValueSource(strings = { "isto não é json", "[1,2]", "\"texto\"", "null", "{}", "{\"pedido_id\":\"outro\",\"acao\":\"responder\",\"mensagens\":[\"x\"]}",
			"{\"pedido_id\":\"PID\",\"acao\":\"voar\"}", "{\"pedido_id\":\"PID\",\"acao\":\"responder\",\"mensagens\":[]}",
			"{\"pedido_id\":\"PID\",\"acao\":\"responder\",\"mensagens\":[\"a\",\"b\",\"c\",\"d\"]}", "{\"pedido_id\":\"PID\",\"acao\":\"responder\",\"mensagens\":[\"\\ud800\"]}",
			"", "{\"pedido_id\":\"PID\",\"acao\":\"responder\",\"mensagens\":[\"ok\"]} lixo" })
	void ca13_6_corpo_fora_do_contrato_da_o_erro_e_o_detalhe_do_validar_com_http_200(String corpo) {
		falsa.corpoBruto(corpo);
		var pedido = PedidosDaEmpresa.pedidoV1();
		var r = chamar(pedido);
		var esperado = ContratoDaResposta.validar(corpo.replace("PID", String.valueOf(pedido.get("pedido_id"))).getBytes(StandardCharsets.UTF_8),
				String.valueOf(pedido.get("pedido_id")));
		assertThat(r.erro()).isEqualTo(esperado.erro());
		assertThat(r.detalhe()).isEqualTo(esperado.detalhe());
		assertThat(r.acao()).isEqualTo(esperado.acao());
		assertThat(r.httpStatus()).isEqualTo(200);
		assertThat(falsa.quantos()).isEqualTo(1);
	}

	// port: test_qa_spec05_endpoint.py::test_qa_corpo_no_limite_passa_e_um_byte_acima_vira_resposta_grande
	@Test
	void ca13_6_256_kib_exatos_passam() {
		var pedido = PedidosDaEmpresa.pedidoV1();
		String id = (String) pedido.get("pedido_id");
		String json = EmpresaFalsa.corpo(id, "responder", Map.of());
		byte[] corpo = (json + " ".repeat(256 * 1024 - json.getBytes(StandardCharsets.UTF_8).length)).getBytes(StandardCharsets.UTF_8);
		assertThat(corpo).hasSize(256 * 1024);
		falsa.acao(t -> t.responder(200, corpo));
		var r = chamar(pedido);
		assertThat(r.erro()).isNull();
		assertThat(r.acao()).isEqualTo("responder");
	}

	// port: test_qa_spec05_endpoint.py::test_qa_corpo_no_limite_passa_e_um_byte_acima_vira_resposta_grande, test_qa_spec05_volta1.py::test_qa_v1_leitura_para_no_limite
	@Test
	void ca13_6_um_byte_a_mais_da_resposta_grande_e_a_leitura_para_logo_depois_do_teto() {
		var pedido = PedidosDaEmpresa.pedidoV1();
		String json = EmpresaFalsa.corpo((String) pedido.get("pedido_id"), "responder", Map.of());
		byte[] corpo = (json + " ".repeat(300 * 1024 - json.length())).getBytes(StandardCharsets.UTF_8);
		var pedacos = new int[1];
		falsa.gotejar(corpo, 1024, 2, pedacos);
		var r = chamar(pedido);
		assertThat(r.erro()).isEqualTo("resposta_grande");
		assertThat(r.httpStatus()).isEqualTo(200);
		assertThat(r.acao()).isNull();
		// a falsa em pedaços de 1 KiB entrega no máximo 262 (spec); com socket real, até 8 de folga até ela notar que o cliente fechou
		esperarAte(() -> pedacos[0] > 0, 15);
		dormir(300);
		assertThat(pedacos[0]).isBetween(257, 270);
	}

	@Test
	void ca13_6_um_byte_acima_do_teto_exato_da_resposta_grande() {
		var pedido = PedidosDaEmpresa.pedidoV1();
		byte[] corpo = " ".repeat(256 * 1024 + 1).getBytes(StandardCharsets.UTF_8);
		falsa.acao(t -> t.responder(200, corpo));
		assertThat(chamar(pedido).erro()).isEqualTo("resposta_grande");
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_6_falhas_viram_erro_sem_excecao_e_sem_nova_tentativa (4xx, 5xx, 3xx)
	@ParameterizedTest(name = "ca13_6_status {0}")
	@ValueSource(ints = { 400, 401, 403, 404, 408, 422, 429, 499, 500, 502, 503, 504, 599 })
	void ca13_6_4xx_da_http_4xx_e_5xx_da_http_5xx_sem_ler_o_corpo(int status) {
		var pedacos = new int[1];
		falsa.gotejar(status, "x".repeat(300 * 1024).getBytes(StandardCharsets.UTF_8), 1024, 2, pedacos);
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.erro()).isEqualTo(status < 500 ? "http_4xx" : "http_5xx");
		assertThat(r.httpStatus()).isEqualTo(status);
		assertThat(r.acao()).isNull();
		assertThat(falsa.quantos()).as("sem nova tentativa").isEqualTo(1);
		dormir(100);
		assertThat(pedacos[0]).as("o corpo de um status diferente de 200 nem é lido").isLessThan(60);
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_6_falhas_viram_erro_sem_excecao_e_sem_nova_tentativa (3xx, 1xx, 201)
	@ParameterizedTest(name = "ca13_6_inesperado {0}")
	@ValueSource(ints = { 201, 202, 204, 300, 304 })
	void ca13_6_status_que_nao_e_200_nem_4xx_nem_5xx_da_http_inesperado(int status) {
		falsa.status(status);
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.erro()).isEqualTo("http_inesperado");
		assertThat(r.httpStatus()).isEqualTo(status);
	}

	// port: test_qa_spec05_endpoint.py::test_qa_redirecionamento_nao_e_seguido
	@ParameterizedTest(name = "ca13_6_redirect {0}")
	@ValueSource(ints = { 301, 302, 303, 307, 308 })
	void ca13_6_o_redirecionamento_nao_e_seguido_a_falsa_recebe_um_pedido_so(int status) throws Exception {
		try (var destino = new ServidorFalso(false, null)) {
			destino.acao(t -> t.responder(200, "{}"));
			falsa.redirecionar(status, destino.url() + "/v1/responder");
			var r = chamar(PedidosDaEmpresa.pedidoV1());
			assertThat(r.erro()).isEqualTo("http_inesperado");
			assertThat(r.httpStatus()).isEqualTo(status);
			assertThat(falsa.quantos()).isEqualTo(1);
			assertThat(destino.pedidos()).as("CA13.20: a falsa do destino do Location não recebe nada").isEmpty();
		}
	}

	// --- CA13.7 ---

	// port: test_spec05_endpoint_sombra.py::test_excecao_dentro_do_cliente_http_vira_interno
	@Test
	void ca13_7_excecao_inesperada_vira_interno_com_o_error_so_com_o_tipo_sem_a_mensagem() {
		var pedido = PedidosDaEmpresa.pedidoV1();
		pedido.put("bomba", new BombaComSegredo());
		var r = chamar(pedido);
		assertThat(r.erro()).isEqualTo("interno");
		assertThat(r.httpStatus()).isNull();
		assertThat(falsa.quantos()).isZero();
		String id = (String) pedido.get("pedido_id");
		var erros = log.linhas().stream().filter(l -> l.startsWith("ERROR ")).toList();
		assertThat(erros).anyMatch(l -> Pattern.matches("(?s)ERROR Endpoint da empresa: falha inesperada no pedido " + Pattern.quote(id) + " \\(\\w+\\)", l.split("\n")[0]));
		assertThat(log.tudo()).doesNotContain("SEGREDO-DA-BOMBA").doesNotContain("usuario:senha");
	}

	/** Um valor que explode ao ser serializado, com a URL e um cabeçalho na mensagem: o que o log NÃO pode repetir. */
	public static final class BombaComSegredo {

		public String getValor() {
			throw new IllegalStateException("http://usuario:senha@host.test/base Authorization: Bearer SEGREDO-DA-BOMBA");
		}

		@Override
		public String toString() {
			throw new IllegalStateException("http://usuario:senha@host.test/base Authorization: Bearer SEGREDO-DA-BOMBA");
		}
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_3_request_segue_o_contrato (o log INFO por pedido)
	@Test
	void ca13_7_cada_pedido_grava_o_info_com_o_host_o_http_e_o_resultado_sem_corpo_nem_url() {
		var pedido = PedidosDaEmpresa.pedidoV1();
		String id = (String) pedido.get("pedido_id");
		chamar(pedido);
		assertThat(log.linhas()).anyMatch(l -> Pattern.matches(String.format(PADRAO_INFO, Pattern.quote(id), "200", "responder"), l));
		falsa.status(503);
		var p2 = PedidosDaEmpresa.pedidoV1();
		chamar(p2);
		assertThat(log.linhas()).anyMatch(l -> Pattern.matches(String.format(PADRAO_INFO, Pattern.quote((String) p2.get("pedido_id")), "503", "http_5xx"), l));
		String tudo = log.tudo();
		assertThat(tudo).doesNotContain("/base/v1/responder").doesNotContain("Olá! Já vejo").doesNotContain("\"pedido_id\"");
		falsa.corpoBruto("lixo");
		var p3 = PedidosDaEmpresa.pedidoV1();
		chamar(p3);
		assertThat(log.linhas()).anyMatch(l -> Pattern.matches(String.format(PADRAO_INFO, Pattern.quote((String) p3.get("pedido_id")), "200", "json_invalido"), l));
	}

	@Test
	void ca13_7_nunca_lanca_mesmo_com_pedido_sem_id_ou_vazio() {
		var r = real.chamar(new java.util.HashMap<>(), 5L);
		assertThat(r.erro()).isEqualTo("interno");
	}

	// --- diversos ---

	// port: test_spec05_endpoint_sombra.py::test_ca05_14_no_maximo_concorrencia_pedidos_simultaneos (o cliente HTTP não reaproveita conexão: um pedido, uma conexão)
	@Test
	void ca13_3_pedidos_simultaneos_chegam_todos_com_o_proprio_idempotency_key() {
		int n = 12;
		var futuros = new java.util.ArrayList<CompletableFuture<Resultado>>();
		var ids = new java.util.ArrayList<String>();
		for (int i = 0; i < n; i++) {
			var p = PedidosDaEmpresa.pedidoV1();
			ids.add((String) p.get("pedido_id"));
			futuros.add(chamarEmSegundoPlano(p, 100 + i));
		}
		for (var f : futuros) {
			assertThat(esperarResultado(f).acao()).isEqualTo("responder");
		}
		assertThat(falsa.pedidos().stream().map(p -> p.header("idempotency-key")).toList()).containsExactlyInAnyOrderElementsOf(ids);
	}

	@Test
	void ca13_3_a_url_com_barra_final_chama_base_v1_responder_sem_barra_dobrada() {
		assertThat(clienteEndpoint.url()).isEqualTo(falsa.url() + "/base/v1/responder");
		assertThat(clienteEndpoint.host()).isEqualTo("127.0.0.1");
		assertThat(clienteEndpoint.configurado()).isTrue();
	}
}
