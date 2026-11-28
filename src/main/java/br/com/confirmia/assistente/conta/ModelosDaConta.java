package br.com.confirmia.assistente.conta;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.equipe.provisionamento.EmailDeLogin;
import br.com.confirmia.assistente.base.equipe.provisionamento.AceitesDoCadastro.AceiteDoPedido;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import tools.jackson.databind.JsonNode;

/** Os corpos das rotas públicas do cadastro, na validação de sempre (422 com {@code loc}, campo extra proibido). */
final class ModelosDaConta {

	static final int LIMITE_NOME = 100;
	static final int LIMITE_SENHA_RECEBIDA = 1024;
	private static final int LIMITE_TOKEN = 200;
	private static final int LIMITE_DE_ACEITES = 10;
	private static final Set<String> CAMPOS_DO_CADASTRO = Set.of("nome", "email", "site");
	private static final Set<String> CAMPOS_DO_ACEITE = Set.of("documento", "versao");
	private static final String EMAIL_INVALIDO = "Value error, use outro e-mail: de 3 a 60 caracteres, letras sem acento, dígitos e . _ @ - (sem +)";

	private ModelosDaConta() {
	}

	/** O cadastro; {@code isca} é o campo escondido do formulário: preenchido, o pedido é de robô. */
	record CadastroIn(String nome, String email, boolean isca) {
	}

	record VerificacaoIn(String token, String senha, List<AceiteDoPedido> aceites) {
	}

	record RedefinicaoIn(String token, String senha) {
	}

	/** A troca do código do Google (C4): o código e, na segunda volta do usuário novo, os aceites ({@code null} na primeira). */
	record TrocaDoGoogleIn(String codigo, @Nullable List<AceiteDoPedido> aceites) {
	}

	/** Só o campo isca, lido antes do resto: preenchido, o cadastro responde 202 sem validar nem gravar nada. */
	static boolean iscaPreenchida(JsonNode corpo) {
		if (!corpo.isObject()) {
			return false;
		}
		JsonNode site = corpo.get("site");
		return site != null && !site.isNull() && !(site.isString() && site.asString().isBlank());
	}

	static @Nullable CadastroIn lerCadastro(JsonNode corpo, Erros erros) {
		var base = Pydantic.loc("body");
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		@Nullable
		String nome = obrigatorio(obj, "nome", base, erros, true, 1, LIMITE_NOME);
		@Nullable
		String email = lerEmail(obj, base, erros);
		Pydantic.extraProibido(erros, base, obj, CAMPOS_DO_CADASTRO);
		return erros.tamanho() > antes ? null
				: new CadastroIn(Objects.requireNonNull(nome), Objects.requireNonNull(email), false);
	}

	static @Nullable String lerSoEmail(JsonNode corpo, Erros erros) {
		var base = Pydantic.loc("body");
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		String email = lerEmail(obj, base, erros);
		Pydantic.extraProibido(erros, base, obj, Set.of("email"));
		return erros.tamanho() > antes ? null : email;
	}

	static @Nullable VerificacaoIn lerVerificacao(JsonNode corpo, Erros erros) {
		var base = Pydantic.loc("body");
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		@Nullable
		String token = obrigatorio(obj, "token", base, erros, false, null, LIMITE_TOKEN);
		@Nullable
		String senha = obrigatorio(obj, "senha", base, erros, false, null, LIMITE_SENHA_RECEBIDA);
		var aceites = lerAceites(obj, base, erros);
		Pydantic.extraProibido(erros, base, obj, Set.of("token", "senha", "aceites"));
		return erros.tamanho() > antes ? null
				: new VerificacaoIn(Objects.requireNonNull(token), Objects.requireNonNull(senha), Objects.requireNonNull(aceites));
	}

	static @Nullable RedefinicaoIn lerRedefinicao(JsonNode corpo, Erros erros) {
		var base = Pydantic.loc("body");
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		@Nullable
		String token = obrigatorio(obj, "token", base, erros, false, null, LIMITE_TOKEN);
		@Nullable
		String senha = obrigatorio(obj, "senha", base, erros, false, null, LIMITE_SENHA_RECEBIDA);
		Pydantic.extraProibido(erros, base, obj, Set.of("token", "senha"));
		return erros.tamanho() > antes ? null : new RedefinicaoIn(Objects.requireNonNull(token), Objects.requireNonNull(senha));
	}

	static @Nullable TrocaDoGoogleIn lerTrocaDoGoogle(JsonNode corpo, Erros erros) {
		var base = Pydantic.loc("body");
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		@Nullable
		String codigo = obrigatorio(obj, "codigo", base, erros, false, null, LIMITE_TOKEN);
		@Nullable
		List<AceiteDoPedido> aceites = obj.get("aceites") == null || obj.get("aceites").isNull() ? null : lerAceites(obj, base, erros);
		Pydantic.extraProibido(erros, base, obj, Set.of("codigo", "aceites"));
		return erros.tamanho() > antes ? null : new TrocaDoGoogleIn(Objects.requireNonNull(codigo), aceites);
	}

	private static @Nullable String lerEmail(JsonNode obj, List<Object> base, Erros erros) {
		var loc = Pydantic.loc(base, "email");
		if (!obj.has("email")) {
			Pydantic.faltando(erros, loc);
			return null;
		}
		@Nullable
		String texto = Pydantic.texto(erros, loc, obj.get("email"), false, null, 1024, null);
		if (texto == null) {
			return null;
		}
		@Nullable
		String email = EmailDeLogin.normalizar(texto);
		if (email == null) {
			erros.adicionar(loc, EMAIL_INVALIDO);
		}
		return email;
	}

	static @Nullable List<AceiteDoPedido> lerAceites(JsonNode obj, List<Object> base, Erros erros) {
		var loc = Pydantic.loc(base, "aceites");
		JsonNode lista = obj.get("aceites");
		if (lista == null) {
			Pydantic.faltando(erros, loc);
			return null;
		}
		if (!lista.isArray()) {
			erros.adicionar(loc, "Input should be a valid list");
			return null;
		}
		if (lista.size() > LIMITE_DE_ACEITES) {
			erros.adicionar(loc, "List should have at most " + LIMITE_DE_ACEITES + " items after validation, not " + lista.size());
			return null;
		}
		var aceites = new ArrayList<AceiteDoPedido>();
		int antes = erros.tamanho();
		for (int i = 0; i < lista.size(); i++) {
			var locItem = Pydantic.loc(loc, i);
			JsonNode item = Pydantic.objeto(erros, locItem, lista.get(i));
			if (item == null) {
				continue;
			}
			@Nullable
			String documento = obrigatorio(item, "documento", locItem, erros, true, 1, 60);
			@Nullable
			String versao = obrigatorio(item, "versao", locItem, erros, true, 1, 30);
			Pydantic.extraProibido(erros, locItem, item, CAMPOS_DO_ACEITE);
			if (documento != null && versao != null) {
				aceites.add(new AceiteDoPedido(documento, versao));
			}
		}
		return erros.tamanho() > antes ? null : aceites;
	}

	private static @Nullable String obrigatorio(JsonNode obj, String campo, List<Object> base, Erros erros, boolean strip, @Nullable Integer minimo,
			int maximo) {
		if (!obj.has(campo)) {
			Pydantic.faltando(erros, Pydantic.loc(base, campo));
			return null;
		}
		return Pydantic.texto(erros, Pydantic.loc(base, campo), obj.get(campo), strip, minimo, maximo, null);
	}
}
