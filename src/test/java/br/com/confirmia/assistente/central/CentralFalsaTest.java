package br.com.confirmia.assistente.central;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.central.CentralFalsa.Resp;

/**
 * A própria {@link CentralFalsa} (CA11a.1, D15): o que os outros testes presumem dela. Sem Spring, sem rede além do loopback.
 * Passa antes e depois da implementação (é o instrumento de medida, não a coisa medida).
 */
class CentralFalsaTest {

	private static final String CRLF = "\r\n";
	private final CentralFalsa central = CentralFalsa.compartilhada();
	private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
		.connectTimeout(Duration.ofSeconds(2)).build();

	@BeforeEach
	void zerar() {
		central.zerar();
	}

	@AfterEach
	void zerarDeNovo() {
		central.zerar();
	}

	private HttpResponse<String> pedir(String metodo, String alvo, String corpo, String... cabecalhos) throws Exception {
		var b = HttpRequest.newBuilder(URI.create(central.url() + alvo)).timeout(Duration.ofSeconds(3));
		for (int i = 0; i < cabecalhos.length; i += 2) {
			b.header(cabecalhos[i], cabecalhos[i + 1]);
		}
		b.method(metodo, corpo == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(corpo));
		return http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
	}

	@Test
	void ca11a_1_escuta_so_no_loopback_em_porta_efemera() {
		assertThat(URI.create(central.url()).getHost()).isEqualTo("127.0.0.1");
		assertThat(central.porta()).isPositive();
		assertThat(CentralFalsa.urlFechada()).startsWith("http://127.0.0.1:");
	}

