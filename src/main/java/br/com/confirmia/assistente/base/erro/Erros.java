package br.com.confirmia.assistente.base.erro;

import java.util.ArrayList;
import java.util.List;

/** Acumula os erros de uma validação (o pydantic reporta todos, na ordem: caminho, depois corpo, campo a campo). */
public final class Erros {

	private final List<ErroDeCampo> lista = new ArrayList<>();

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

	/** Lança o 422 se algum erro foi registrado. */
	public void lancarSeHouver() {
		if (!lista.isEmpty()) {
			throw new ErroDeValidacao(lista);
		}
	}
}
