package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.agentes.AnthropicFalsa.Resposta;
import br.com.confirmia.assistente.base.teste.Propaga;
import tools.jackson.databind.JsonNode;

/**
 * Prova dos próprios servidores falsos da spec 10 (D15), sem Spring: roteiro por modelo, resposta padrão, chave exigida, usage,
 * cabeçalhos de erro, silêncio, conexão derrubada e retenção. Um falso defeituoso enganaria quem implementar o cérebro.
 */
@Timeout(60)
class FalsasDoCerebroTest {

	private final AnthropicFalsa claude = AnthropicFalsa.compartilhada();
	private final ServicoDoCerebro servico = ServicoDoCerebro.compartilhado();
	private final TranscritorFalso transcritor = TranscritorFalso.compartilhado();
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

	@BeforeEach
	void zerar() {
		claude.zerar();
		servico.zerar();
		transcritor.zerar();
	}

	@AfterEach
	void soltar() {
		claude.zerar();
		servico.zerar();
	}

	private HttpResponse<String> postar(String base, String caminho, String corpo, String chave, Duration prazo) throws Exception {
		var b = HttpRequest.newBuilder(URI.create(base + caminho)).timeout(prazo).header("content-type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(corpo));
		if (chave != null) {
			b.header("x-api-key", chave);
		}
		return http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
	}

	private HttpResponse<String> mensagens(String modelo, String chave) throws Exception {
		return postar(claude.url(), "/v1/messages", "{\"model\":\"" + modelo + "\",\"messages\":[]}", chave, Duration.ofSeconds(5));
	}

	private static JsonNode j(String json) {
		return ServidorLoopback.JSON.readTree(json);
	}

	@Test
	void anthropic_so_escuta_no_loopback_e_exige_a_chave() throws Exception {
		assertThat(URI.create(claude.url()).getHost()).isEqualTo("127.0.0.1");
		assertThat(mensagens("claude-sonnet-5", null).statusCode()).isEqualTo(401);
		assertThat(mensagens("claude-sonnet-5", "outra").statusCode()).isEqualTo(401);
		assertThat(claude.semChave()).hasSize(2);
		claude.zerar();
		assertThat(mensagens("claude-sonnet-5", AnthropicFalsa.CHAVE).statusCode()).isEqualTo(200);
		assertThat(claude.semChave()).isEmpty();
	}

	@Test
	void anthropic_sem_roteiro_responde_o_padrao_e_nada_para_o_haiku() throws Exception {
		var r = j(mensagens("claude-sonnet-5", AnthropicFalsa.CHAVE).body());
		assertThat(r.get("content").get(0).get("text").asString()).isEqualTo("resposta do agente");
		assertThat(r.get("stop_reason").asString()).isEqualTo("end_turn");
		assertThat(r.get("usage").get("input_tokens").asInt()).isEqualTo(10);
		assertThat(r.get("usage").get("output_tokens").asInt()).isEqualTo(5);
		var h = j(mensagens(AnthropicFalsa.HAIKU, AnthropicFalsa.CHAVE).body());
		assertThat(h.get("content").get(0).get("text").asString()).isEqualTo("NADA");
	}

	@Test
	void anthropic_roteiro_e_uma_fila_por_modelo_e_volta_ao_padrao_depois() throws Exception {
		claude.roteiro("claude-sonnet-5", Resposta.texto("um"), Resposta.ferramenta("t1", "listar_lembretes", Map.of()),
				Resposta.texto("tres", "pause_turn").comUso(1, 2, 3, 4, 5));
		claude.roteiro(AnthropicFalsa.HAIKU, Resposta.texto("fato"));
		assertThat(j(mensagens("claude-sonnet-5", AnthropicFalsa.CHAVE).body()).get("content").get(0).get("text").asString()).isEqualTo("um");
		var tool = j(mensagens("claude-sonnet-5", AnthropicFalsa.CHAVE).body());
		assertThat(tool.get("stop_reason").asString()).isEqualTo("tool_use");
		assertThat(tool.get("content").get(0).toString()).isEqualTo("{\"type\":\"tool_use\",\"id\":\"t1\",\"name\":\"listar_lembretes\",\"input\":{}}");
		var terceira = j(mensagens("claude-sonnet-5", AnthropicFalsa.CHAVE).body());
		assertThat(terceira.get("stop_reason").asString()).isEqualTo("pause_turn");
		assertThat(terceira.get("usage").toString()).isEqualTo(
				"{\"input_tokens\":1,\"cache_read_input_tokens\":2,\"cache_creation_input_tokens\":3,\"output_tokens\":4,\"server_tool_use\":{\"web_search_requests\":5}}");
		assertThat(j(mensagens("claude-sonnet-5", AnthropicFalsa.CHAVE).body()).get("content").get(0).get("text").asString())
				.isEqualTo("resposta do agente");
		assertThat(j(mensagens(AnthropicFalsa.HAIKU, AnthropicFalsa.CHAVE).body()).get("content").get(0).get("text").asString()).isEqualTo("fato");
		assertThat(claude.pedidos()).hasSize(5);
		assertThat(claude.doHaiku()).hasSize(1);
		assertThat(claude.doAgente()).hasSize(4);
	}

	@Test
	void anthropic_erro_com_cabecalhos_corpo_cru_e_regra_dinamica() throws Exception {
		claude.roteiro("m", Resposta.erro(429, "rate_limit_error").comCabecalho("retry-after", "2"), Resposta.corpoCru(200, "<html>"));
		var erro = mensagens("m", AnthropicFalsa.CHAVE);
		assertThat(erro.statusCode()).isEqualTo(429);
		assertThat(erro.headers().firstValue("retry-after")).contains("2");
		assertThat(erro.body()).contains(AnthropicFalsa.CORPO_DO_ERRO).contains("rate_limit_error");
		assertThat(mensagens("m", AnthropicFalsa.CHAVE).body()).isEqualTo("<html>");
		claude.regra(p -> Resposta.texto("da regra"));
		assertThat(j(mensagens("m", AnthropicFalsa.CHAVE).body()).get("content").get(0).get("text").asString()).isEqualTo("da regra");
	}

	@Test
	void anthropic_silencio_estoura_o_prazo_e_derrubar_corta_a_conexao() {
		claude.roteiro("m", Resposta.silencio());
		assertThatThrownBy(() -> postar(claude.url(), "/v1/messages", "{\"model\":\"m\"}", AnthropicFalsa.CHAVE, Duration.ofMillis(500)))
				.isInstanceOf(java.net.http.HttpTimeoutException.class);
		claude.roteiro("m", Resposta.derrubar());
		assertThatThrownBy(() -> postar(claude.url(), "/v1/messages", "{\"model\":\"m\"}", AnthropicFalsa.CHAVE, Duration.ofSeconds(3)))
				.isInstanceOf(IOException.class);
	}

	@Test
	void anthropic_retencao_segura_o_pedido_ate_liberar_e_conta_a_simultaneidade() throws Exception {
		var retencao = claude.segurar(p -> true);
		var f1 = java.util.concurrent.CompletableFuture.supplyAsync(Propaga.supply(() -> {
			try {
				return mensagens("m", AnthropicFalsa.CHAVE).statusCode();
			}
			catch (Exception erro) {
				throw new IllegalStateException(erro);
			}
		}), c -> Thread.ofVirtual().start(Propaga.run(c)));
		var f2 = java.util.concurrent.CompletableFuture.supplyAsync(Propaga.supply(() -> {
			try {
				return mensagens("m", AnthropicFalsa.CHAVE).statusCode();
			}
			catch (Exception erro) {
				throw new IllegalStateException(erro);
			}
		}), c -> Thread.ofVirtual().start(Propaga.run(c)));
		assertThat(retencao.aguardarEntradas(2)).isTrue();
		assertThat(f1.isDone()).isFalse();
		assertThat(claude.maximoSimultaneo()).isGreaterThanOrEqualTo(2);
		retencao.liberar();
		assertThat(f1.get(5, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(200);
		assertThat(f2.get(5, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(200);
	}

	@Test
	void anthropic_rota_estranha_fica_registrada_e_nao_conta_como_pedido() throws Exception {
		var r = http.send(HttpRequest.newBuilder(URI.create(claude.url() + "/v1/models")).GET().build(), HttpResponse.BodyHandlers.ofString());
		assertThat(r.statusCode()).isEqualTo(404);
		assertThat(claude.estranhas()).containsExactly("GET /v1/models");
		assertThat(claude.pedidos()).isEmpty();
	}

	@Test
	void servico_responde_pelo_modo_registra_cabecalhos_e_segura() throws Exception {
		servico.responder(200, "{\"reply\":\"oi\"}");
		var r = postar(servico.base(), "/hook", "{\"a\":1}", null, Duration.ofSeconds(3));
		assertThat(r.body()).isEqualTo("{\"reply\":\"oi\"}");
		assertThat(servico.pedidos()).hasSize(1);
		assertThat(servico.pedidos().getFirst().caminho()).isEqualTo("/hook");
		servico.redirecionar();
		assertThat(postar(servico.base(), "/hook", "{}", null, Duration.ofSeconds(3)).statusCode()).isEqualTo(302);
		servico.responderVazio(204);
		assertThat(postar(servico.base(), "/hook", "{}", null, Duration.ofSeconds(3)).statusCode()).isEqualTo(204);
		servico.segurar();
		var f = java.util.concurrent.CompletableFuture.supplyAsync(Propaga.supply(() -> {
			try {
				return postar(servico.base(), "/hook", "{}", null, Duration.ofSeconds(20)).statusCode();
			}
			catch (Exception erro) {
				throw new IllegalStateException(erro);
			}
		}), c -> Thread.ofVirtual().start(Propaga.run(c)));
		assertThat(servico.aguardarEntrada(4)).isTrue();
		assertThat(f.isDone()).isFalse();
		servico.liberar();
		assertThat(f.get(5, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(204);
		assertThat(ServicoDoCerebro.SEGREDO_DO_CABECALHO).startsWith("Bearer ");
	}

	@Test
	void transcritor_devolve_o_texto_e_registra_os_bytes() throws Exception {
		transcritor.devolver("olá mundo");
		byte[] audio = {1, 2, 3, (byte) 0xff};
		var r = http.send(HttpRequest.newBuilder(URI.create(transcritor.url() + "/transcrever"))
				.header("content-type", "application/octet-stream").POST(HttpRequest.BodyPublishers.ofByteArray(audio)).build(),
				HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		assertThat(j(r.body()).get("texto").asString()).isEqualTo("olá mundo");
		assertThat(transcritor.pedidos().getFirst().corpo()).isEqualTo(audio);
		var saude = http.send(HttpRequest.newBuilder(URI.create(transcritor.url() + "/saude")).GET().build(), HttpResponse.BodyHandlers.ofString());
		assertThat(saude.statusCode()).isEqualTo(200);
		assertThat(transcritor.pedidos()).hasSize(1);
		assertThat(List.of(URI.create(transcritor.url()).getHost(), URI.create(servico.base()).getHost())).containsOnly("127.0.0.1");
	}

	@Test
	void url_fechada_e_uma_porta_em_que_ninguem_escuta() {
		String url = ServidorLoopback.urlFechada();
		assertThatThrownBy(() -> http.send(HttpRequest.newBuilder(URI.create(url + "/x")).GET().build(), HttpResponse.BodyHandlers.ofString()))
				.isInstanceOf(java.net.ConnectException.class);
	}
}
