package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * CA13.15, CA13.16 e CA13.19 por um cliente HTTP CRU contra a porta aleatória (D13): o que o MockMvc não reproduz (cabeçalhos repetidos,
 * bytes não-ASCII no cabeçalho e no caminho, {@code %00}, {@code ;}, corpo de 2 MiB, {@code form-urlencoded} lido cru, corpo que não é
 * lido sem o token, e o 404/405 do Starlette no lugar do 400 do firewall estrito).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Timeout(180)
class CallbackHttpRealTest extends BaseDoGateway {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		gateway(registro);
	}

	@LocalServerPort
	int porta;

	private static final String TOKEN = GatewayFalso.RETORNO_TOKEN;

	record Resposta(int status, String cabecalhos, String corpo) {
	}

	/** Manda os bytes crus e lê a resposta inteira (Connection: close). */
	private Resposta bruto(byte[] requisicao) throws IOException {
		try (var s = new Socket(InetAddress.getLoopbackAddress(), porta)) {
			s.setSoTimeout(10_000);
			s.getOutputStream().write(requisicao);
			s.getOutputStream().flush();
			return ler(s);
		}
	}

	private static Resposta ler(Socket s) throws IOException {
		var buf = new ByteArrayOutputStream();
		byte[] b = new byte[8192];
		try {
			int n;
			while ((n = s.getInputStream().read(b)) > 0) {
				buf.write(b, 0, n);
				String t = buf.toString(StandardCharsets.ISO_8859_1);
				int fim = t.indexOf("\r\n\r\n");
				if (fim >= 0 && t.toLowerCase().contains("content-length: ")) {
					int i = t.toLowerCase().indexOf("content-length: ") + 16;
					int tam = Integer.parseInt(t.substring(i, t.indexOf("\r\n", i)).trim());
					if (buf.size() >= fim + 4 + tam) {
						break;
					}
				}
			}
		}
		catch (java.net.SocketTimeoutException esgotou) {
			// devolve o que veio
		}
		String t = buf.toString(StandardCharsets.UTF_8);
		int fim = t.indexOf("\r\n\r\n");
		int status = t.length() > 12 ? Integer.parseInt(t.substring(9, 12)) : -1;
		return new Resposta(status, fim < 0 ? t : t.substring(0, fim), fim < 0 ? "" : t.substring(fim + 4));
	}

	private byte[] req(String metodo, String alvo, String cabecalhos, byte[] corpo) {
		var out = new ByteArrayOutputStream();
		byte[] cab = (metodo + " " + alvo + " HTTP/1.1\r\nHost: 127.0.0.1:" + porta + "\r\nConnection: close\r\n" + cabecalhos + "Content-Length: "
				+ corpo.length + "\r\n\r\n")
				.getBytes(StandardCharsets.UTF_8);
		out.writeBytes(cab);
		out.writeBytes(corpo);
		return out.toByteArray();
	}

	private Resposta post(String alvo, String cabecalhos, String corpo) throws IOException {
		return bruto(req("POST", alvo, cabecalhos, corpo.getBytes(StandardCharsets.UTF_8)));
	}

	private static final String AUTH = "Authorization: Bearer " + TOKEN + "\r\n";

	// port: test_spec28b_bearer.py::test_ca28b_3_dois_cabecalhos_authorization_401, test_qa_spec28_ataques.py::test_ca28_7_27_dois_cabecalhos_authorization_401
	@Test
	void ca13_15_dois_cabecalhos_authorization_repetidos_na_rede_dao_401() throws Exception {
		var r = post("/gateway/retorno", AUTH + AUTH + "Content-Type: application/json\r\n", "{}");
		assertThat(r.status()).isEqualTo(401);
		assertThat(r.corpo()).isEqualTo("{\"ok\":false}");
		assertThat(esperas.descartes()).isEmpty();
	}

	// port: test_qa_spec28_ataques.py::test_ca28_7_27_variacoes_do_cabecalho_nao_passam (bytes não-ASCII no token)
	@Test
	void ca13_15_bytes_nao_ascii_no_token_dao_401_e_nunca_500() throws Exception {
		byte[] cab = ("Authorization: Bearer " + TOKEN.substring(0, 10)).getBytes(StandardCharsets.UTF_8);
		var out = new ByteArrayOutputStream();
		out.writeBytes(cab);
		out.writeBytes(new byte[]{(byte) 0xC4, (byte) 0xB6, (byte) 0xFF, (byte) 0xFE});
		out.writeBytes(TOKEN.substring(10).getBytes(StandardCharsets.UTF_8));
		var corpo = "{}".getBytes(StandardCharsets.UTF_8);
		var tudo = new ByteArrayOutputStream();
		tudo.writeBytes(("POST /gateway/retorno HTTP/1.1\r\nHost: 127.0.0.1:" + porta + "\r\nConnection: close\r\n").getBytes(StandardCharsets.UTF_8));
		tudo.writeBytes(out.toByteArray());
		tudo.writeBytes(("\r\nContent-Length: 2\r\n\r\n").getBytes(StandardCharsets.UTF_8));
		tudo.writeBytes(corpo);
		var r = bruto(tudo.toByteArray());
		assertThat(r.status()).isEqualTo(401);
		assertThat(r.corpo()).isEqualTo("{\"ok\":false}").doesNotContain(TOKEN);
	}

	// port: test_spec28b_bearer.py::test_ca28b_3_cabecalho_ruim_401_sem_ler_o_corpo
	@Test
	void ca13_15_sem_o_token_o_corpo_nem_e_lido_o_401_sai_com_o_corpo_prometido_incompleto() throws Exception {
		// promete 5 MB e manda 10 bytes: se o servidor lesse o corpo, ficaria esperando o resto e o 401 só viria no timeout
		var cab = "POST /gateway/retorno HTTP/1.1\r\nHost: 127.0.0.1:" + porta + "\r\nConnection: close\r\nAuthorization: Bearer errado\r\n"
				+ "Content-Type: application/json\r\nContent-Length: 5000000\r\n\r\n0123456789";
		long inicio = System.nanoTime();
		try (var s = new Socket(InetAddress.getLoopbackAddress(), porta)) {
			s.setSoTimeout(4000);
			s.getOutputStream().write(cab.getBytes(StandardCharsets.UTF_8));
			s.getOutputStream().flush();
			byte[] buf = new byte[512];
			int n = s.getInputStream().read(buf);
			String t = new String(buf, 0, Math.max(n, 0), StandardCharsets.UTF_8);
			assertThat(t).startsWith("HTTP/1.1 401");
		}
		assertThat(java.time.Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(java.time.Duration.ofSeconds(3));
		assertThat(esperas.descartes()).isEmpty();
	}

	// port: test_qa_spec28_ataques.py::test_ca28_7_content_type_errado_e_corpo_no_limite, test_spec28_gateway.py::test_ca28_7_8_todos_os_descartes_respondem_200 (corpo_grande)
	@Test
	void ca13_16_corpo_de_2_mib_autenticado_da_200_ok_true_com_corpo_grande_e_sem_413() throws Exception {
		var corpo = "{\"payload\":\"" + "A".repeat(2 * 1024 * 1024) + "\"}";
		var r = post("/gateway/retorno", AUTH + "Content-Type: application/json\r\n", corpo);
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo("{\"ok\":true}");
		assertThat(esperas.descartes()).extracting(d -> d.get("codigo")).containsExactly("corpo_grande");
	}

	@Test
	void ca13_16_form_urlencoded_e_lido_cru_antes_de_qualquer_getparameter() throws Exception {
		var pedido = PedidosDaEmpresa.pedidoV1();
		String id = (String) pedido.get("pedido_id");
		var f = chamarEmSegundoPlano(pedido, 77L);
		esperarRecibo(id);
		var r = post("/gateway/retorno", AUTH + "Content-Type: application/x-www-form-urlencoded\r\n", GatewayFalso.corpoDoRetorno(id));
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo("{\"ok\":true}");
		assertThat(esperarResultado(f).acao()).as("o Tomcat não consumiu o corpo como formulário").isEqualTo("responder");
		assertThat(esperas.descartes()).isEmpty();
	}

	@Test
	void ca13_16_corpo_com_acentos_e_emoji_no_json_do_retorno_chega_inteiro() throws Exception {
		var pedido = PedidosDaEmpresa.pedidoV1();
		String id = (String) pedido.get("pedido_id");
		var f = chamarEmSegundoPlano(pedido, 77L);
		esperarRecibo(id);
		var r = post("/gateway/retorno", AUTH + "Content-Type: text/plain; charset=iso-8859-1\r\n",
				GatewayFalso.corpoDoRetorno(id, Map.of("mensagens", List.of("Olá 😀 ação"))));
		assertThat(r.status()).isEqualTo(200);
		assertThat(esperarResultado(f).mensagens()).containsExactly("Olá 😀 ação");
	}

	// --- CA13.19: a rota ---

	// port: test_spec28b_bearer.py::test_ca28b_4_caminho_com_token_nao_existe, test_ca28b_4_nenhuma_rota_com_token_no_caminho, test_qa_spec28_ataques.py::test_ca28_7_27_token_no_caminho_nao_existe_mais
	@ParameterizedTest(name = "ca13_19_caminho {0}")
	@ValueSource(strings = {"/gateway/retorno/" + TOKEN, "/gateway/retorno/" + TOKEN + "/extra", "/gateway/x/" + TOKEN, "/x/" + TOKEN, "/gateway/retorno%20",
			"/gateway/retorno%00", "/gateway/retorno%2F", "/gateway/retorno/..%2F", "/gateway/retorno;x=1", "/gateway/retorno/%00",
			"/gateway/retorno/../retorno",
			"/gateway/retorno%C3%A1", "/gateway//retorno", "/GATEWAY/RETORNO", "/gateway/retorno%2f..%2fapi"})
	void ca13_19_caminho_estranho_da_404_ou_405_nunca_400_nem_200_e_sem_o_token(String caminho) throws Exception {
		var r = post(caminho, AUTH + "Content-Type: application/json\r\n", GatewayFalso.corpoDoRetorno("x"));
		assertThat(r.status()).as(caminho + " -> " + r.cabecalhos()).isIn(404, 405);
		assertThat(r.corpo()).doesNotContain(TOKEN);
		assertThat(r.cabecalhos()).doesNotContain(TOKEN);
		assertThat(esperas.descartes()).isEmpty();
		assertThat(log.tudo()).doesNotContain(TOKEN);
	}

	/** O byte cru fora do ASCII na linha do pedido: o h11 do Python também dá 400 (o pedido nem vira rota); codificado, dá 404 (na lista acima). */
	@Test
	void ca13_19_byte_cru_fora_do_ascii_no_caminho_da_400_como_o_h11_e_sem_o_token() throws Exception {
		var r = post("/gateway/retornoá", AUTH + "Content-Type: application/json\r\n", GatewayFalso.corpoDoRetorno("x"));
		assertThat(r.status()).isEqualTo(400);
		assertThat(r.corpo()).doesNotContain(TOKEN);
		assertThat(esperas.descartes()).isEmpty();
		assertThat(log.tudo()).doesNotContain(TOKEN);
	}

	// port: test_spec28b_bearer.py::test_ca28b_4_barra_final_404_sem_redirect_e_sem_entrega, test_qa_spec28_ataques.py::test_ca28b_4_barra_final_nao_entrega_o_retorno
	@Test
	void ca13_19_barra_final_da_404_sem_redirect_e_sem_entrega() throws Exception {
		var pedido = PedidosDaEmpresa.pedidoV1();
		String id = (String) pedido.get("pedido_id");
		var f = chamarEmSegundoPlano(pedido, 77L);
		esperarRecibo(id);
		var r = post("/gateway/retorno/", AUTH + "Content-Type: application/json\r\n", GatewayFalso.corpoDoRetorno(id));
		assertThat(r.status()).isEqualTo(404);
		assertThat(r.corpo()).isEqualTo("{\"detail\":\"Not Found\"}");
		assertThat(r.cabecalhos().toLowerCase()).doesNotContain("location:");
		assertThat(f.isDone()).as("nada entregue").isFalse();
		var ok = post("/gateway/retorno", AUTH + "Content-Type: application/json\r\n", GatewayFalso.corpoDoRetorno(id));
		assertThat(ok.status()).isEqualTo(200);
		assertThat(esperarResultado(f).acao()).isEqualTo("responder");
	}

	// port: test_qa_spec28_ataques.py::test_ca28_7_get_no_callback_nao_e_200
	@Test
	void ca13_19_get_no_callback_da_405_method_not_allowed() throws Exception {
		var r = bruto(req("GET", "/gateway/retorno", AUTH, new byte[0]));
		assertThat(r.status()).isEqualTo(405);
		// FI-1, regra 6: sem Content-Length explícito o Tomcat pode mandar em pedaços; o JSON é o mesmo
		assertThat(r.corpo()).contains("{\"detail\":\"Method Not Allowed\"}");
		for (String metodo : List.of("PUT", "DELETE", "PATCH")) {
			assertThat(bruto(req(metodo, "/gateway/retorno", AUTH, new byte[0])).status()).as(metodo).isEqualTo(405);
		}
	}
}
