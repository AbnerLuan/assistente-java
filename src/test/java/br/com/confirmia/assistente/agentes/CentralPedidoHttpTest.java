package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import br.com.confirmia.assistente.central.CentralFalsa.Resp;
import tools.jackson.databind.JsonNode;

/**
 * CA11a.4 (D4): o pedido HTTP: método, URL, cabeçalhos, corpo exato em UTF-8, query no quote_plus do Python, caminho do
 * desfazer sem recodificar, um pedido por chamada (sem retry) e sem seguir redirect.
 */
@Timeout(180)
class CentralPedidoHttpTest extends BaseDaCentral {

	// port: test_requisicao_tem_bearer_e_url_certa, CA11a.4 (corpo exato)
	@Test
	void ca11a_4_central_lancar_faz_o_post_exato_com_bearer_chave_e_corpo_em_utf8() throws Exception {
		String mensagem = mid("PEDIDO");
		var saidas = emTurno(mensagem, () -> exec("central_lancar",
				entrada("tipo", "DESPESA", "valor", "45,90", "categoria", "Mercado", "descricao", "Pão ☕")));
		assertThat(saidas.getFirst()).isEqualTo("Lançado na Central: Despesa R$ 45,90 em Mercado. Chave (para central_desfazer): " + mensagem + ":1");
		assertThat(central.pedidos()).hasSize(1);
		var p = primeiroPedido();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.alvo()).isEqualTo("/api/v1/integracao/lancamentos");
		assertThat(p.header("Authorization")).isEqualTo("Bearer tok-sintetico-central-0001");
		assertThat(p.header("Idempotency-Key")).isEqualTo(mensagem + ":1");
		assertThat(p.header("Content-Type")).isEqualTo("application/json");
		byte[] esperado = "{\"tipo\":\"DESPESA\",\"valor\":\"45.9\",\"categoria\":\"Mercado\",\"descricao\":\"Pão ☕\"}"
			.getBytes(StandardCharsets.UTF_8);
		assertThat(p.corpo()).isEqualTo(esperado);
		assertThat(p.header("Content-Length")).isEqualTo(String.valueOf(esperado.length));
		assertThat(p.temHeader("expect")).isFalse();
		assertThat(p.temHeader("x-dry-run")).as("X-Dry-Run (RN-95): o Python nao usa").isFalse();
	}

	@Test
	void ca11a_4_o_corpo_leva_o_pedido_na_ordem_dos_argumentos_do_modelo_e_o_tipo_json_preservado() throws Exception {
		exec("central_refeicao", entrada("data", "2026-10-18", "seguiuDieta", true, "descricao", "x", "kcal", "500"));
		exec("central_refeicao", entrada("kcal", 500.0));
		exec("central_refeicao", entrada("kcal", new java.math.BigInteger("1000000000000000000000000000001")));
		assertThat(pedido(0).texto()).isEqualTo("{\"data\":\"2026-10-18\",\"seguiuDieta\":true,\"descricao\":\"x\",\"kcal\":\"500\"}");
		assertThat(pedido(1).texto()).isEqualTo("{\"kcal\":500.0}");
		assertThat(pedido(2).texto()).isEqualTo("{\"kcal\":1000000000000000000000000000001}");
	}

	// port: test_unicode_e_texto_enorme_no_corpo
	@Test
	void ca11a_4_unicode_controle_e_texto_enorme_chegam_iguais() throws Exception {
		String desc = "Açaí 😀 שלום \u0000 " + "x".repeat(50_000);
		exec("central_lancar", entrada("tipo", "DESPESA", "valor", "10", "descricao", desc));
		JsonNode corpo = primeiroPedido().json();
		assertThat(corpo.get("descricao").asString()).isEqualTo(desc);
		assertThat(primeiroPedido().corpo().length).isGreaterThan(50_000);
	}

	@Test
	void ca11a_4_aspas_barra_e_controles_saem_escapados_como_o_json_dumps_do_python() throws Exception {
		exec("central_lancar", entrada("tipo", "DESPESA", "valor", "10", "descricao",
				"a\"b\\c\nd\te\r\b\f\u001f\u007f 😀"));
		assertThat(primeiroPedido().texto())
			.isEqualTo("{\"tipo\":\"DESPESA\",\"valor\":\"10\",\"descricao\":\"a\\\"b\\\\c\\nd\\te\\r\\b\\f\\u001f\u007f 😀\"}");
	}

	// port: CA11a.4 (busca no quote_plus do Python)
	@Test
	void ca11a_4_a_busca_vai_na_query_no_quote_plus_do_python() throws Exception {
		exec("central_lancamentos", entrada("busca", "café & ç+/ x*~"));
		var p = primeiroPedido();
		assertThat(p.metodo()).isEqualTo("GET");
		assertThat(p.alvo()).isEqualTo("/api/v1/integracao/lancamentos?busca=caf%C3%A9+%26+%C3%A7%2B%2F+x%2A~");
		assertThat(p.corpo()).isEmpty();
		assertThat(p.temHeader("content-length")).isFalse();
		assertThat(p.temHeader("content-type")).isFalse();
		assertThat(p.temHeader("idempotency-key")).isFalse();
		assertThat(p.temHeader("transfer-encoding")).isFalse();
	}

	static Stream<Arguments> tabelaDeUrls() {
		var l = new java.util.ArrayList<Arguments>();
		int i = 0;
		for (JsonNode c : CasosDoPythonUrls.tabela()) {
			l.add(Arguments.of(String.format("%03d", i++), c));
		}
		return l.stream();
	}

	// contra a tabela gerada no Python 3.13: quote_plus (busca) e quote com "." trocado por %2E (chave do desfazer)
	@ParameterizedTest(name = "{0}")
	@MethodSource("tabelaDeUrls")
	void ca11a_4_quote_plus_e_quote_batem_com_a_tabela_do_python(String indice, JsonNode caso) throws Exception {
		String entrada = caso.get("entrada").asString();
		if (!caso.get("quote_plus_busca").isNull()) {
			exec("central_lancamentos", entrada("busca", entrada));
			assertThat(ultimoPedido().query()).as("busca %s", entrada).isEqualTo(caso.get("quote_plus_busca").asString());
		}
		if (!caso.get("segmento").isNull()) {
			exec("central_desfazer", entrada("chave", entrada));
			var p = ultimoPedido();
			assertThat(p.metodo()).isEqualTo("DELETE");
			assertThat(p.alvo()).as("chave %s", entrada).isEqualTo("/api/v1/integracao/registros/" + caso.get("segmento").asString());
		}
	}

	// port: test_desfazer_sem_chave_vai_no_ultimo, CA11a.4 (Content-Length 0 e sem Content-Type)
	@Test
	void ca11a_4_desfazer_ultimo_e_post_sem_corpo_com_content_length_zero_e_sem_content_type() throws Exception {
		for (Object chave : new Object[] { null, "", "   " }) {
			central.zerar();
			var a = entrada();
			if (chave != null) {
				a.put("chave", chave);
			}
			exec("central_desfazer", a);
			var p = primeiroPedido();
			assertThat(p.metodo()).isEqualTo("POST");
			assertThat(p.alvo()).isEqualTo("/api/v1/integracao/desfazer-ultimo");
			assertThat(p.header("Content-Length")).isEqualTo("0");
			assertThat(p.temHeader("Content-Type")).isFalse();
			assertThat(p.temHeader("Idempotency-Key")).isFalse();
			assertThat(p.corpo()).isEmpty();
			assertThat(p.header("Authorization")).isEqualTo("Bearer " + TOKEN);
		}
	}

	@Test
	void ca11a_4_delete_e_get_nao_levam_corpo_nem_content_length() throws Exception {
		exec("central_desfazer", entrada("chave", "K:1"));
		exec("central_resumo");
		exec("central_catalogo");
		assertThat(central.pedidos()).hasSize(3);
		for (var p : central.pedidos()) {
			assertThat(p.temHeader("content-length")).as(p.metodo() + " " + p.alvo()).isFalse();
			assertThat(p.temHeader("content-type")).isFalse();
			assertThat(p.corpo()).isEmpty();
		}
	}

	@Test
	void ca11a_4_idempotency_key_so_nas_escritas_e_nunca_nas_leituras_nem_no_desfazer() throws Exception {
		String m = mid("IK");
		emTurno(m, () -> exec("central_resumo"), lancar(), desfazer(), () -> exec("central_catalogo"),
				() -> exec("central_peso", args("central_peso")), () -> exec("central_desfazer", entrada("chave", "K")));
		assertThat(central.chaves()).containsExactly(null, m + ":1", null, null, m + ":2", null);
	}

	// CA11a.4: "a falsa respondendo 302 nao e seguida (um pedido so)"
	@Test
	void ca11a_4_302_nao_e_seguido_e_so_um_pedido_sai() {
		central.roteiro(Resp.vazio(302).com("Location", central.url() + PREFIXO + "/outro"));
		Exception e = falha("central_lancar", args("central_lancar"));
		assertThat(e.getMessage()).isEqualTo("A Central respondeu com redirecionamento (HTTP 302); nada foi feito. Confira CENTRAL_URL.");
		assertThat(ehIncerto(e)).as("redirect nunca vira incerto, nem em escrita").isFalse();
		assertThat(central.pedidos()).hasSize(1);
	}

	// CA11a.4: nenhum caso faz mais de um pedido por chamada (sem retry)
	@ParameterizedTest
	@MethodSource("falhasQueTentariamDeNovo")
	void ca11a_4_sem_retry_automatico_um_pedido_por_chamada_mesmo_na_falha(String rotulo, Resp resposta, String ferramenta) {
		central.roteiro(resposta);
		var e = falha(ferramenta, args(ferramenta));
		assertThat(e).isNotNull();
		assertThat(central.pedidos()).as(rotulo).hasSize(1);
	}

	static Stream<Arguments> falhasQueTentariamDeNovo() {
		return Stream.of(Arguments.of("500 em escrita", Resp.json(500, "{}"), "central_lancar"),
				Arguments.of("503 em leitura", Resp.texto(503, "x"), "central_resumo"),
				Arguments.of("fechou sem responder", Resp.fechar(), "central_peso"),
				Arguments.of("fechou sem responder (leitura)", Resp.fechar(), "central_catalogo"),
				Arguments.of("linha de status invalida", Resp.lixo(), "central_estudo"),
				Arguments.of("corpo cortado", Resp.corpoCortado(), "central_refeicao"),
				Arguments.of("429", Resp.json(429, "{\"erro\":\"limite_excedido\"}"), "central_treino"),
				Arguments.of("502 leitura", Resp.texto(502, "bad"), "central_compras"));
	}

	@Test
	void ca11a_4_o_corpo_da_resposta_pode_vir_com_content_type_qualquer() throws Exception {
		central.roteiro(Resp.bytes(200, "text/plain", "{\"descricao\":\"ok\",\"chave\":\"k\"}".getBytes(StandardCharsets.UTF_8)));
		assertThat(exec("central_lancar", args("central_lancar"))).startsWith("Lançado na Central: ok.");
		central.roteiro(Resp.bytes(200, null, "{\"texto\":\"sem tipo\"}".getBytes(StandardCharsets.UTF_8)));
		assertThat(exec("central_resumo")).isEqualTo("sem tipo");
	}

	static class CasosDoPythonUrls {

		static JsonNode tabela() {
			try (var in = CasosDoPythonUrls.class.getResourceAsStream("/central/urls-python.json")) {
				return ServidorLoopback.JSON.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
			}
			catch (IOException erro) {
				throw new IllegalStateException(erro);
			}
		}
	}
}
