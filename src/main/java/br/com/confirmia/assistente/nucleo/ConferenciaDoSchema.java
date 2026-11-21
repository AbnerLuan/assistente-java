package br.com.confirmia.assistente.nucleo;

import javax.sql.DataSource;

/** STUB da spec 18b (D4): recusa a subida se o schema nao esta na versao 17. Ainda nao implementado. */
public final class ConferenciaDoSchema {

	public static final int VERSAO_DO_SCHEMA = 17;

	private ConferenciaDoSchema() {
	}

	/** Lanca IllegalStateException (com a mensagem da D4) se a versao do banco nao e a esperada. Nunca escreve. */
	public static void conferir(DataSource dados) {
		throw new UnsupportedOperationException("spec 18b: conferir ainda nao implementado");
	}
}
