package br.com.confirmia.assistente.nucleo;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Base64;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O checar_token do Python: Bearer JWT HS256 com exp e sub obrigatórios. sub "admin" é o dono; "u:id" exige o
 * usuário ativo e a claim v inteira igual a versao_sessao. A assinatura é conferida à mão (HMAC-SHA256) para o
 * algoritmo ser sempre HS256, nunca o que o cabeçalho do token disser.
 */
@Component
public class ServicoDeToken {

	// Até 18 dígitos: cabe no INTEGER do SQLite
	private static final Pattern SUB_USUARIO = Pattern.compile("u:([1-9][0-9]{0,17})");
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final byte[] segredo;
	private final JdbcClient jdbc;
	private final Clock relogio;

	ServicoDeToken(@Value("${assistente.jwt-secret}") String segredo, JdbcClient jdbc, Clock relogio) {
		this.segredo = segredo.getBytes(StandardCharsets.UTF_8);
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** O valor cru do header Authorization ("" se ausente). */
	public Sessao sessaoDoCabecalho(String authorization) {
		String cabecalho = authorization == null ? "" : authorization;
		int espaco = cabecalho.indexOf(' ');
		String esquema = espaco < 0 ? cabecalho : cabecalho.substring(0, espaco);
		String token = espaco < 0 ? "" : cabecalho.substring(espaco + 1).strip();
		if (!esquema.equalsIgnoreCase("bearer") || token.isEmpty()) {
			throw ErroHttp.tokenAusente();
		}
		JsonNode claims = decodificar(token);
		JsonNode sub = claims.get("sub");
		if (sub != null && sub.isString() && sub.asString().equals("admin")) {
			return new Sessao(null, Sessao.LOGIN_MASTER, false);
		}
		var casou = sub != null && sub.isString() ? SUB_USUARIO.matcher(sub.asString()) : null;
		JsonNode v = claims.get("v");
		// Só inteiro de verdade: booleano (e float) não vale
		if (casou == null || !casou.matches() || v == null || !v.isIntegralNumber() || !v.canConvertToLong()) {
			throw ErroHttp.tokenInvalido();
		}
		long id = Long.parseLong(casou.group(1));
		var usuario = jdbc.sql("SELECT login, ativo, versao_sessao, trocar_senha FROM painel_usuario WHERE id = ?")
			.param(id)
			.query((rs, n) -> new Object[] { rs.getString("login"), rs.getLong("ativo"), rs.getLong("versao_sessao"),
					rs.getLong("trocar_senha") })
			.optional();
		if (usuario.isEmpty() || (long) usuario.get()[1] == 0 || (long) usuario.get()[2] != v.asLong()) {
			throw ErroHttp.tokenInvalido();
		}
		return new Sessao(id, (String) usuario.get()[0], (long) usuario.get()[3] != 0);
	}

	private JsonNode decodificar(String token) {
		try {
			String[] partes = token.split("\\.", -1);
			if (partes.length != 3) {
				throw ErroHttp.tokenInvalido();
			}
			var decodificador = Base64.getUrlDecoder();
			JsonNode cabecalho = JSON.readTree(decodificador.decode(partes[0]));
			if (!cabecalho.isObject() || !cabecalho.path("alg").isString()
					|| !cabecalho.get("alg").asString().equals("HS256")) {
				throw ErroHttp.tokenInvalido();
			}
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(segredo.length == 0 ? new byte[1] : segredo, "HmacSHA256"));
			byte[] esperada = mac.doFinal((partes[0] + "." + partes[1]).getBytes(StandardCharsets.US_ASCII));
			if (!MessageDigest.isEqual(esperada, decodificador.decode(partes[2]))) {
				throw ErroHttp.tokenInvalido();
			}
			JsonNode claims = JSON.readTree(decodificador.decode(partes[1]));
			if (!claims.isObject()) {
				throw ErroHttp.tokenInvalido();
			}
			conferirTempo(claims);
			return claims;
		}
		catch (ErroHttp erro) {
			throw erro;
		}
		catch (Exception erro) {
			// Base64 ruim, JSON ruim, qualquer coisa fora do padrão: é o jwt.InvalidTokenError do Python
			throw ErroHttp.tokenInvalido();
		}
	}

	/** exp obrigatório e numérico; vale como no PyJWT (exp <= agora vence); nbf e iat no futuro recusam. */
	private void conferirTempo(JsonNode claims) {
		long agora = relogio.instant().getEpochSecond();
		JsonNode exp = claims.get("exp");
		if (exp == null || !exp.isNumber() || claims.get("sub") == null) {
			throw ErroHttp.tokenInvalido();
		}
		if ((long) exp.asDouble() <= agora) {
			throw ErroHttp.tokenInvalido();
		}
		for (String nome : new String[] { "nbf", "iat" }) {
			JsonNode valor = claims.get(nome);
			if (valor != null && (!valor.isNumber() || (long) valor.asDouble() > agora)) {
				throw ErroHttp.tokenInvalido();
			}
		}
	}
}