	@Test
	void ca11a_1_registra_metodo_alvo_cru_cabecalhos_e_bytes_do_corpo() throws Exception {
		pedir("POST", "/api/v1/integracao/lancamentos?busca=caf%C3%A9+x%2A~", "{\"a\":\"ç\"}", "Authorization",
				"Bearer " + CentralFalsa.TOKEN, "Idempotency-Key", "K:1", "Content-Type", "application/json");
		var p = central.pedidos().getFirst();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.alvo()).isEqualTo("/api/v1/integracao/lancamentos?busca=caf%C3%A9+x%2A~");
		assertThat(p.caminho()).isEqualTo("/api/v1/integracao/lancamentos");
		assertThat(p.query()).isEqualTo("busca=caf%C3%A9+x%2A~");
		assertThat(p.params()).containsEntry("busca", "café x*~");
		assertThat(p.header("authorization")).isEqualTo("Bearer " + CentralFalsa.TOKEN);
		assertThat(p.chave()).isEqualTo("K:1");
		assertThat(p.corpo()).isEqualTo("{\"a\":\"ç\"}".getBytes(StandardCharsets.UTF_8));
		assertThat(p.relativo()).isEqualTo("/lancamentos");
	}

	@Test
	void ca11a_1_o_roteiro_vale_em_ordem_e_depois_o_padrao() throws Exception {
		central.roteiro(Resp.json(422, Map.of("erro", "x")), Resp.texto(503, "fora"));
		assertThat(pedir("GET", "/api/v1/integracao/resumo", null).statusCode()).isEqualTo(422);
		var segundo = pedir("GET", "/api/v1/integracao/resumo", null);
		assertThat(segundo.statusCode()).isEqualTo(503);
		assertThat(segundo.body()).isEqualTo("fora");
		var terceiro = pedir("GET", "/api/v1/integracao/resumo", null);
		assertThat(terceiro.statusCode()).isEqualTo(200);
		assertThat(terceiro.body()).contains("Resumo: saldo");
	}

	/** O que um cliente cru le do loopback: tudo ate o servidor fechar (ou 3 s). */
	private byte[] lerCru() throws Exception {
		try (var s = new java.net.Socket(java.net.InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 }), central.porta())) {
			s.setSoTimeout(3000);
			s.getOutputStream().write(("GET /api/v1/integracao/resumo HTTP/1.1" + CRLF + "Host: x" + CRLF + CRLF).getBytes(StandardCharsets.ISO_8859_1));
			s.getOutputStream().flush();
			return s.getInputStream().readAllBytes();
		}
	}

	@Test
	void ca11a_1_fechar_sem_responder_le_o_pedido_e_fecha_sem_escrever_nada() throws Exception {
		central.roteiro(Resp.fechar());
		assertThat(lerCru()).isEmpty();
		assertThat(central.pedidos()).hasSize(1);
	}

	@Test
	void ca11a_1_linha_de_status_invalida_escreve_lixo_no_lugar_do_http() throws Exception {
		central.roteiro(Resp.lixo());
		assertThat(new String(lerCru(), StandardCharsets.ISO_8859_1)).startsWith("ISTO-NAO-E-HTTP");
	}

	@Test
	void ca11a_1_corpo_cortado_promete_1000_bytes_e_entrega_menos() throws Exception {
		central.roteiro(Resp.corpoCortado());
		String tudo = new String(lerCru(), StandardCharsets.ISO_8859_1);
		assertThat(tudo).startsWith("HTTP/1.1 200").contains("Content-Length: 1000");
		assertThat(tudo.substring(tudo.indexOf(CRLF + CRLF) + 4).length()).isLessThan(1000);
	}

	@Test
	void ca11a_1_silencio_estoura_o_timeout_de_leitura_e_zerar_solta_a_thread() {
		central.roteiro(Resp.silencio());
		assertThatThrownBy(() -> http.send(HttpRequest.newBuilder(URI.create(central.url() + "/api/v1/integracao/resumo"))
			.timeout(Duration.ofMillis(300)).GET().build(), HttpResponse.BodyHandlers.ofString()))
			.isInstanceOf(java.net.http.HttpTimeoutException.class);
	}

	@Test
	void ca11a_1_aposDormir_atrasa_a_resposta() throws Exception {
		central.roteiro(Resp.json(200, Map.of("ok", true)).aposDormir(250));
		long t0 = System.nanoTime();
		pedir("GET", "/api/v1/integracao/catalogo", null);
		assertThat((System.nanoTime() - t0) / 1_000_000).isGreaterThanOrEqualTo(240);
	}

	@Test
	void ca11a_1_rn91_replay_e_409_chave_reutilizada_com_original_e_desfazer_ultimo() throws Exception {
		central.simularRegistros(true);
		var a = pedir("POST", "/api/v1/integracao/lancamentos", "{\"valor\":\"1\"}", "Idempotency-Key", "M:1");
		assertThat(a.statusCode()).isEqualTo(200);
		var replay = pedir("POST", "/api/v1/integracao/lancamentos", "{\"valor\":\"1\"}", "Idempotency-Key", "M:1");
		assertThat(replay.statusCode()).isEqualTo(200);
		assertThat(replay.headers().firstValue("Idempotent-Replay")).contains("true");
		assertThat(replay.body()).isEqualTo(a.body());
		var conflito = pedir("POST", "/api/v1/integracao/lancamentos", "{\"valor\":\"2\"}", "Idempotency-Key", "M:1");
		assertThat(conflito.statusCode()).isEqualTo(409);
		assertThat(conflito.body()).contains("chave_reutilizada").contains("original");
		var d1 = pedir("POST", "/api/v1/integracao/desfazer-ultimo", null);
		assertThat(d1.statusCode()).isEqualTo(200);
		assertThat(d1.body()).contains("\"jaDesfeito\":false");
		assertThat(pedir("POST", "/api/v1/integracao/desfazer-ultimo", null).statusCode()).isEqualTo(422);
		var ja = pedir("DELETE", "/api/v1/integracao/registros/M%3A1", null);
		assertThat(ja.body()).contains("\"jaDesfeito\":true");
	}

	@Test
	void ca11a_1_o_eco_devolve_caminho_e_query_decodificados() throws Exception {
		var r = pedir("GET", "/api/v1/integracao/lancamentos?busca=a+b%2Bc&ano=2026", null);
		var json = tools.jackson.databind.json.JsonMapper.builder().build().readTree(r.body());
		assertThat(json.get("caminho").asString()).isEqualTo("/api/v1/integracao/lancamentos");
		assertThat(json.get("query").get("busca").asString()).isEqualTo("a b+c");
		assertThat(json.get("query").get("ano").asString()).isEqualTo("2026");
		assertThat(json.get("total").asDouble()).isEqualTo(1234.5);
	}

	@Test
	void ca11a_1_bytes_crus_do_corpo_chegam_sem_mexer() throws Exception {
		byte[] bom = { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF, '{', '}' };
		central.roteiro(Resp.jsonCru(200, bom));
		var r = http.send(HttpRequest.newBuilder(URI.create(central.url() + "/api/v1/integracao/resumo")).GET().build(),
				HttpResponse.BodyHandlers.ofByteArray());
		assertThat(r.body()).isEqualTo(bom);
	}

	// spec 11c (D4, escopo): a Central falsa responde a PUT, PATCH e DELETE em caminhos com id, com a mesma resposta de escrita do POST
	@Test
	void ca11c_1_responde_a_put_patch_e_delete_em_caminhos_com_id_e_registra_o_metodo() throws Exception {
		var patch = pedir("PATCH", "/api/v1/integracao/lancamentos/12", "{\"valor\":\"1\"}", "Idempotency-Key", "M:1", "Content-Type", "application/json");
		var put = pedir("PUT", "/api/v1/integracao/saldos-manuais", "{\"ativo\":\"CDB\"}", "Idempotency-Key", "M:2", "Content-Type", "application/json");
		var excluir = pedir("DELETE", "/api/v1/integracao/movimentacoes/31", null, "Idempotency-Key", "M:3");
		assertThat(patch.statusCode()).isEqualTo(200);
		assertThat(put.statusCode()).isEqualTo(200);
		assertThat(excluir.statusCode()).isEqualTo(200);
		assertThat(patch.body()).contains("\"descricao\"").contains("\"chave\":\"M:1\"");
		assertThat(central.pedidos().stream().map(CentralFalsa.Pedido::metodo).toList()).containsExactly("PATCH", "PUT", "DELETE");
		assertThat(central.pedidos().get(2).corpo()).isEmpty();
		assertThat(central.pedidos().get(2).temHeader("content-type")).isFalse();
		assertThat(central.chaves()).containsExactly("M:1", "M:2", "M:3");
	}

	@Test
	void ca11c_1_com_a_simulacao_o_replay_e_o_409_valem_tambem_para_put_patch_e_delete_e_o_metodo_entra_na_assinatura() throws Exception {
		central.simularRegistros(true);
		var a = pedir("PATCH", "/api/v1/integracao/lancamentos/12", "{\"valor\":\"1\"}", "Idempotency-Key", "K:1");
		var replay = pedir("PATCH", "/api/v1/integracao/lancamentos/12", "{\"valor\":\"1\"}", "Idempotency-Key", "K:1");
		assertThat(replay.headers().firstValue("Idempotent-Replay")).hasValue("true");
		assertThat(replay.body()).isEqualTo(a.body());
		var outroMetodo = pedir("PUT", "/api/v1/integracao/lancamentos/12", "{\"valor\":\"1\"}", "Idempotency-Key", "K:1");
		assertThat(outroMetodo.statusCode()).isEqualTo(409);
		assertThat(outroMetodo.body()).contains("chave_reutilizada");
	}
}
