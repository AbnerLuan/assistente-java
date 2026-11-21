package br.com.confirmia.assistente.logs;

import org.springframework.stereotype.Component;

/** STUB da spec 18b (D7): o expurgo do log_servidor (mais de 7 dias). Ainda nao implementado. */
@Component
public class RepositorioDeLogs {

	/** Apaga os registros com mais de 7 dias (pelo Clock) e devolve quantos. */
	public int expurgar() {
		throw new UnsupportedOperationException("spec 18b: expurgar ainda nao implementado");
	}
}
