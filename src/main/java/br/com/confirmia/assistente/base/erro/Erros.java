package br.com.confirmia.assistente.base.erro;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Acumula os erros de uma validação (o pydantic reporta todos, na ordem: caminho, depois corpo, campo a campo). */
public final class Erros {

	private final List<ErroDeCampo> lista = new ArrayList<>();

	public void adicionar(String tipo, List<Object> loc, String msg, Object entrada) {
		lista.add(new ErroDeCampo(tipo, loc, msg, entrada, null));
	}

	public void adicionar(String tipo, List<Object> loc, String msg, Object entrada, Map<String, Object> ctx) {
		lista.add(new ErroDeCampo(tipo, loc, msg, entrada, ctx));
	}

	public boolean vazio() {
		return lista.isEmpty();
	}

	public int tamanho() {
		return lista.size();
	}

	/** Lança o 422 se algum erro foi registrado. */
	public void lancarSeHouver() {
		if (!lista.isEmpty()) {
			throw new ErroDeValidacao(lista);
		}
	}
}
