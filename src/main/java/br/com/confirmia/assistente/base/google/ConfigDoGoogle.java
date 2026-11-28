package br.com.confirmia.assistente.base.google;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.Segredos;
import br.com.confirmia.assistente.base.texto.PythonTexto;

/**
 * A configuração do "Entrar com Google" (spec C, C4, D7 e D16): a chave {@code assistente.conta.google.ativo} (desligada por padrão), as três URLs do Google (autorização, token e JWKS,
 * configuráveis: os testes as apontam para um servidor OIDC no loopback), os emissores aceitos e o prazo das chamadas. O client id e o segredo vêm do ambiente
 * ({@code GOOGLE_OAUTH_CLIENT_ID} e {@code GOOGLE_OAUTH_CLIENT_SECRET}, crus, pelo {@link Segredos}); sem os dois, a função não existe mesmo com a chave ligada. O retorno é
 * {@code <endereço público>/api/conta/google/retorno}.
 */
@Component
public class ConfigDoGoogle {

	private final boolean ativo;
	private final String clientId;
	private final String clientSecret;
	private final String autorizacaoUrl;
	private final String tokenUrl;
	private final String jwksUrl;
	private final List<String> emissores;
	private final Duration prazo;
	private final String retorno;

	ConfigDoGoogle(Segredos segredos, @Value("${assistente.conta.endereco-publico:https://app.deuretorno.com.br}") String enderecoPublico,
			@Value("${assistente.conta.google.ativo:false}") boolean ativo,
			@Value("${assistente.conta.google.autorizacao-url:https://accounts.google.com/o/oauth2/v2/auth}") String autorizacaoUrl,
			@Value("${assistente.conta.google.token-url:https://oauth2.googleapis.com/token}") String tokenUrl,
			@Value("${assistente.conta.google.jwks-url:https://www.googleapis.com/oauth2/v3/certs}") String jwksUrl,
			@Value("${assistente.conta.google.emissores:https://accounts.google.com,accounts.google.com}") List<String> emissores,
			@Value("${assistente.conta.google.prazo:5s}") Duration prazo) {
		this.ativo = ativo;
		this.clientId = limpo(segredos.googleClientId());
		this.clientSecret = limpo(segredos.googleClientSecret());
		this.autorizacaoUrl = autorizacaoUrl.strip();
		this.tokenUrl = tokenUrl.strip();
		this.jwksUrl = jwksUrl.strip();
		this.emissores = emissores.stream().map(String::strip).filter(e -> !e.isEmpty()).toList();
		this.prazo = prazo;
		this.retorno = enderecoPublico.strip().replaceAll("/+$", "") + "/api/conta/google/retorno";
	}

	private static String limpo(String valor) {
		return valor == null ? "" : PythonTexto.strip(valor);
	}

	/** A chave está ligada e há client id e segredo: só então as rotas existem e {@code GET /api/conta/config} diz {@code google: true}. */
	public boolean disponivel() {
		return ativo && !clientId.isEmpty() && !clientSecret.isEmpty();
	}

	String clientId() {
		return clientId;
	}

	String clientSecret() {
		return clientSecret;
	}

	String tokenUrl() {
		return tokenUrl;
	}

	String jwksUrl() {
		return jwksUrl;
	}

	List<String> emissores() {
		return emissores;
	}

	Duration prazo() {
		return prazo;
	}

	String retorno() {
		return retorno;
	}

	/** O endereço do Google para onde o navegador vai (escopos {@code openid email profile}; o código volta ao retorno acima). */
	public String urlDeAutorizacao(String state, String nonce, String desafio) {
		var consulta = new StringBuilder();
		parametro(consulta, "response_type", "code");
		parametro(consulta, "client_id", clientId);
		parametro(consulta, "redirect_uri", retorno);
		parametro(consulta, "scope", "openid email profile");
		parametro(consulta, "state", state);
		parametro(consulta, "nonce", nonce);
		parametro(consulta, "code_challenge", desafio);
		parametro(consulta, "code_challenge_method", "S256");
		parametro(consulta, "prompt", "select_account");
		return autorizacaoUrl + (autorizacaoUrl.contains("?") ? "&" : "?") + consulta;
	}

	private static void parametro(StringBuilder consulta, String nome, String valor) {
		if (!consulta.isEmpty()) {
			consulta.append('&');
		}
		consulta.append(nome).append('=').append(URLEncoder.encode(valor, StandardCharsets.UTF_8));
	}
}
