package br.com.confirmia.assistente.agentes;

import br.com.confirmia.assistente.base.texto.PythonTexto;

/** O {@code nome_da_copia} do rotas.py: "base (cópia N)", com a base cortada para a cópia caber em 100 pontos de código. */
public final class NomeDaCopia {

	public static final int LIMITE_NOME = 100;

	private NomeDaCopia() {
	}

	/** {@code numero} é "" ou " 2", " 3"... */
	public static String de(String base, String numero) {
		String sufixo = " (cópia" + numero + ")";
		int cabe = Math.max(LIMITE_NOME - PythonTexto.tamanho(sufixo), 0);
		int fim = base.offsetByCodePoints(0, Math.min(cabe, PythonTexto.tamanho(base)));
		return PythonTexto.rstrip(base.substring(0, fim)) + sufixo;
	}
}
