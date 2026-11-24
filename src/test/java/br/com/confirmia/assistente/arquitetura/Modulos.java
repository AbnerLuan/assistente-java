package br.com.confirmia.assistente.arquitetura;

import java.util.Set;

import com.tngtech.archunit.core.domain.JavaClass;

/**
 * Convenções de pacote das regras de arquitetura (spec 22b): módulo = primeiro pacote abaixo da raiz. {@code compat} e {@code base} são os
 * pacotes compartilhados que a ADR-001 prevê; hoje não existem, e as regras já os tratam como liberados.
 */
final class Modulos {

	static final String RAIZ = "br.com.confirmia.assistente";

	static final Set<String> COMPARTILHADOS = Set.of("compat", "base");

	private Modulos() {
	}

	/** Nome do módulo da classe ("nucleo", "webhook"...) ou "" se ela está direto na raiz ou fora dela. */
	static String modulo(JavaClass classe) {
		return modulo(classe.getPackageName());
	}

	static String modulo(String pacote) {
		if (!pacote.startsWith(RAIZ + ".")) {
			return "";
		}
		String resto = pacote.substring(RAIZ.length() + 1);
		int ponto = resto.indexOf('.');
		return ponto < 0 ? resto : resto.substring(0, ponto);
	}

	/** O pacote é subpacote de um módulo (não a raiz dele)? */
	static boolean ehSubpacoteDeModulo(String pacote) {
		return pacote.startsWith(RAIZ + ".") && pacote.indexOf('.', RAIZ.length() + 1) > 0;
	}
}
