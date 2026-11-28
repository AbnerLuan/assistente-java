package br.com.confirmia.assistente.base.seguranca;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Base64;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.config.Segredos;
import br.com.confirmia.assistente.base.equipe.MembroDaEquipe;
import br.com.confirmia.assistente.base.equipe.RepositorioDaEquipe;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O checar_token do Python: Bearer JWT HS256 com exp e sub obrigatórios. "u:id" exige o usuário ativo e a claim v inteira igual a versao_sessao;
 * "e:id" (spec F4, D6) é um membro da equipe, ativo, com a mesma regra da versão. sub "admin" é o dono de antes da F4: vale até o exp como sessão do membro
 * {@code dono} (a aplicação nunca mais o emite no painel). Token com a claim {@code acs} (acesso a um cliente, F4b, D9) é de um membro da equipe: só vale se o filtro do cliente achou o acesso vigente (do
 * membro, não encerrado, não vencido) e ligou a sessão dele; o {@code admin} nunca leva {@code acs}. A assinatura é conferida à mão (HMAC-SHA256) para o
 * algoritmo ser sempre HS256, nunca o que o cabeçalho do token disser.
 */
@Component
public class ServicoDeToken {

	// Até 18 dígitos: cabe no INTEGER do SQLite
	private static final Pattern SUB_USUARIO = Pattern.compile("u:([1-9][0-9]{0,17})");
	private static final Pattern SUB_EQUIPE = Pattern.compile("e:([1-9][0-9]{0,17})");
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final byte[] segredo;
	private final JdbcClient jdbc;
	private final Clock relogio;
	private final @Nullable RepositorioDaEquipe equipe;

	/** O mesmo mínimo do Python (MINIMO_JWT_SECRET), contado em caracteres como o len() de lá. */
	static final int MINIMO_JWT_SECRET = 32;
	public static final java.time.Duration VALIDADE = java.time.Duration.ofHours(12);
	/** Spec 41 do Python: a renovação não passa disto, contado do login original. */
	public static final java.time.Duration TETO_DA_SESSAO = java.time.Duration.ofDays(7);

	@org.springframework.beans.factory.annotation.Autowired
	ServicoDeToken(Segredos segredos, JdbcClient jdbc, Clock relogio, RepositorioDaEquipe equipe) {
		this(segredos.jwtSecret(), jdbc, relogio, equipe);
	}

	ServicoDeToken(String segredo, JdbcClient jdbc, Clock relogio) {
		this(segredo, jdbc, relogio, null);
	}

	ServicoDeToken(String segredo, JdbcClient jdbc, Clock relogio, @Nullable RepositorioDaEquipe equipe) {
		// Segredo vazio ou curto deixaria forjar tokens (o Python desliga a API com 503). Aqui a subida falha;
		// a mensagem cita a variável, nunca o valor
		if (segredo == null || segredo.codePointCount(0, segredo.length()) < MINIMO_JWT_SECRET) {
			throw new IllegalStateException(
					"JWT_SECRET precisa de pelo menos " + MINIMO_JWT_SECRET + " caracteres: a API não sobe");
		}
		this.segredo = segredo.getBytes(StandardCharsets.UTF_8);
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.equipe = equipe;
	}

	/** Uma sessão nova: o token assinado e o fim da validade em ISO com Z (o dict de emitir_sessao do Python). */
	public record Emitida(String token, String expiraEm) {
	}

	/**
	 * emitir_sessao: sub, iat, exp (12 h, nunca além de 7 dias do login original), login (o instante do login original,
	 * mantido pelas renovações) e, para usuário, v. {@code loginOriginal} é null no login (vale agora).
	 */
	public Emitida emitir(String sub, Long versao, @org.jspecify.annotations.Nullable Long loginOriginal) {
		long agora = relogio.instant().getEpochSecond();
		long expira = agora + VALIDADE.toSeconds();
		if (loginOriginal != null) {
			expira = Math.min(expira, loginOriginal + TETO_DA_SESSAO.toSeconds());
		}
		var claims = new java.util.LinkedHashMap<String, Object>();
		claims.put("sub", sub);
		claims.put("iat", agora);
		claims.put("exp", expira);
		claims.put("login", loginOriginal != null ? loginOriginal : agora);
		if (versao != null) {
			claims.put("v", versao);
		}
		return assinar(claims, expira);
	}

