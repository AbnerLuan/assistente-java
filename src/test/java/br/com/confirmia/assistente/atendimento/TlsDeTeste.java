package br.com.confirmia.assistente.atendimento;

import java.io.InputStream;
import java.security.KeyStore;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.springframework.core.io.ClassPathResource;

/** O par TLS sintético da spec 13a (D7): src/test/resources/tls/. Só do teste, sem uso fora dele. */
public final class TlsDeTeste {

	public static final String SENHA = "sintetica";
	public static final String CONFIADO = "tls/empresa-falsa.p12";
	public static final String NAO_CONFIADO = "tls/outra-falsa.p12";

	private TlsDeTeste() {
	}

	private static KeyStore carregar(String recurso) {
		try (InputStream in = new ClassPathResource(recurso).getInputStream()) {
			var ks = KeyStore.getInstance("PKCS12");
			ks.load(in, SENHA.toCharArray());
			return ks;
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}

	/** O contexto do SERVIDOR falso, com a chave do par. */
	public static SSLContext doServidor(String recurso) {
		try {
			var kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
			kmf.init(carregar(recurso), SENHA.toCharArray());
			var ctx = SSLContext.getInstance("TLS");
			ctx.init(kmf.getKeyManagers(), null, null);
			return ctx;
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}

	/** O contexto do CLIENTE da empresa nos testes: confia só no certificado de teste {@link #CONFIADO}. */
	public static SSLContext queConfiaNoCertificadoDeTeste() {
		try {
			var tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
			tmf.init(carregar(CONFIADO));
			var ctx = SSLContext.getInstance("TLS");
			ctx.init(null, tmf.getTrustManagers(), null);
			return ctx;
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}
}
