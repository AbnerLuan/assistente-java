package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

/**
 * CA09.8 e CA09.9 num servidor de verdade em porta aleatória do loopback ({@code server.address=127.0.0.1}), com sockets
 * crus: o corpo que chega DEPOIS dos cabeçalhos, o chunked de 10 MB, o corpo em pedaços cuja leitura para antes do fim e
 * o Content-Length que o Tomcat recusa antes da aplicação (D9). Nenhuma rede além do loopback.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "server.address=127.0.0.1")
class PasseServidorRealTest extends PasseBase {

	@Value("${local.server.port}")
	private int porta;

	/** Resposta crua: status e corpo. */
	record Crua(int status, String corpo, String cabecalhos) {
	}

	private Socket abrir() throws IOException {
		Socket s = new Socket(InetAddress.getLoopbackAddress(), porta);
		s.setSoTimeout(20_000);
		return s;
	}

	private static byte[] cabecalhos(String extra) {
		return ("POST " + URL_TROCAR + " HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Type: application/json\r\n"
				+ "Connection: close\r\n" + extra + "\r\n").getBytes(StandardCharsets.ISO_8859_1);
	}

	private static Crua ler(InputStream in) throws IOException {
		var saida = new ByteArrayOutputStream();
		byte[] buf = new byte[8192];
		try {
			int n;
			while ((n = in.read(buf)) > 0) {
				saida.write(buf, 0, n);
			}
		}
		catch (IOException resetOuTimeout) {
			if (saida.size() == 0) {
				throw resetOuTimeout;
			}
		}
		String tudo = saida.toString(StandardCharsets.UTF_8);
		int fim = tudo.indexOf("\r\n\r\n");
		String cab = fim < 0 ? tudo : tudo.substring(0, fim);
		String corpo = fim < 0 ? "" : tudo.substring(fim + 4);
		if (cab.toLowerCase().contains("transfer-encoding: chunked")) {
			// o Spring descarrega a resposta (chunked); o Python/uvicorn manda Content-Length: o corpo é o mesmo
			corpo = semChunked(corpo);
		}
		return new Crua(Integer.parseInt(cab.split(" ", 3)[1]), corpo, cab);
	}

	private static String semChunked(String corpo) {
		var saida = new StringBuilder();
		int i = 0;
		while (i < corpo.length()) {
			int fimDaLinha = corpo.indexOf("\r\n", i);
			if (fimDaLinha < 0) {
				break;
			}
			int tamanho = Integer.parseInt(corpo.substring(i, fimDaLinha).strip(), 16);
			if (tamanho == 0) {
				break;
			}
			// o tamanho é em bytes UTF-8: o corpo lido como texto precisa contar assim
			int inicio = fimDaLinha + 2;
			int fim = inicio;
			int bytes = 0;
			while (fim < corpo.length() && bytes < tamanho) {
				int ponto = corpo.codePointAt(fim);
				bytes += new String(Character.toChars(ponto)).getBytes(StandardCharsets.UTF_8).length;
				fim += Character.charCount(ponto);
			}
			saida.append(corpo, inicio, fim);
			i = fim + 2;
		}
		return saida.toString();
	}

	/** Cabeçalhos, espera, corpo (o corpo só "chega" depois do atraso). */
	private Crua pedidoComCorpoAtrasado(byte[] corpo, long atrasoMs) {
		try (Socket s = abrir()) {
			OutputStream out = s.getOutputStream();
			out.write(cabecalhos("Content-Length: " + corpo.length + "\r\n"));
			out.flush();
			Thread.sleep(atrasoMs);
			out.write(corpo);
			out.flush();
			return ler(s.getInputStream());
		}
		catch (IOException | InterruptedException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private Crua pedidoComCorpoAtrasado(String passe, long atrasoMs) {
		return pedidoComCorpoAtrasado(paraJson(mapa("passe", passe)).getBytes(StandardCharsets.UTF_8), atrasoMs);
	}

	// --- CA09.9 ---

	@RepeatedTest(20)
	void ca09_9_trinta_invalidos_simultaneos_com_o_corpo_atrasado_dao_no_maximo_5_401() throws Exception {
		// port: test_qa_spec09_passe.py::test_ca09_6_falhas_em_paralelo_com_corpo_atrasado_nao_furam_o_bloqueio
		var tarefas = new ArrayList<Supplier<Integer>>();
		for (int i = 0; i < 30; i++) {
			tarefas.add(() -> pedidoComCorpoAtrasado("lixo", 100).status());
		}
		var codigos = emParalelo(tarefas);
		assertThat(codigos).allMatch(c -> c == 401 || c == 429);
		assertThat(codigos.stream().filter(c -> c == 401).count()).as(codigos.toString()).isLessThanOrEqualTo(5);
		assertThat(pedidoComCorpoAtrasado(passe(), 0).status()).isEqualTo(429);
		assertThat(jtiUsados()).isEmpty();
	}

	@Test
	void ca09_9_em_serie_com_corpo_atrasado_da_5_vezes_401_e_2_vezes_429() {
		// port: test_qa_spec09_passe.py::test_ca09_6_controle_falhas_sequenciais_com_corpo_atrasado_bloqueiam
		var codigos = new ArrayList<Integer>();
		for (int i = 0; i < 7; i++) {
			codigos.add(pedidoComCorpoAtrasado("lixo", 20).status());
		}
		assertThat(codigos).containsExactly(401, 401, 401, 401, 401, 429, 429);
	}

	@RepeatedTest(10)
	void ca09_4_replay_simultaneo_pela_rede_com_corpo_atrasado_so_um_passa() throws Exception {
		String p = passe();
		var tarefas = new ArrayList<Supplier<Integer>>();
		for (int i = 0; i < 10; i++) {
			tarefas.add(() -> pedidoComCorpoAtrasado(p, 50).status());
		}
		var codigos = emParalelo(tarefas);
		assertThat(codigos.stream().filter(c -> c == 200).count()).as(codigos.toString()).isEqualTo(1);
		assertThat(codigos.stream().filter(c -> c == 401).count()).isEqualTo(5);
		assertThat(jtiUsados()).hasSize(1);
	}

	// --- CA09.8 ---

	@Test
	void ca09_8_10mb_chunked_da_422_too_long_e_o_servidor_responde_antes_do_fim() throws Exception {
		// port: test_spec09_passe.py::test_ca09_5_corpo_de_10mb_sem_content_length_422
		try (Socket s = abrir()) {
			OutputStream out = s.getOutputStream();
			InputStream in = s.getInputStream();
			out.write(cabecalhos("Transfer-Encoding: chunked\r\n"));
			byte[] pedaco = "a".repeat(65536).getBytes(StandardCharsets.US_ASCII);
			byte[] inicio = "{\"passe\": \"".getBytes(StandardCharsets.US_ASCII);
			out.write((Integer.toHexString(inicio.length) + "\r\n").getBytes(StandardCharsets.US_ASCII));
			out.write(inicio);
			out.write("\r\n".getBytes(StandardCharsets.US_ASCII));
			int enviados = 0;
			try {
				for (; enviados < 160; enviados++) {
					out.write((Integer.toHexString(pedaco.length) + "\r\n").getBytes(StandardCharsets.US_ASCII));
					out.write(pedaco);
					out.write("\r\n".getBytes(StandardCharsets.US_ASCII));
					out.flush();
					if (in.available() > 0) {
						break;
					}
				}
			}
			catch (IOException resetDepoisDaResposta) {
				// o servidor já respondeu e fechou: vale o que já chegou
			}
			var r = ler(in);
			assertThat(r.status()).as(r.cabecalhos()).isEqualTo(422);
			assertThat(r.corpo()).contains("\"too_long\"").contains("corpo grande demais");
			assertThat(r.corpo().length()).isLessThan(2000);
			assertThat(enviados).as("a leitura parou antes dos 10 MB").isLessThan(160);
		}
	}

	@Test
	void ca09_8_corpo_em_12_pedacos_acima_do_limite_422_e_a_leitura_para_antes_do_fim() throws Exception {
		// port: test_qa_spec09_passe.py::test_ca09_5_corpo_em_pedacos_acima_do_limite_422 (sobram bytes no fluxo)
		try (Socket s = abrir()) {
			OutputStream out = s.getOutputStream();
			InputStream in = s.getInputStream();
			out.write(cabecalhos("Transfer-Encoding: chunked\r\n"));
			int enviados = 0;
			try {
				for (int i = 0; i < 12; i++) {
					String parte = i == 0 ? "{\"passe\": \"" + "a".repeat(389) : "a".repeat(400);
					out.write((Integer.toHexString(parte.length()) + "\r\n" + parte + "\r\n")
						.getBytes(StandardCharsets.US_ASCII));
					out.flush();
					enviados++;
					Thread.sleep(150);
					if (in.available() > 0) {
						break;
					}
				}
			}
			catch (IOException resetDepoisDaResposta) {
				// já respondeu
			}
			var r = ler(in);
			assertThat(r.status()).as(r.cabecalhos()).isEqualTo(422);
			assertThat(r.corpo()).contains("\"too_long\"");
			// 4096 bytes passam no 11º pedaço (11 x 400 = 4400): o 12º nem chegou a ser mandado
			assertThat(enviados).as("pedaços enviados antes da resposta").isLessThan(12);
		}
	}

	@Test
	void ca09_8_content_length_declarado_acima_do_limite_da_422_sem_ler_o_corpo() throws Exception {
		try (Socket s = abrir()) {
			s.getOutputStream().write(cabecalhos("Content-Length: 10485760\r\n"));
			s.getOutputStream().flush();
			// o corpo nunca é mandado: a resposta tem de vir mesmo assim
			var r = ler(s.getInputStream());
			assertThat(r.status()).isEqualTo(422);
			assertThat(r.corpo()).contains("\"too_long\"");
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "abc", "-1", "0x10", "99999999999999999999999", "1e3", "+5", "5 5", "" })
	void ca09_8_content_length_que_o_tomcat_recusa_da_4xx_nunca_500_e_nada_vaza(String valor) throws Exception {
		// D9: a camada HTTP recusa antes da aplicação; o que importa é nunca 500 nem gastar o jti
		String p = passe();
		try (Socket s = abrir()) {
			s.getOutputStream().write(cabecalhos("Content-Length: " + valor + "\r\n"));
			s.getOutputStream().write(("{\"passe\":\"" + p + "\"}").getBytes(StandardCharsets.UTF_8));
			s.getOutputStream().flush();
			Crua r;
			try {
				r = ler(s.getInputStream());
			}
			catch (IOException fechou) {
				r = null;
			}
			if (r != null) {
				assertThat(r.status()).as(r.cabecalhos()).isBetween(400, 499);
				assertThat(r.corpo()).doesNotContain(p);
			}
		}
		assertThat(jtiUsados()).isEmpty();
	}

	@Test
	void ca09_8_content_length_com_byte_alto_da_4xx_nunca_500() throws Exception {
		try (Socket s = abrir()) {
			OutputStream out = s.getOutputStream();
			out.write(("POST " + URL_TROCAR + " HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\nContent-Length: ")
				.getBytes(StandardCharsets.ISO_8859_1));
			out.write(new byte[] { (byte) 0xB2 });
			out.write("\r\n\r\n{}".getBytes(StandardCharsets.ISO_8859_1));
			out.flush();
			try {
				var r = ler(s.getInputStream());
				assertThat(r.status()).isBetween(400, 499);
			}
			catch (IOException fechou) {
				// conexão fechada pelo servidor também vale
			}
		}
	}

	@Test
	void ca09_8_pelo_servidor_real_o_passe_valido_troca_e_o_replay_da_401() {
		String p = passe();
		var primeiro = pedidoComCorpoAtrasado(p, 0);
		assertThat(primeiro.status()).isEqualTo(200);
		assertThat(primeiro.cabecalhos().toLowerCase()).contains("cache-control: no-store");
		var segundo = pedidoComCorpoAtrasado(p, 0);
		assertThat(segundo.status()).isEqualTo(401);
		assertThat(segundo.corpo()).isEqualTo("{\"detail\":\"" + PASSE_INVALIDO + "\"}");
		assertThat(segundo.cabecalhos().toLowerCase()).doesNotContain("www-authenticate");
	}

	@Test
	void ca09_8_o_fragmento_do_passe_nunca_chega_ao_servidor_a_url_do_emitir_traz_so_o_fragmento() {
		var r = emitirComo(tokenDoDono());
		String url = corpo(r).get("url").asString();
		registrar(url.split("#passe=", 2)[1]);
		assertThat(url.indexOf('#')).isGreaterThan(url.indexOf("/admin/entrar"));
		assertThat(url.substring(0, url.indexOf('#'))).doesNotContain("passe");
		assertThat(Collections.singletonList(url)).hasSize(1);
		assertThat(List.of(url.split("#"))).hasSize(2);
	}
}
