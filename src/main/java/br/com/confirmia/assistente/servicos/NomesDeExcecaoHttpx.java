package br.com.confirmia.assistente.servicos;

import java.io.EOFException;
import java.io.UncheckedIOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.concurrent.TimeoutException;

import javax.net.ssl.SSLException;

import tools.jackson.core.JacksonException;

import org.apache.hc.client5.http.ConnectTimeoutException;
import org.apache.hc.core5.http.ConnectionClosedException;
import org.apache.hc.core5.http.MalformedChunkCodingException;
import org.apache.hc.core5.http.NoHttpResponseException;
import org.apache.hc.core5.http.ProtocolException;

/**
 * A tabela única da exceção do Java para o nome do tipo da exceção do httpx que o Python devolveria no {@code erro} do
 * teste de serviço (D6). Olha a cadeia de causas; nunca devolve a mensagem (pode trazer cabeçalhos). Sem par explícito:
 * {@code RuntimeException} e {@code IllegalStateException} dão "RuntimeError" e o resto o genérico "Exception".
 */
public final class NomesDeExcecaoHttpx {

	private NomesDeExcecaoHttpx() {
	}

	public static String de(Throwable erro) {
		int voltas = 0;
		for (Throwable t = erro; t != null && voltas < 16; t = t.getCause() == t ? null : t.getCause(), voltas++) {
			String nome = doTipo(t);
			if (nome != null) {
				return nome;
			}
		}
		if (erro instanceof IllegalStateException || erro != null && erro.getClass() == RuntimeException.class) {
			return "RuntimeError";
		}
		return "Exception";
	}

	private static String doTipo(Throwable t) {
		if (t instanceof ConnectTimeoutException) {
			return "ConnectTimeout";
		}
		if (t instanceof ConnectException || t instanceof UnknownHostException || t instanceof NoRouteToHostException
				|| t instanceof SSLException) {
			return "ConnectError";
		}
		if (t instanceof SocketTimeoutException) {
			return "ReadTimeout";
		}
		if (t instanceof TimeoutException) {
			return "TimeoutError";
		}
		if (t instanceof NoHttpResponseException || t instanceof ConnectionClosedException || t instanceof EOFException
				|| t instanceof MalformedChunkCodingException || t instanceof ProtocolException) {
			return "RemoteProtocolError";
		}
		if (t instanceof SocketException) {
			return "ReadError";
		}
		if (t instanceof URISyntaxException) {
			return "InvalidURL";
		}
		if (t instanceof JacksonException) {
			return "JSONDecodeError";
		}
		if (t instanceof ClassCastException) {
			return "TypeError";
		}
		return null;
	}
}
