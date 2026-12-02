package br.com.confirmia.assistente.base.tempo;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.texto.PythonTexto;

/**
 * A parte pura do horário semanal ({@code horario_json}): validar e normalizar o JSON de dias, faixas e feriados, validar o fuso e responder "este
 * momento está numa faixa". Sem Spring e sem {@code Clock}: o atendimento ({@code HorarioComercial}) e a agenda usam o mesmo formato e as mesmas mensagens
 * (são o texto do 422 que o painel mostra).
 *
 * <pre>
 * {"seg": [["08:00", "12:00"], ["13:30", "18:00"]], ..., "dom": [], "feriados": ["2026-12-25"]}
 * </pre>
 */
public final class HorarioSemanal {

	/** Os dias da semana na ordem de {@code datetime.weekday()} (segunda = 0). */
	public static final List<String> DIAS = List.of("seg", "ter", "qua", "qui", "sex", "sab", "dom");
	private static final List<String> CHAVES = List.of("seg", "ter", "qua", "qui", "sex", "sab", "dom", "feriados");
	private static final Pattern HORA = Pattern.compile("([01][0-9]|2[0-3]):[0-5][0-9]");
	private static final Pattern DATA = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
	// Nome IANA (America/Sao_Paulo, UTC, Etc/GMT+3): nada de caminho absoluto, "..", nem espaço
	private static final Pattern FUSO = Pattern.compile("[A-Za-z0-9_+\\-]+(/[A-Za-z0-9_+\\-]+)*");
	private static final Set<String> FUSOS_CONHECIDOS = ZoneId.getAvailableZoneIds();

	/** O ValueError do horario.py. */
	public static class HorarioInvalido extends IllegalArgumentException {

		public HorarioInvalido(String mensagem) {
			super(mensagem);
		}
	}

	private HorarioSemanal() {
	}

	/** O horário normalizado (faixas em ordem, dias na ordem da semana e feriados sem repetição), ou HorarioInvalido. */
	public static Map<String, Object> validarHorario(Object horario) {
		if (!(horario instanceof Map<?, ?> mapa)) {
			throw new HorarioInvalido("horário deve ser um objeto com os dias (seg..dom) e os feriados");
		}
		var desconhecidas = new ArrayList<String>();
		for (Object chave : mapa.keySet()) {
			String nome = String.valueOf(chave);
			if (!CHAVES.contains(nome)) {
				desconhecidas.add(nome);
			}
		}
		if (!desconhecidas.isEmpty()) {
			throw new HorarioInvalido("chave desconhecida no horário: " + cortar(String.join(", ", desconhecidas), 100)
					+ " (use " + String.join(", ", CHAVES) + ")");
		}
		var normalizado = new LinkedHashMap<String, Object>();
		for (String dia : DIAS) {
			if (!mapa.containsKey(dia)) {
				continue;
			}
			if (!(mapa.get(dia) instanceof List<?> faixas)) {
				throw new HorarioInvalido(dia + ": deve ser uma lista de faixas [\"HH:MM\", \"HH:MM\"]");
			}
			var limpas = new ArrayList<List<String>>();
			for (Object faixa : faixas) {
				if (!(faixa instanceof List<?> par) || par.size() != 2 || !horaValida(par.get(0)) || !horaValida(par.get(1))) {
					throw new HorarioInvalido(dia + ": cada faixa é [\"HH:MM\", \"HH:MM\"], de 00:00 a 23:59");
				}
				String inicio = (String) par.get(0);
				String fim = (String) par.get(1);
				if (inicio.compareTo(fim) >= 0) {
					throw new HorarioInvalido(dia + ": a faixa " + inicio + "-" + fim + " termina antes de começar");
				}
				limpas.add(List.of(inicio, fim));
			}
			limpas.sort(Comparator.<List<String>, String>comparing(f -> f.get(0)).thenComparing(f -> f.get(1)));
			for (int i = 1; i < limpas.size(); i++) {
				var anterior = limpas.get(i - 1);
				var seguinte = limpas.get(i);
				if (seguinte.get(0).compareTo(anterior.get(1)) < 0) {
					throw new HorarioInvalido(dia + ": as faixas " + anterior.get(0) + "-" + anterior.get(1) + " e "
							+ seguinte.get(0) + "-" + seguinte.get(1) + " se sobrepõem");
				}
			}
			normalizado.put(dia, limpas);
		}
		if (mapa.containsKey("feriados")) {
			if (!(mapa.get("feriados") instanceof List<?> feriados)) {
				throw new HorarioInvalido("feriados: deve ser uma lista de datas AAAA-MM-DD");
			}
			var unicos = new TreeSet<String>();
			for (Object feriado : feriados) {
				if (!(feriado instanceof String data) || !DATA.matcher(data).matches()) {
					throw new HorarioInvalido("feriados: cada data é AAAA-MM-DD");
				}
				if (!dataValida(data)) {
					throw new HorarioInvalido("feriados: " + data + " não é uma data válida");
				}
				unicos.add(data);
			}
			normalizado.put("feriados", new ArrayList<>(unicos));
		}
		return normalizado;
	}

