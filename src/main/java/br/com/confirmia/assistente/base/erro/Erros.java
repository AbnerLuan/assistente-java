package br.com.confirmia.assistente.base.erro;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

import tools.jackson.databind.JsonNode;

/** Acumula os erros de uma validação (o pydantic reporta todos, na ordem: caminho, depois corpo, campo a campo). */
public final class Erros {

	private final List<ErroDeCampo> lista = new ArrayList<>();
	private @Nullable JsonNode corpoVigiado;

	public void adicionar(List<Object> loc, String msg) {
		lista.add(new ErroDeCampo(loc, msg));
	}

	public boolean vazio() {
		return lista.isEmpty();
	}

	public int tamanho() {
		return lista.size();
	}

	/** O 422 com os erros registrados, para quem vai lançá-lo ({@code throw erros.excecao()}). */
	public ErroDeValidacao excecao() {
		return new ErroDeValidacao(lista);
	}

	/** O corpo cujo texto não pode ter NUL: conferido em {@link #lancarSeHouver()}, depois dos erros de validação (que têm mensagem própria). */
	void vigiarNul(JsonNode corpo) {
		this.corpoVigiado = corpo;
	}

	/** Lança o 422 se algum erro foi registrado; sem erro, o 422 do NUL no corpo vigiado (decisão do dono, 2026-11-24). */
	public void lancarSeHouver() {
		if (!lista.isEmpty()) {
			throw new ErroDeValidacao(lista);
		}
		if (corpoVigiado != null) {
			Pydantic.recusarNul(corpoVigiado);
		}
	}
}
