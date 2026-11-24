package br.com.confirmia.assistente.sessao;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.erro.Pydantic;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Os modelos do corpo (rotas.py:325-330, 667-670 e 703-728: LoginIn, TrocaDeSenhaIn, UsuarioIn, UsuarioUpdate), validados
 * como o pydantic v2: cada auxiliar registra os erros em {@link Erros} e a rota lança o 422 depois de ler tudo.
 */
final class ModelosDeSessao {

	static final int LIMITE_SENHA_RECEBIDA = 1024;
	static final int LIMITE_NOME = 100;
	static final String LOGIN_MASTER = "master";
	private static final Pattern LOGIN_VALIDO = Pattern.compile("[a-z0-9._@-]{3,60}");
	private static final List<String> NIVEIS = List.of("nenhum", "ver", "editar");
	private static final Set<String> CAMPOS_DO_USUARIO = Set.of("login", "nome", "ativo", "permissoes");

	private ModelosDeSessao() {
	}

	record LoginIn(String senha, String usuario) {
	}

	record TrocaDeSenhaIn(String senhaAtual, String senhaNova) {
	}

	/** {@code permissoes} é a grade pedida, na ordem do corpo; {@code enviados} são os campos que vieram (model_fields_set). */
	record UsuarioIn(String login, String nome, boolean ativo, Map<String, String> permissoes, Set<String> enviados) {
	}

	/**
	 * O login de usuário: sem espaços nas pontas (o str.strip do Python) e em minúsculas, só ASCII antes de baixar a caixa
	 * (o sinal de Kelvin viraria um "k" comum); null se não serve como login.
	 */
	static String normalizarLogin(String texto) {
		String limpo = PythonTexto.strip(texto);
		for (int i = 0; i < limpo.length(); i++) {
			if (limpo.charAt(i) >= 0x80) {
				return null;
			}
		}
		limpo = limpo.toLowerCase(Locale.ROOT);
		return LOGIN_VALIDO.matcher(limpo).matches() ? limpo : null;
	}

	static LoginIn lerLoginIn(JsonNode corpo, Erros erros) {
		var base = Pydantic.loc("body");
		JsonNode obj = objeto(corpo, base, erros);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		String senha = null;
		String usuario = null;
		JsonNode no = obj.get("senha");
		if (no == null) {
			Pydantic.faltando(erros, Pydantic.loc(base, "senha"));
		}
		else {
			senha = Pydantic.texto(erros, Pydantic.loc(base, "senha"), no, false, null, null, null);
		}
		no = obj.get("usuario");
		if (no != null && !no.isNull()) {
			usuario = Pydantic.texto(erros, Pydantic.loc(base, "usuario"), no, false, null, null, null);
		}
		return erros.tamanho() > antes ? null : new LoginIn(senha, usuario);
	}

	static TrocaDeSenhaIn lerTrocaDeSenha(JsonNode corpo, Erros erros) {
		var base = Pydantic.loc("body");
		JsonNode obj = objeto(corpo, base, erros);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		String atual = textoLimitado(obj, "senha_atual", base, erros);
		String nova = textoLimitado(obj, "senha_nova", base, erros);
		return erros.tamanho() > antes ? null : new TrocaDeSenhaIn(atual, nova);
	}

	private static String textoLimitado(JsonNode obj, String nome, List<Object> base, Erros erros) {
		JsonNode no = obj.get(nome);
		if (no == null) {
			Pydantic.faltando(erros, Pydantic.loc(base, nome));
			return null;
		}
		return Pydantic.texto(erros, Pydantic.loc(base, nome), no, false, null, LIMITE_SENHA_RECEBIDA, null);
	}

	/** UsuarioIn: login e nome obrigatórios, ativo padrão true, grade padrão vazia, campo extra proibido. */
	static UsuarioIn lerUsuarioIn(JsonNode corpo, Erros erros) {
		return lerUsuario(corpo, erros, true);
	}

	/** UsuarioUpdate: tudo opcional (o que não veio não muda), mas o que veio não pode ser null; campo extra proibido. */
	static UsuarioIn lerUsuarioUpdate(JsonNode corpo, Erros erros) {
		return lerUsuario(corpo, erros, false);
	}