	private static boolean horaValida(Object valor) {
		return valor instanceof String texto && HORA.matcher(texto).matches();
	}

	/** O {@code date.fromisoformat} sobre AAAA-MM-DD: o ano vai de 1 a 9999. */
	private static boolean dataValida(String data) {
		try {
			int ano = Integer.parseInt(data.substring(0, 4));
			if (ano < 1) {
				return false;
			}
			LocalDate.of(ano, Integer.parseInt(data.substring(5, 7)), Integer.parseInt(data.substring(8, 10)));
			return true;
		}
		catch (DateTimeException | NumberFormatException invalida) {
			return false;
		}
	}

	/** O texto cortado nos primeiros {@code limite} pontos de código, como o {@code [:n]} do Python. */
	private static String cortar(String texto, int limite) {
		if (texto.codePointCount(0, texto.length()) <= limite) {
			return texto;
		}
		return texto.substring(0, texto.offsetByCodePoints(0, limite));
	}

	public static String validarFuso(Object fuso) {
		if (!(fuso instanceof String texto) || !FUSO.matcher(PythonTexto.strip(texto)).matches()) {
			throw new HorarioInvalido("fuso deve ser um nome IANA, como America/Sao_Paulo");
		}
		String limpo = PythonTexto.strip(texto);
		if (!FUSOS_CONHECIDOS.contains(limpo)) {
			throw new HorarioInvalido("fuso desconhecido: " + cortar(limpo, 64));
		}
		return limpo;
	}

	/** O fuso se o nome é conhecido (grafia exata), senão null. */
	public static @Nullable ZoneId fusoDe(@Nullable String fuso) {
		return fuso != null && FUSOS_CONHECIDOS.contains(fuso) ? ZoneId.of(fuso) : null;
	}

	/** O momento (qualquer fuso) está numa faixa do horário já normalizado? A faixa inclui o início e exclui o fim; feriado = fora. */
	public static boolean dentro(Map<String, Object> horario, ZoneId fuso, ZonedDateTime quando) {
		ZonedDateTime local = quando.withZoneSameInstant(fuso);
		if (feriadosDe(horario).contains(local.toLocalDate().toString())) {
			return false;
		}
		String hora = String.format("%02d:%02d:%02d", local.getHour(), local.getMinute(), local.getSecond());
		for (var faixa : faixasDoDia(horario, local.getDayOfWeek().getValue() - 1)) {
			if ((faixa.get(0) + ":00").compareTo(hora) <= 0 && hora.compareTo(faixa.get(1) + ":00") < 0) {
				return true;
			}
		}
		return false;
	}

	@SuppressWarnings("unchecked")
	public static List<String> feriadosDe(Map<String, Object> horario) {
		return (List<String>) horario.getOrDefault("feriados", List.of());
	}

	/** As faixas do dia da semana (0 = segunda) do horário normalizado. */
	@SuppressWarnings("unchecked")
	public static List<List<String>> faixasDoDia(Map<String, Object> horario, int diaDaSemana) {
		return (List<List<String>>) horario.getOrDefault(DIAS.get(diaDaSemana), List.of());
	}
}
