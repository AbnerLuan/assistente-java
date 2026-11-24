package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Tomcat real (RANDOM_PORT, cliente HTTP de verdade em 127.0.0.1), porque o MockMvc não reproduz o multipart nem o
 * tratamento de ';' no caminho. Python (Starlette): o corpo é lido cru, qualquer Content-Type; o token é o texto
 * inteiro do segmento, inclusive ";x" (CA03.1, CA03.2, CA03.14).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ContentTypeEPontoEVirgulaTest extends BaseDoReceptor {

	private static final HttpClient CLIENTE = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

	@LocalServerPort
	int porta;

	private HttpResponse<String> enviar(String caminho, String contentType, String corpo) throws Exception {
		var b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + caminho))
				.timeout(Duration.ofSeconds(20))
				.POST(HttpRequest.BodyPublishers.ofString(corpo, StandardCharsets.UTF_8));
		if (contentType != null) {
			b.header("Content-Type", contentType);
		}
		return CLIENTE.send(b.build(), HttpResponse.BodyHandlers.ofString());
	}

	private String corpoJson(String id) {
		return json(payload(JID, id, "oi"));
	}

	private void processou() {
		assertThat(aguardar(() -> !destino().recebidas.isEmpty(), 10_000)).as("processou a mensagem").isTrue();
	}

	private void recusou(HttpResponse<String> r) {
		assertThat(r.statusCode()).as(r.body()).isEqualTo(401);
		assertThat(r.body().replace(" ", "")).isEqualTo("{\"ok\":false}");
		nadaProcessado();
		assertThat(contar("webhook_evento")).isZero();
	}

	// ---------- multipart/form-data ----------

	@Test
	void ca03_2_multipart_sem_boundary_com_token_certo_da_200_e_processa() throws Exception {
		prepararEntrega(JID);
		var r = enviar(url(principal()), "multipart/form-data", corpoJson("MP1"));
		assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
		assertThat(r.body().replace(" ", "")).isEqualTo("{\"ok\":true}");
		processou();
	}

	@Test
	void ca03_2_multipart_com_boundary_com_token_certo_da_200_e_processa() throws Exception {
		prepararEntrega(JID);
		var r = enviar(url(principal()), "multipart/form-data; boundary=----abc123", corpoJson("MP2"));
		assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
		assertThat(r.body().replace(" ", "")).isEqualTo("{\"ok\":true}");
		processou();
	}

	@Test
	void ca03_1_multipart_com_token_errado_da_401_ok_false_e_nao_processa() throws Exception {
		prepararEntrega(JID);
		for (String tipo : List.of("multipart/form-data", "multipart/form-data; boundary=----abc123")) {
			recusou(enviar("/webhook/evolution/" + principal() + "/errado", tipo, corpoJson("MP3")));
		}
	}

	// ---------- ';' no caminho ----------

	@Test
	void ca03_14_ponto_e_virgula_depois_do_token_certo_da_401_e_nao_processa() throws Exception {
		prepararEntrega(JID);
		recusou(enviar(url(principal()) + ";x", "application/json", corpoJson("PV1")));
	}

	@Test
	void ca03_14_ponto_e_virgula_depois_da_instancia_da_401_e_nao_processa() throws Exception {
		prepararEntrega(JID);
		String p = principal();
		recusou(enviar("/webhook/evolution/" + p + ";x/" + token(p), "application/json", corpoJson("PV2")));
	}

	@Test
	void ca03_14_ponto_e_virgula_antes_da_instancia_da_401_e_nao_processa() throws Exception {
		prepararEntrega(JID);
		String p = principal();
		recusou(enviar("/webhook/evolution/;x" + p + "/" + token(p), "application/json", corpoJson("PV3")));
	}

	@Test
	void ca03_14_ponto_e_virgula_no_token_com_parametro_de_caminho_estilo_matriz_da_401() throws Exception {
		prepararEntrega(JID);
		recusou(enviar(url(principal()) + ";jsessionid=abc", "application/json", corpoJson("PV4")));
	}
}
