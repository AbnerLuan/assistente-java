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
import tools.jackson.databind.JsonNode;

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
			Pydantic.faltando(erros, Pydantic.loc(base, "senha"), obj);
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
			Pydantic.faltando(erros, Pydantic.loc(base, nome), obj);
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
			Pydantic.faltando(erros, Pydantic.loc(base, "login"), obj);
		}
		if (obj.has("nome")) {
			enviados.add("nome");
			nome = Pydantic.texto(erros, Pydantic.loc(base, "nome"), obj.get("nome"), true, 1, LIMITE_NOME, null);
		}
		else if (criacao) {
			Pydantic.faltando(erros, Pydantic.loc(base, "nome"), obj);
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
			erros.adicionar("value_error", loc,
					"Value error, o login tem de 3 a 60 caracteres: letras sem acento, dígitos e . _ @ -", no);
			return null;
		}
		if (login.equals(LOGIN_MASTER)) {
			erros.adicionar("value_error", loc, "Value error, o login '" + LOGIN_MASTER + "' é reservado ao administrador",
					no);
			return null;
		}
		return login;
	}

	/** dict[str, Nivel]: cada valor tem de ser exatamente nenhum, ver ou editar (loc leva a chave). */
	private static Map<String, String> lerGrade(JsonNode no, List<Object> loc, Erros erros) {
		if (!no.isObject()) {
			erros.adicionar("dict_type", loc, "Input should be a valid dictionary", no);
			return Map.of();
		}
		var grade = new LinkedHashMap<String, String>();
		for (String funcao : no.propertyNames()) {
			JsonNode nivel = no.get(funcao);
			if (nivel.isString() && NIVEIS.contains(nivel.asString())) {
				grade.put(funcao, nivel.asString());
			}
			else {
				erros.adicionar("literal_error", Pydantic.loc(loc, funcao), "Input should be 'nenhum', 'ver' or 'editar'",
						nivel, Map.of("expected", "'nenhum', 'ver' or 'editar'"));
			}
		}
		return grade;
	}

	private static JsonNode objeto(JsonNode corpo, List<Object> base, Erros erros) {
		return corpo == null ? null : Pydantic.objeto(erros, base, corpo);
	}

	// --- PasseIn (rotas.py:575-587, D8 da spec 09) ---

	static final int LIMITE_DO_PASSE = 4096;

	/**
	 * O {@code PasseIn.model_validate_json} sobre os BYTES, no formato do pydantic-core: JSON inválido e erros do modelo saem
	 * com loc prefixado por body e nunca com o input (o passe, mesmo inválido, não volta numa resposta).
	 */
	static String lerPasseIn(byte[] corpo) {
		var base = Pydantic.loc("body");
		var erros = new Erros();
		Object lido;
		try {
			lido = br.com.confirmia.assistente.sessao.JsonDoJiter.ler(corpo);
		}
		catch (br.com.confirmia.assistente.sessao.JsonDoJiter.JsonInvalido invalido) {
			erros.adicionar("json_invalid", base, invalido.getMessage(), null);
			erros.lancarSeHouver();
			return null;
		}
		if (!(lido instanceof Map<?, ?> objeto)) {
			erros.adicionar("model_type", base, "Input should be an object", null);
			erros.lancarSeHouver();
			return null;
		}
		var local = Pydantic.loc(base, "passe");
		if (!objeto.containsKey("passe")) {
			erros.adicionar("missing", local, "Field required", null);
		}
		else if (!(objeto.get("passe") instanceof String passe)) {
			erros.adicionar("string_type", local, "Input should be a valid string", null);
		}
		else if (PythonTexto.tamanho(passe) < 1) {
			erros.adicionar("string_too_short", local, "String should have at least 1 character", null);
		}
		else if (PythonTexto.tamanho(passe) > LIMITE_DO_PASSE) {
			erros.adicionar("string_too_long", local, "String should have at most " + LIMITE_DO_PASSE + " characters", null);
		}
		else {
			return passe;
		}
		erros.lancarSeHouver();
		return null;
	}
}
