package br.com.confirmia.assistente.equipe;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.equipe.provisionamento.EmailDeLogin;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import tools.jackson.databind.JsonNode;

/** Os corpos das rotas da equipe sobre clientes, na validação de sempre (422 com {@code loc}, campo extra proibido). */
final class ModelosDaEquipe {

	static final int LIMITE_NOME = 120;
	private static final Set<String> CAMPOS_DO_CLIENTE = Set.of("nome", "nicho", "responsavel");
	private static final Set<String> CAMPOS_DO_RESPONSAVEL = Set.of("nome", "email");
	private static final Set<String> CAMPOS_DO_ACEITE = Set.of("documento", "versao", "evidencia");

	private ModelosDaEquipe() {
	}

	record ClienteIn(String nome, String nicho, String responsavelNome, String responsavelEmail) {
	}

	record AceiteManualIn(String documento, String versao, String evidencia) {
	}

	static @Nullable ClienteIn lerCliente(JsonNode corpo, Erros erros, List<String> nichos) {
		var base = Pydantic.loc("body");
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		@Nullable
		String nome = texto(obj, "nome", base, erros, LIMITE_NOME);
		@Nullable
		String nicho = null;
		if (obj.has("nicho")) {
			nicho = Pydantic.literal(erros, Pydantic.loc(base, "nicho"), obj.get("nicho"), nichos);
		}
		else {
			Pydantic.faltando(erros, Pydantic.loc(base, "nicho"));
		}
		@Nullable
		String responsavelNome = null;
		@Nullable
		String email = null;
		if (obj.has("responsavel")) {
			var locResp = Pydantic.loc(base, "responsavel");
			JsonNode resp = Pydantic.objeto(erros, locResp, obj.get("responsavel"));
			if (resp != null) {
				responsavelNome = texto(resp, "nome", locResp, erros, LIMITE_NOME);
				email = lerEmail(resp, locResp, erros);
				Pydantic.extraProibido(erros, locResp, resp, CAMPOS_DO_RESPONSAVEL);
			}
		}
		else {
			Pydantic.faltando(erros, Pydantic.loc(base, "responsavel"));
		}
		Pydantic.extraProibido(erros, base, obj, CAMPOS_DO_CLIENTE);
		return erros.tamanho() > antes ? null : new ClienteIn(Objects.requireNonNull(nome), Objects.requireNonNull(nicho),
				Objects.requireNonNull(responsavelNome), Objects.requireNonNull(email));
	}

	static @Nullable AceiteManualIn lerAceiteManual(JsonNode corpo, Erros erros) {
		var base = Pydantic.loc("body");
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		@Nullable
		String documento = textoComPadrao(obj, "documento", base, erros, 60, "[a-z0-9][a-z0-9-]*");
		@Nullable
		String versao = textoComPadrao(obj, "versao", base, erros, 30, "[A-Za-z0-9][A-Za-z0-9.-]*");
		@Nullable
		String evidencia = texto(obj, "evidencia", base, erros, 500);
		Pydantic.extraProibido(erros, base, obj, CAMPOS_DO_ACEITE);
		return erros.tamanho() > antes ? null
				: new AceiteManualIn(Objects.requireNonNull(documento), Objects.requireNonNull(versao), Objects.requireNonNull(evidencia));
	}

	private static @Nullable String lerEmail(JsonNode obj, List<Object> base, Erros erros) {
		var loc = Pydantic.loc(base, "email");
		if (!obj.has("email")) {
			Pydantic.faltando(erros, loc);
			return null;
		}
		@Nullable
		String texto = Pydantic.texto(erros, loc, obj.get("email"), false, null, null, null);
		if (texto == null) {
			return null;
		}
		@Nullable
		String email = EmailDeLogin.normalizar(texto);
		if (email == null) {
			erros.adicionar(loc, "Value error, use um e-mail de 3 a 60 caracteres: letras sem acento, dígitos e . _ @ - (sem +)");
		}
		return email;
	}

	private static @Nullable String texto(JsonNode obj, String campo, List<Object> base, Erros erros, int maximo) {
		return textoComPadrao(obj, campo, base, erros, maximo, null);
	}

	private static @Nullable String textoComPadrao(JsonNode obj, String campo, List<Object> base, Erros erros, int maximo, @Nullable String padrao) {
		if (!obj.has(campo)) {
			Pydantic.faltando(erros, Pydantic.loc(base, campo));
			return null;
		}
		return Pydantic.texto(erros, Pydantic.loc(base, campo), obj.get(campo), true, 1, maximo, padrao);
	}
}
