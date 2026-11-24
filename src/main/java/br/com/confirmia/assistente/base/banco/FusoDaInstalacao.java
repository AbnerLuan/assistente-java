package br.com.confirmia.assistente.base.banco;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.springframework.core.env.Environment;

/**
 * O fuso da instalação (spec F1c, D2): a chave {@code assistente.fuso}, padrão o fuso da JVM (o de hoje). É a única fonte do fuso do
 * {@code Clock}, da sessão do PostgreSQL (o texto de data sem fuso que o código grava vale nele) e do adaptador da borda (a data sai
 * como texto nele).
 */
public final class FusoDaInstalacao {

	public static final String CHAVE = "assistente.fuso";

	private FusoDaInstalacao() {
	}

	public static ZoneId de(Environment ambiente) {
		String valor = ambiente.getProperty(CHAVE, "").strip();
		if (valor.isEmpty()) {
			return ZoneId.systemDefault();
		}
		try {
			ZoneId fuso = ZoneId.of(valor);
			if (fuso instanceof ZoneOffset) {
				// O PostgreSQL lê "+03:00" no sentido contrário (POSIX): só nome de região
				throw new DateTimeException("deslocamento fixo");
			}
			return fuso;
		}
		catch (DateTimeException invalido) {
			throw new IllegalStateException("assistente.fuso inválido: não é um fuso conhecido (use o nome da região, ex.: America/Sao_Paulo, UTC)");
		}
	}
}
