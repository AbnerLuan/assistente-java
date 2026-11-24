package br.com.confirmia.assistente.base.tempo;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.regex.Pattern;

/**
 * O {@code date.fromisoformat} e o {@code datetime.fromisoformat} do Python 3.13 (D5 da spec 15), sobre o porte já conferido em
 * {@link FromIsoFormat}. O que o Python recusa é {@link IllegalArgumentException} (o ValueError).
 */
public final class IsoDoPython {

	/** As formas que o {@code date.fromisoformat} lê (só dígitos ASCII, sem hora e sem espaço nas pontas). */
	private static final Pattern FORMA_DE_DATA = Pattern.compile(
			"[0-9]{4}-[0-9]{2}-[0-9]{2}|[0-9]{8}|[0-9]{4}-W[0-9]{2}(-[0-9])?|[0-9]{4}W[0-9]{2}[0-9]?");

	/** Data e hora de parede e o deslocamento do fuso ({@code null} sem fuso); só a data vale meia-noite. */
	public record DataHora(LocalDateTime local, ZoneOffset deslocamento) {
	}

	private IsoDoPython() {
	}

	/** {@code date.fromisoformat(texto)}: o texto não é aparado aqui (quem chama aplica o strip do Python). */
	public static LocalDate data(String texto) {
		if (texto == null || !FORMA_DE_DATA.matcher(texto).matches()) {
			throw new IllegalArgumentException("Invalid isoformat string");
		}
		return FromIsoFormat.ler(texto).local().toLocalDate();
	}

	/** {@code datetime.fromisoformat(texto)}. */
	public static DataHora dataHora(String texto) {
		FromIsoFormat.Momento momento = momento(texto);
		LocalDateTime local = momento.local().withNano(momento.micro() * 1000);
		ZoneOffset deslocamento = null;
		if (momento.comFuso()) {
			try {
				deslocamento = ZoneOffset.ofTotalSeconds((int) (momento.deslocamentoEmMicros() / 1_000_000L));
			}
			catch (java.time.DateTimeException fora) {
				throw new IllegalArgumentException("deslocamento fora do que o ZoneOffset guarda", fora);
			}
		}
		return new DataHora(local, deslocamento);
	}

	/** O mesmo {@code datetime.fromisoformat}, com os microssegundos e o deslocamento exatos (qualquer um abaixo de 24 horas). */
	public static FromIsoFormat.Momento momento(String texto) {
		if (texto == null) {
			throw new IllegalArgumentException("Invalid isoformat string");
		}
		return FromIsoFormat.ler(texto);
	}
}