	private static UsuarioIn lerUsuario(JsonNode corpo, Erros erros, boolean criacao) {
		var base = Pydantic.loc("body");
		JsonNode obj = objeto(corpo, base, erros);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		String login = null;
		String nome = null;
		boolean ativo = true;
		Map<String, String> grade = Map.of();
		var enviados = new java.util.LinkedHashSet<String>();
		if (obj.has("login")) {
			enviados.add("login");
			login = lerLogin(obj.get("login"), Pydantic.loc(base, "login"), erros);
		}
		else if (criacao) {
			Pydantic.faltando(erros, Pydantic.loc(base, "login"));
		}
		if (obj.has("nome")) {
			enviados.add("nome");
			nome = Pydantic.texto(erros, Pydantic.loc(base, "nome"), obj.get("nome"), true, 1, LIMITE_NOME, null);
		}
		else if (criacao) {
			Pydantic.faltando(erros, Pydantic.loc(base, "nome"));
		}
		if (obj.has("ativo")) {
			enviados.add("ativo");
			Boolean valor = Pydantic.booleano(erros, Pydantic.loc(base, "ativo"), obj.get("ativo"));
			ativo = valor == null || valor;
		}
		if (obj.has("permissoes")) {
			enviados.add("permissoes");
			grade = lerGrade(obj.get("permissoes"), Pydantic.loc(base, "permissoes"), erros);
		}
		Pydantic.extraProibido(erros, base, obj, CAMPOS_DO_USUARIO);
		return erros.tamanho() > antes ? null : new UsuarioIn(login, nome, ativo, grade, enviados);
	}

	/** Login = str + validar_login: o texto normalizado, ou o ValueError do Python (type value_error). */
	private static String lerLogin(JsonNode no, List<Object> loc, Erros erros) {
		String texto = Pydantic.texto(erros, loc, no, false, null, null, null);
		if (texto == null) {
			return null;
		}
		String login = normalizarLogin(texto);
		if (login == null) {
			erros.adicionar(loc, "Value error, o login tem de 3 a 60 caracteres: letras sem acento, dígitos e . _ @ -");
			return null;
		}
		if (login.equals(LOGIN_MASTER)) {
			erros.adicionar(loc, "Value error, o login '" + LOGIN_MASTER + "' é reservado ao administrador");
			return null;
		}
		return login;
	}

	/** dict[str, Nivel]: cada valor tem de ser exatamente nenhum, ver ou editar (loc leva a chave). */
	private static Map<String, String> lerGrade(JsonNode no, List<Object> loc, Erros erros) {
		if (!no.isObject()) {
			erros.adicionar(loc, "Input should be a valid dictionary");
			return Map.of();
		}
		var grade = new LinkedHashMap<String, String>();
		for (String funcao : no.propertyNames()) {
			JsonNode nivel = no.get(funcao);
			if (nivel.isString() && NIVEIS.contains(nivel.asString())) {
				grade.put(funcao, nivel.asString());
			}
			else {
				erros.adicionar(Pydantic.loc(loc, funcao), "Input should be 'nenhum', 'ver' or 'editar'");
			}
		}
		return grade;
	}

	private static JsonNode objeto(JsonNode corpo, List<Object> base, Erros erros) {
		return corpo == null ? null : Pydantic.objeto(erros, base, corpo);
	}

	// --- PasseIn ---

	static final int LIMITE_DO_PASSE = 4096;
	private static final JsonMapper LEITOR = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

	/**
	 * O corpo do {@code PasseIn} lido com o Jackson, sobre os BYTES: JSON inválido e erros do modelo saem com loc prefixado
	 * por body e nunca com o valor (o passe, mesmo inválido, não volta numa resposta).
	 */
	static String lerPasseIn(byte[] corpo) {
		var base = Pydantic.loc("body");
		var erros = new Erros();
		JsonNode lido;
		try {
			lido = LEITOR.readTree(corpo);
		}
		catch (JacksonException invalido) {
			erros.adicionar(base, "JSON decode error");
			erros.lancarSeHouver();
			return null;
		}
		if (lido == null || lido.isMissingNode()) {
			erros.adicionar(base, "JSON decode error");
			erros.lancarSeHouver();
			return null;
		}
		if (!lido.isObject()) {
			erros.adicionar(base, "Input should be an object");
			erros.lancarSeHouver();
			return null;
		}
		var local = Pydantic.loc(base, "passe");
		JsonNode no = lido.get("passe");
		if (no == null) {
			erros.adicionar(local, "Field required");
		}
		else if (!no.isString()) {
			erros.adicionar(local, "Input should be a valid string");
		}
		else if (PythonTexto.tamanho(no.asString()) < 1) {
			erros.adicionar(local, "String should have at least 1 character");
		}
		else if (PythonTexto.tamanho(no.asString()) > LIMITE_DO_PASSE) {
			erros.adicionar(local, "String should have at most " + LIMITE_DO_PASSE + " characters");
		}
		else {
			return no.asString();
		}
		erros.lancarSeHouver();
		return null;
	}
}
