package br.com.confirmia.assistente.atendimento.retomada;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * A janela em que a retomada pode sair (D3), no fuso do número: de {@code inicio} (inclusivo) a {@code fim} (exclusivo), só nos dias abertos e nunca
 * num feriado do {@code horario_json}. Regra pura, sem Spring nem banco.
 */
public record JanelaDaRetomada(ZoneId fuso, LocalTime inicio, LocalTime fim, Set<DayOfWeek> dias, Set<LocalDate> feriados) {

	/** Quantos dias à frente a busca da próxima abertura olha (um ano cobre qualquer lista de feriados). */
	private static final int HORIZONTE_DIAS = 400;

	public boolean aberta(ZonedDateTime momento) {
		ZonedDateTime local = momento.withZoneSameInstant(fuso);
		return diaAberto(local.toLocalDate()) && !local.toLocalTime().isBefore(inicio) && local.toLocalTime().isBefore(fim);
	}

	private boolean diaAberto(LocalDate dia) {
		return dias.contains(dia.getDayOfWeek()) && !feriados.contains(dia);
	}

	/** O primeiro instante a partir de {@code momento} (inclusive) com a janela aberta; nulo se nenhum dia do horizonte abre. */
	public @Nullable ZonedDateTime aPartirDe(ZonedDateTime momento) {
		ZonedDateTime local = momento.withZoneSameInstant(fuso);
		if (aberta(local)) {
			return local;
		}
		LocalDate dia = local.toLocalDate();
		for (int i = 0; i < HORIZONTE_DIAS; i++, dia = dia.plusDays(1)) {
			if (!diaAberto(dia)) {
				continue;
			}
			if (i == 0 && !local.toLocalTime().isBefore(fim)) {
				continue;
			}
			// No primeiro dia, antes de abrir: a abertura de hoje; nos seguintes, a abertura do dia
			return ZonedDateTime.of(dia, inicio, fuso);
		}
		return null;
	}
}
