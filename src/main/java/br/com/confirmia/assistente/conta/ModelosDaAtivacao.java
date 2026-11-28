package br.com.confirmia.assistente.conta;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.equipe.provisionamento.AceitesDoCadastro.AceiteDoPedido;
import br.com.confirmia.assistente.base.equipe.provisionamento.FormularioDeAtivacao;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import tools.jackson.databind.JsonNode;

/** Os corpos das rotas do formulário de ativação, na validação de sempre (422 com {@code loc}, campo extra proibido). */
final class ModelosDaAtivacao {

	private ModelosDaAtivacao() {
	}

	/** {@code {"respostas": {...}}}: o rascunho inteiro (as respostas novas substituem as de antes). */
	static @Nullable Map<String, String> lerRascunho(JsonNode corpo, Erros erros, FormularioDeAtivacao formulario) {
		var base = Pydantic.loc("body");
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		Map<String, String> respostas = null;
		var loc = Pydantic.loc(base, "respostas");
		if (obj.has("respostas")) {
			respostas = formulario.lerCorpo(obj.get("respostas"), erros, loc);
		}
		else {
			Pydantic.faltando(erros, loc);
		}
		Pydantic.extraProibido(erros, base, obj, Set.of("respostas"));
		return erros.tamanho() > antes ? null : Objects.requireNonNull(respostas);
	}

	/** {@code {"aceites": [{"documento", "versao"}]}}: os documentos que quem envia aceita. */
	static @Nullable List<AceiteDoPedido> lerEnvio(JsonNode corpo, Erros erros) {
		var base = Pydantic.loc("body");
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		var aceites = ModelosDaConta.lerAceites(obj, base, erros);
		Pydantic.extraProibido(erros, base, obj, Set.of("aceites"));
		return erros.tamanho() > antes ? null : Objects.requireNonNull(aceites);
	}
}