	private Emitida assinar(java.util.Map<String, Object> claims, long expira) {
		var codificador = Base64.getUrlEncoder().withoutPadding();
		try {
			String corpo = codificador.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8))
					+ "." + codificador.encodeToString(JSON.writeValueAsBytes(claims));
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(segredo, "HmacSHA256"));
			String assinatura = codificador.encodeToString(mac.doFinal(corpo.getBytes(StandardCharsets.US_ASCII)));
			return new Emitida(corpo + "." + assinatura,
					java.time.format.DateTimeFormatter.ISO_INSTANT.format(java.time.Instant.ofEpochSecond(expira)));
		}
		catch (java.security.GeneralSecurityException erro) {
			throw new IllegalStateException(erro);
		}
	}

	/**
	 * O token do acesso da equipe a um cliente (spec F4, D9): {@code sub e:<membro>}, a versão do membro, a claim {@code acs} com o id do acesso e o {@code exp} no
	 * vencimento do acesso (sem renovação). {@code agora} e {@code expira} em segundos desde a época.
	 */
	public Emitida emitirDeAcesso(long membroId, long versao, long acessoId, java.time.Instant expira) {
		long agora = relogio.instant().getEpochSecond();
		var claims = new java.util.LinkedHashMap<String, Object>();
		claims.put("sub", "e:" + membroId);
		claims.put("iat", agora);
		claims.put("exp", expira.getEpochSecond());
		claims.put("login", agora);
		claims.put("v", versao);
		claims.put("acs", acessoId);
		return assinar(claims, expira.getEpochSecond());
	}

	/**
	 * Quem o cabeçalho diz ser, sem tocar no banco (spec F2b, D10): o usuário do painel ({@code usuarioId}), o membro da equipe ({@code membroId} e a
	 * {@code versao} do token) ou o dono de antes da F4 ({@code legado}: sub "admin", sem versão); no token de acesso da equipe, também o {@code acessoId} (claim {@code acs}).
	 */
	public record Identidade(@Nullable Long usuarioId, @Nullable Long membroId, @Nullable Long versao, boolean legado, @Nullable Long acessoId) {

		public Identidade(@Nullable Long usuarioId) {
			this(usuarioId, null, null, usuarioId == null, null);
		}

		public Identidade(@Nullable Long usuarioId, @Nullable Long membroId, @Nullable Long versao, boolean legado) {
			this(usuarioId, membroId, versao, legado, null);
		}

		public boolean dono() {
			return usuarioId == null;
		}
	}

	/**
	 * Só a assinatura e o tempo do token são conferidos (nunca o banco): o filtro do cliente precisa saber de quem é o usuário ANTES de haver
	 * cliente para ler {@code painel_usuario}. Vazio para cabeçalho ausente, esquema errado, token malformado, assinado por outro, vencido, com a claim
	 * {@code acs} no {@code admin} ou que não é um inteiro positivo, ou {@code sub} que não é {@code admin} nem {@code u:<id>} ou {@code e:<id>} com {@code v} inteiro: o 401 de sempre sai
	 * depois, de {@link #sessaoDoCabecalho}.
	 */
	public java.util.Optional<Identidade> identificar(@Nullable String authorization) {
		JsonNode claims;
		try {
			claims = claimsDoCabecalho(authorization);
		}
		catch (ErroHttp invalido) {
			return java.util.Optional.empty();
		}
		JsonNode sub = claims.get("sub");
		boolean comAcesso = claims.get("acs") != null;
		if (sub != null && sub.isString() && sub.asString().equals("admin")) {
			return comAcesso ? java.util.Optional.empty() : java.util.Optional.of(new Identidade(null, null, null, true));
		}
		JsonNode v = claims.get("v");
		boolean versaoInteira = v != null && v.isIntegralNumber() && v.canConvertToLong();
		var deEquipe = sub != null && sub.isString() ? SUB_EQUIPE.matcher(sub.asString()) : null;
		if (deEquipe != null && deEquipe.matches()) {
			Long acessoId = comAcesso ? idDoAcesso(claims.get("acs")) : null;
			return !versaoInteira || (comAcesso && acessoId == null) ? java.util.Optional.empty()
					: java.util.Optional.of(new Identidade(null, Long.parseLong(deEquipe.group(1)), v.asLong(), false, acessoId));
		}
		var casou = sub != null && sub.isString() ? SUB_USUARIO.matcher(sub.asString()) : null;
		if (casou == null || !casou.matches() || !versaoInteira) {
			return java.util.Optional.empty();
		}
		return java.util.Optional.of(new Identidade(Long.parseLong(casou.group(1))));
	}

	/** O valor cru do header Authorization ("" se ausente). */
	public Sessao sessaoDoCabecalho(String authorization) {
		JsonNode claims = claimsDoCabecalho(authorization);
		JsonNode sub = claims.get("sub");
		if (claims.get("acs") != null && sub != null && sub.isString() && sub.asString().equals("admin")) {
			throw ErroHttp.tokenInvalido();
		}
		if (sub != null && sub.isString() && sub.asString().equals("admin")) {
			// O dono de antes da F4: vale como o membro dono, se ele existe e está ativo
			return sessaoDeMembro(equipe == null ? java.util.Optional.empty() : equipe.dono(), null, claims);
		}
		var deEquipe = sub != null && sub.isString() ? SUB_EQUIPE.matcher(sub.asString()) : null;
		if (deEquipe != null && deEquipe.matches()) {
			JsonNode versao = claims.get("v");
			if (versao == null || !versao.isIntegralNumber() || !versao.canConvertToLong() || equipe == null) {
				throw ErroHttp.tokenInvalido();
			}
			Long acessoId = claims.get("acs") == null ? null : idDoAcesso(claims.get("acs"));
			if (claims.get("acs") != null && acessoId == null) {
				throw ErroHttp.tokenInvalido();
			}
			if (acessoId != null) {
				return sessaoDeAcesso(Long.parseLong(deEquipe.group(1)), versao.asLong(), acessoId, claims);
			}
			return sessaoDeMembro(equipe.porId(Long.parseLong(deEquipe.group(1))), versao.asLong(), claims);
		}
		var casou = sub != null && sub.isString() ? SUB_USUARIO.matcher(sub.asString()) : null;
		JsonNode v = claims.get("v");
		// Só inteiro de verdade: booleano (e float) não vale
		if (casou == null || !casou.matches() || v == null || !v.isIntegralNumber() || !v.canConvertToLong()) {
			throw ErroHttp.tokenInvalido();
		}
		// Sem cliente no contexto o filtro não achou o usuário (apagado, ou de outro banco): o mesmo 401, sem tocar em tabela de negócio
		if (ContextoDoCliente.atual().isEmpty()) {
			throw ErroHttp.tokenInvalido();
		}
		long id = Long.parseLong(casou.group(1));
		var usuario = jdbc.sql("SELECT login, nome, ativo, versao_sessao, trocar_senha FROM painel_usuario WHERE id = ?")
				.param(id)
				.query((rs, n) -> new Object[]{rs.getString("login"), rs.getBoolean("ativo"), rs.getLong("versao_sessao"),
						rs.getBoolean("trocar_senha"), rs.getString("nome")})
				.optional();
		if (usuario.isEmpty() || !(boolean) usuario.get()[1] || (long) usuario.get()[2] != v.asLong()) {
			throw ErroHttp.tokenInvalido();
		}
		return new Sessao(id, (String) usuario.get()[0], (boolean) usuario.get()[3], (String) usuario.get()[4],
				(long) usuario.get()[2], claims);
	}

	/**
	 * A sessão do membro: ativo e, se o token traz versão, com a versão igual à do banco (o {@code admin} de antes da F4 não tem versão). Quem opera é a sessão da
	 * equipe que o filtro ligou no contexto (a mesma do membro); sem ela (filtro fora do caminho, como em alguns testes) vale a que sai do banco.
	 */
	private static Sessao sessaoDeMembro(java.util.Optional<MembroDaEquipe> membro, @Nullable Long versaoDoToken, JsonNode claims) {
		if (membro.isEmpty() || !membro.get().ativo() || (versaoDoToken != null && versaoDoToken != membro.get().versaoSessao())) {
			throw ErroHttp.tokenInvalido();
		}
		MembroDaEquipe m = membro.get();
		SessaoDaEquipe ligada = ContextoDoCliente.equipe().filter(e -> e.membroId() == m.id())
				.orElseGet(() -> SessaoDaEquipe.propria(m.id(), m.login(), m.papel()));
		return new Sessao(null, Sessao.PREFIXO_DA_EQUIPE + m.login(), false, "Administrador", m.versaoSessao(), claims, ligada);
	}

	/**
	 * A sessão do token de acesso a um cliente (F4b, D9): quem a validou foi o filtro do cliente, que leu o membro (ativo, com esta versão) e o acesso vigente (do membro, não
	 * encerrado, não vencido) e ligou a sessão da equipe no cliente do acesso. Aqui só se confere que ela está lá e é a deste token: sem ela (acesso encerrado, vencido ou de
	 * outro membro) o 401 de sempre. Não relê a camada: dentro de uma sessão de acesso ela não se abre (D3).
	 */
	private static Sessao sessaoDeAcesso(long membroId, long versao, long acessoId, JsonNode claims) {
		SessaoDaEquipe doAcesso = ContextoDoCliente.equipe().filter(e -> e.membroId() == membroId && java.util.Objects.equals(e.acessoId(), acessoId))
				.orElseThrow(ErroHttp::tokenInvalido);
		return new Sessao(null, Sessao.PREFIXO_DA_EQUIPE + doAcesso.login(), false, "Administrador", versao, claims, doAcesso);
	}

	/** A claim {@code acs}: um inteiro positivo (o id do acesso); qualquer outra coisa é token inválido. */
	private static @Nullable Long idDoAcesso(@Nullable JsonNode acs) {
		return acs != null && acs.isIntegralNumber() && acs.canConvertToLong() && acs.asLong() > 0 ? acs.asLong() : null;
	}

	private JsonNode claimsDoCabecalho(@Nullable String authorization) {
		String cabecalho = authorization == null ? "" : authorization;
		int espaco = cabecalho.indexOf(' ');
		String esquema = espaco < 0 ? cabecalho : cabecalho.substring(0, espaco);
		String token = espaco < 0 ? "" : cabecalho.substring(espaco + 1).strip();
		if (!esquema.equalsIgnoreCase("bearer") || token.isEmpty()) {
			throw ErroHttp.tokenAusente();
		}
		return decodificar(token);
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
			mac.init(new SecretKeySpec(segredo, "HmacSHA256"));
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
		for (String nome : new String[]{"nbf", "iat"}) {
			JsonNode valor = claims.get(nome);
			if (valor != null && (!valor.isNumber() || (long) valor.asDouble() > agora)) {
				throw ErroHttp.tokenInvalido();
			}
		}
	}
}
