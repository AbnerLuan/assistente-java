package br.com.confirmia.assistente.agentes;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import br.com.confirmia.assistente.base.texto.PythonTexto;

/**
 * O {@code datetime.strptime(x, "%Y-%m-%dT%H:%M")} do Python 3.13 (agentes.py:57-61): o mesmo regex do {@code _strptime}
 * (campos de 1 ou 2 dígitos, espaço antes do dia, {@code T} sem diferenciar a caixa, dígito Unicode só onde o regex tem
 * {@code \d}) e as mesmas mensagens de erro.
 */
public final class Strptime {

	private static final String FORMATO = "'%Y-%m-%dT%H:%M'";
	private static final Pattern REGEX = Pattern.compile("(\\d\\d\\d\\d)-(1[0-2]|0[1-9]|[1-9])-(3[0-1]|[1-2]\\d|0[1-9]|[1-9]| [1-9])"
			+ "[Tt](2[0-3]|[0-1]\\d|\\d| \\d):([0-5]\\d|\\d)", Pattern.UNICODE_CHARACTER_CLASS);

	private Strptime() {
	}

	public static LocalDateTime analisar(String texto) {
		Matcher m = REGEX.matcher(texto);
		if (!m.lookingAt()) {
			throw new IllegalArgumentException("time data " + PythonTexto.repr(texto) + " does not match format " + FORMATO);
		}
		if (m.end() != texto.length()) {
			throw new IllegalArgumentException("unconverted data remains: " + texto.substring(m.end()));
		}
		int ano = numero(m.group(1));
		int mes = numero(m.group(2));
		int dia = numero(m.group(3));
		int hora = numero(m.group(4));
		int minuto = numero(m.group(5));
		if (ano == 0) {
			throw new IllegalArgumentException("year 0 is out of range");
		}
		try {
			LocalDate data = LocalDate.of(ano, mes, dia);
			return data.atTime(hora, minuto);
		}
		catch (DateTimeException foraDoCalendario) {
			throw new IllegalArgumentException("day is out of range for month");
		}
	}

	/** O {@code int()} do campo: dígitos de qualquer escrita, com espaço antes do dia. */
	private static int numero(String campo) {
		int valor = 0;
		for (int i = 0; i < campo.length();) {
			int c = campo.codePointAt(i);
			i += Character.charCount(c);
			if (c != ' ') {
				valor = valor * 10 + Character.digit(c, 10);
			}
		}
		return valor;
	}
}
