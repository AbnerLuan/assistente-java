package br.com.confirmia.assistente.logs;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import br.com.confirmia.assistente.base.erro.ErroHttp;

/**
 * O instante() do rotas.py: data ou data e hora ISO (com fuso vira a hora local do processo) no formato gravado em
 * log_servidor (milissegundos). Aceita as formas comuns do datetime.fromisoformat do Python (extensa e básica,
 * separador T, t ou espaço, Z ou deslocamento); datas de semana ISO não. Anos fora de 1..9999 são 422.
 */
final class Instantes {

	private static final Pattern ISO = Pattern.compile("(\\d{4})-?(\\d{2})-?(\\d{2})"
			+ "(?:[Tt ](\\d{2})(?::?(\\d{2})(?::?(\\d{2})(?:[.,](\\d+))?)?)?"
			+ "(Z|z|[+-]\\d{2}(?::?\\d{2}(?::?\\d{2})?)?)?)?");
	private static final DateTimeFormatter MILISSEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS");

	private Instantes() {
	}

	static String converter(String valor, String campo, boolean fimDoDia, ZoneId zonaLocal) {
		if (valor == null) {
			return null;
		}
		String limpo = valor.strip();
		try {
			Matcher m = ISO.matcher(limpo);
			if (!m.matches()) {
				throw new DateTimeException("formato");
			}
			int hora = m.group(4) == null ? 0 : Integer.parseInt(m.group(4));
			int minuto = m.group(5) == null ? 0 : Integer.parseInt(m.group(5));
			int segundo = m.group(6) == null ? 0 : Integer.parseInt(m.group(6));
			int nano = 0;
			if (m.group(7) != null) {
				nano = Integer.parseInt((m.group(7) + "000000000").substring(0, 9)); // além de nanossegundos o Python também trunca
			}
			LocalDateTime momento = LocalDateTime.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)),
					Integer.parseInt(m.group(3)), hora, minuto, segundo, nano);
			if (m.group(8) != null) {
				momento = momento.atOffset(deslocamento(m.group(8))).atZoneSameInstant(zonaLocal).toLocalDateTime();
			}
			if (fimDoDia && limpo.length() <= 10) {
				momento = momento.plusDays(1);
			}
			if (momento.getYear() < 1 || momento.getYear() > 9999) {
				throw new DateTimeException("ano");
			}
			return momento.format(MILISSEGUNDOS);
		}
		catch (DateTimeException | NumberFormatException erro) {
			// Sem eco do valor
			throw new ErroHttp(422, campo + " deve ser uma data ou data e hora ISO");
		}
	}

	private static ZoneOffset deslocamento(String texto) {
		if (texto.equalsIgnoreCase("Z")) {
			return ZoneOffset.UTC;
		}
		String digitos = texto.substring(1).replace(":", "");
		int horas = Integer.parseInt(digitos.substring(0, 2));
		int minutos = digitos.length() >= 4 ? Integer.parseInt(digitos.substring(2, 4)) : 0;
		int segundos = digitos.length() >= 6 ? Integer.parseInt(digitos.substring(4, 6)) : 0;
		int sinal = texto.charAt(0) == '-' ? -1 : 1;
		return ZoneOffset.ofHoursMinutesSeconds(sinal * horas, sinal * minutos, sinal * segundos);
	}
}
