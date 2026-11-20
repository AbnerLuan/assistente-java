package br.com.confirmia.assistente.servicos;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.EOFException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

import javax.net.ssl.SSLHandshakeException;

import org.apache.hc.client5.http.ConnectTimeoutException;
import org.apache.hc.core5.http.ConnectionClosedException;
import org.apache.hc.core5.http.NoHttpResponseException;
import org.junit.jupiter.api.Test;

/**
 * D6/CA05.12: a tabela única que leva a exceção do Java ao nome do tipo da exceção do httpx que o Python devolveria no
 * campo {@code erro} do teste de serviço. Os nomes saem dos casos dos testes do Python (ConnectError, ConnectTimeout,
 * ReadTimeout, RuntimeError, TimeoutError) e do mapa de exceções do httpx.
 *
 * <p>
 * Interface de produção esperada: {@code servicos.NomesDeExcecaoHttpx} com {@code static String de(Throwable erro)}.
 * Nunca devolve null nem nome com espaço. Olha a cadeia de causas quando a exceção é só um embrulho
 * ({@code ExecutionException}, {@code UncheckedIOException}). O que não tiver par explícito cai em {@code "Exception"}
 * (o nome genérico a registrar em docs/pendencias.md); {@code RuntimeException} e {@code IllegalStateException} dão
 * {@code "RuntimeError"}, como o {@code RuntimeError("boom")} do teste do Python.
 */
class NomesDeExcecaoHttpxTest {

	private static String nome(Throwable erro) {
		return NomesDeExcecaoHttpx.de(erro);
	}

	@Test
	void d6_conexao_recusada_e_nome_nao_resolvido_dao_connect_error() {
		assertThat(nome(new ConnectException("Connection refused"))).isEqualTo("ConnectError");
		assertThat(nome(new UnknownHostException("servico.exemplo.test"))).isEqualTo("ConnectError");
		assertThat(nome(new NoRouteToHostException("sem rota"))).isEqualTo("ConnectError");
	}

	@Test
	void d6_falha_de_tls_na_conexao_e_connect_error_como_no_httpx() {
		assertThat(nome(new SSLHandshakeException("handshake"))).isEqualTo("ConnectError");
	}

	@Test
	void d6_tempo_de_conexao_e_connect_timeout() {
		assertThat(nome(new ConnectTimeoutException("connect timed out"))).isEqualTo("ConnectTimeout");
	}

	@Test
	void d6_tempo_de_leitura_e_read_timeout() {
		assertThat(nome(new SocketTimeoutException("Read timed out"))).isEqualTo("ReadTimeout");
	}

	@Test
	void d6_o_prazo_total_de_10_s_e_timeout_error_como_o_wait_for_do_python() {
		assertThat(nome(new TimeoutException("prazo total"))).isEqualTo("TimeoutError");
	}

	@Test
	void d6_servidor_que_fecha_sem_responder_ou_corta_a_resposta_e_remote_protocol_error() {
		assertThat(nome(new NoHttpResponseException("The target server failed to respond"))).isEqualTo("RemoteProtocolError");
		assertThat(nome(new ConnectionClosedException("Premature end of Content-Length delimited message body")))
			.isEqualTo("RemoteProtocolError");
		assertThat(nome(new EOFException("eof"))).isEqualTo("RemoteProtocolError");
	}

	@Test
	void d6_conexao_derrubada_no_meio_e_read_error() {
		assertThat(nome(new SocketException("Connection reset"))).isEqualTo("ReadError");
	}

	@Test
	void d6_url_malformada_e_invalid_url() {
		assertThat(nome(new URISyntaxException("http://a b", "Illegal character"))).isEqualTo("InvalidURL");
	}

	@Test
	void d6_embrulhos_mostram_o_nome_da_causa() {
		assertThat(nome(new ExecutionException(new ConnectException("recusada")))).isEqualTo("ConnectError");
		assertThat(nome(new UncheckedIOException(new SocketTimeoutException("Read timed out")))).isEqualTo("ReadTimeout");
		assertThat(nome(new IOException("embrulho", new ConnectException("recusada")))).isEqualTo("ConnectError");
	}

	@Test
	void d6_excecao_generica_do_python_e_runtime_error() {
		assertThat(nome(new RuntimeException("boom"))).isEqualTo("RuntimeError");
		assertThat(nome(new IllegalStateException("boom"))).isEqualTo("RuntimeError");
	}

	@Test
	void d6_o_que_nao_tem_par_cai_no_nome_generico_sem_espaco_e_sem_a_mensagem() {
		class Esquisita extends Exception {

			Esquisita() {
				super("segredo Authorization: Bearer xyz");
			}
		}
		String n = nome(new Esquisita());
		assertThat(n).isEqualTo("Exception");
		assertThat(n).doesNotContain(" ").doesNotContain("Bearer").doesNotContain("Esquisita");
	}

	@Test
	void d6_nenhum_nome_traz_a_mensagem_da_excecao() {
		Throwable[] todas = { new ConnectException("Bearer abc"), new SocketTimeoutException("Bearer abc"),
				new RuntimeException("Bearer abc"), new TimeoutException("Bearer abc"), new IOException("Bearer abc") };
		for (Throwable t : todas) {
			assertThat(nome(t)).doesNotContain("Bearer").doesNotContain(" ").isNotBlank();
		}
	}
}
