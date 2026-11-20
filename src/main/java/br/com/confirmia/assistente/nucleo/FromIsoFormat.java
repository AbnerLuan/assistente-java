package br.com.confirmia.assistente.nucleo;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Year;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * O {@code datetime.fromisoformat} do Python 3.13 (porte do {@code _pydatetime}): formato básico, frações de 1 a 6 dígitos,
 * {@code Z}, fuso com minutos e segundos e semanas ISO. Só dígitos ASCII valem (como o módulo em C). O que o Python não lê é
 * {@link IllegalArgumentException} (o ValueError).
 */
public final class FromIsoFormat {

	/** O instante lido: a hora de parede e, se tinha fuso, o deslocamento em microssegundos. */
	public record Momento(LocalDateTime local, int micro, Long deslocamentoEmMicros) {

		public boolean comFuso() {
			return deslocamentoEmMicros != null;
		}
	}

	private static final int[] CORRECAO = { 100000, 10000, 1000, 100, 10 };

	private FromIsoFormat() {
	}

	public static Momento ler(String texto) {
		if (texto.length() < 7) {
			throw invalido(texto);
		}
		int[] data;
		int separador;
		try {
			separador = separador(texto);
			data = analisarData(texto.substring(0, separador));
		}
		catch (IllegalArgumentException | StringIndexOutOfBoundsException erro) {
			throw invalido(texto);
		}
		long[] hora = { 0, 0, 0, 0 };
		Long deslocamento = null;
		// Com o separador na string a hora é lida, mesmo vazia ("2026-10-12T" não vale): como o módulo em C
		if (texto.length() > separador) {
			try {
				deslocamento = analisarHora(texto.substring(separador + 1), hora);
			}
			catch (IllegalArgumentException | StringIndexOutOfBoundsException erro) {
				throw invalido(texto);
			}
		}
		return montar(data, hora, deslocamento, texto);
	}

	private static Momento montar(int[] d, long[] h, Long deslocamento, String texto) {
		int ano = d[0];
		int mes = d[1];
		int dia = d[2];
		if (ano < 1 || ano > 9999 || mes < 1 || mes > 12 || dia < 1 || dia > Year.of(ano).atMonth(mes).lengthOfMonth()
				|| h[0] > 23 || h[1] > 59 || h[2] > 59 || h[3] > 999999) {
			throw new IllegalArgumentException("valor fora do intervalo: " + texto);
		}
		if (deslocamento != null && Math.abs(deslocamento) >= 24L * 3600 * 1_000_000) {
			throw new IllegalArgumentException("offset must be a timedelta strictly between -timedelta(hours=24) and timedelta(hours=24)");
		}
		return new Momento(LocalDateTime.of(ano, mes, dia, (int) h[0], (int) h[1], (int) h[2]), (int) h[3], deslocamento);
	}

	/** Converte para o fuso e devolve a hora de parede nele; fora de 0001 a 9999 é o OverflowError do Python. */
	public static LocalDateTime noFuso(Momento m, ZoneId fuso) {
		if (!m.comFuso()) {
			return m.local();
		}
		LocalDateTime utc = m.local().minusNanos(m.deslocamentoEmMicros() * 1000);
		conferirAno(utc);
		LocalDateTime saida = utc.toInstant(ZoneOffset.UTC).atZone(fuso).toLocalDateTime();
		conferirAno(saida);
		return saida;
	}

	private static void conferirAno(LocalDateTime t) {
		if (t.getYear() < 1 || t.getYear() > 9999) {
			throw new ArithmeticException("date value out of range");
		}
	}

	private static IllegalArgumentException invalido(String texto) {
		return new IllegalArgumentException("Invalid isoformat string: " + PythonTexto.repr(texto));
	}

	private static boolean digito(char c) {
		return c >= '0' && c <= '9';
	}

	private static int separador(String s) {
		int n = s.length();
		if (n == 7) {
			return 7;
		}
		if (s.charAt(4) == '-') {
			if (s.charAt(5) == 'W') {
				if (n > 8 && s.charAt(8) == '-') {
					if (n == 9) {
						throw new IllegalArgumentException("Invalid ISO string");
					}
					if (n > 10 && digito(s.charAt(10))) {
						return 8;
					}
					return 10;
				}
				return 8;
			}
			return 10;
		}
		if (s.charAt(4) == 'W') {
			int i = 7;
			while (i < n && digito(s.charAt(i))) {
				i++;
			}
			if (i < 9) {
				return i;
			}
			return i % 2 == 0 ? 7 : 8;
		}
		return 8;
	}

	/** {@code int(s)} só com dígitos ASCII. */
	private static int inteiro(String s) {
		if (s.isEmpty()) {
			throw new IllegalArgumentException("vazio");
		}
		int v = 0;
		for (int i = 0; i < s.length(); i++) {
			if (!digito(s.charAt(i))) {
				throw new IllegalArgumentException("não é dígito");
			}
			v = v * 10 + (s.charAt(i) - '0');
		}
		return v;
	}

	private static String fatia(String s, int de, int ate) {
		if (de >= s.length()) {
			return "";
		}
		return s.substring(de, Math.min(ate, s.length()));
	}

	private static int[] analisarData(String s) {
		if (s.length() != 7 && s.length() != 8 && s.length() != 10) {
			throw new IllegalArgumentException("Invalid isoformat string");
		}
		int ano = inteiro(s.substring(0, 4));
		boolean comSeparador = s.charAt(4) == '-';
		int pos = 4 + (comSeparador ? 1 : 0);
		if (fatia(s, pos, pos + 1).equals("W")) {
			pos++;
			int semana = inteiro(fatia(s, pos, pos + 2));
			pos += 2;
			int diaDaSemana = 1;
			if (s.length() > pos) {
				if (fatia(s, pos, pos + 1).equals("-") != comSeparador) {
					throw new IllegalArgumentException("Inconsistent use of dash separator");
				}
				pos += comSeparador ? 1 : 0;
				diaDaSemana = inteiro(fatia(s, pos, pos + 1));
			}
			return semanaIso(ano, semana, diaDaSemana);
		}
		int mes = inteiro(fatia(s, pos, pos + 2));
		pos += 2;
		if (fatia(s, pos, pos + 1).equals("-") != comSeparador) {
			throw new IllegalArgumentException("Inconsistent use of dash separator");
		}
		pos += comSeparador ? 1 : 0;
		return new int[] { ano, mes, inteiro(fatia(s, pos, pos + 2)) };
	}

	private static int[] semanaIso(int ano, int semana, int dia) {
		if (ano < 1 || ano > 9999) {
			throw new IllegalArgumentException("Year is out of range");
		}
		if (semana < 1 || semana > 52) {
			boolean fora = true;
			if (semana == 53) {
				DayOfWeek primeiro = LocalDate.of(ano, 1, 1).getDayOfWeek();
				if (primeiro == DayOfWeek.THURSDAY || (primeiro == DayOfWeek.WEDNESDAY && Year.isLeap(ano))) {
					fora = false;
				}
			}
			if (fora) {
				throw new IllegalArgumentException("Invalid week");
			}
		}
		if (dia < 1 || dia > 7) {
			throw new IllegalArgumentException("Invalid weekday");
		}
		LocalDate segunda = LocalDate.of(ano, 1, 4).with(DayOfWeek.MONDAY).plusDays((semana - 1) * 7L + (dia - 1));
		return new int[] { segunda.getYear(), segunda.getMonthValue(), segunda.getDayOfMonth() };
	}

	/** HH[:?MM[:?SS[{.,}fff[fff]]]] em {@code saida} (h, m, s, micro). */
	private static void analisarHoraMinutoSegundo(String s, long[] saida) {
		int n = s.length();
		int pos = 0;
		boolean comSeparador = false;
		for (int comp = 0; comp < 3; comp++) {
			if (n - pos < 2) {
				throw new IllegalArgumentException("Incomplete time component");
			}
			saida[comp] = inteiro(s.substring(pos, pos + 2));
			pos += 2;
			String proximo = fatia(s, pos, pos + 1);
			if (comp == 0) {
				comSeparador = proximo.equals(":");
			}
			if (proximo.isEmpty() || comp >= 2) {
				break;
			}
			if (comSeparador && !proximo.equals(":")) {
				throw new IllegalArgumentException("Invalid time separator");
			}
			pos += comSeparador ? 1 : 0;
		}
		if (pos < n) {
			if (s.charAt(pos) != '.' && s.charAt(pos) != ',') {
				throw new IllegalArgumentException("Invalid microsecond component");
			}
			pos++;
			for (int i = pos; i < n; i++) {
				if (!digito(s.charAt(i))) {
					throw new IllegalArgumentException("Non-digit values in fraction");
				}
			}
			int resto = n - pos;
			int analisar = Math.min(resto, 6);
			long micro = inteiro(s.substring(pos, pos + analisar));
			if (analisar < 6) {
				micro *= CORRECAO[analisar - 1];
			}
			saida[3] = micro;
		}
	}

	/** Devolve o deslocamento em microssegundos (null se não há fuso) e preenche a hora. */
	private static Long analisarHora(String tstr, long[] hora) {
		int n = tstr.length();
		if (n < 2) {
			throw new IllegalArgumentException("Isoformat time too short");
		}
		int tzPos = tstr.indexOf('-') + 1;
		if (tzPos == 0) {
			tzPos = tstr.indexOf('+') + 1;
		}
		if (tzPos == 0) {
			tzPos = tstr.indexOf('Z') + 1;
		}
		String horario = tzPos > 0 ? tstr.substring(0, tzPos - 1) : tstr;
		analisarHoraMinutoSegundo(horario, hora);
		if (tzPos == n && tstr.charAt(n - 1) == 'Z') {
			return 0L;
		}
		if (tzPos > 0) {
			String tz = tstr.substring(tzPos);
			if (tz.length() == 0 || tz.length() == 1 || tz.length() == 3) {
				throw new IllegalArgumentException("Malformed time zone string");
			}
			long[] c = { 0, 0, 0, 0 };
			analisarHoraMinutoSegundo(tz, c);
			if (c[0] == 0 && c[1] == 0 && c[2] == 0 && c[3] == 0) {
				return 0L;
			}
			long micros = ((c[0] * 60 + c[1]) * 60 + c[2]) * 1_000_000L + c[3];
			return tstr.charAt(tzPos - 1) == '-' ? -micros : micros;
		}
		return null;
	}
}
