package br.com.confirmia.assistente.agenda.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * A ocupação de um recurso num período (AG8, DG8.3): os minutos de expediente (as faixas de cada dia do período, no fuso do {@link Expediente}, menos os bloqueios; o feriado já zera o dia)
 * e os minutos ocupados (as ocupações cortadas ao período, o encaixe incluído, cada uma pelo seu tamanho). Sem Spring.
 */
public record OcupacaoDoRecurso(long minutosDeExpediente, long minutosOcupados) {

	/**
	 * Calcula a ocupação do recurso no período.
	 *
	 * @param de primeiro dia do período (no fuso do expediente)
	 * @param ate último dia do período, inclusive
	 * @param bloqueios bloqueios que tocam o período (do recurso ou da agenda inteira)
	 * @param ocupacoes ocupações do recurso que tocam o período
	 */
	public static OcupacaoDoRecurso calcular(Expediente expediente, LocalDate de, LocalDate ate, List<Intervalo> bloqueios, List<Intervalo> ocupacoes) {
		Instant inicioDoPeriodo = de.atStartOfDay(expediente.fuso()).toInstant();
		Instant fimDoPeriodo = ate.plusDays(1).atStartOfDay(expediente.fuso()).toInstant();
		List<Intervalo> bloqueados = unir(bloqueios);
		long expedienteMin = 0;
		for (LocalDate dia = de; !dia.isAfter(ate); dia = dia.plusDays(1)) {
			for (Intervalo faixa : expediente.faixasDoDia(dia)) {
				expedienteMin += faixa.minutos() - minutosEmComum(faixa, bloqueados);
			}
		}
		long ocupadosMin = 0;
		for (Intervalo o : ocupacoes) {
			Instant ini = o.inicio().isBefore(inicioDoPeriodo) ? inicioDoPeriodo : o.inicio();
			Instant fim = o.fim().isAfter(fimDoPeriodo) ? fimDoPeriodo : o.fim();
			if (fim.isAfter(ini)) {
				ocupadosMin += new Intervalo(ini, fim).minutos();
			}
		}
		return new OcupacaoDoRecurso(expedienteMin, ocupadosMin);
	}

	/** Os ocupados sobre o expediente, em %, com uma casa; nulo sem expediente no período. */
	public @Nullable Double percentual() {
		if (minutosDeExpediente <= 0) {
			return null;
		}
		return Math.round(minutosOcupados * 1000.0 / minutosDeExpediente) / 10.0;
	}

	/** Bloqueios que se sobrepõem contam uma vez só. */
	private static List<Intervalo> unir(List<Intervalo> intervalos) {
		var ordenados = new ArrayList<>(intervalos);
		ordenados.sort(Comparator.comparing(Intervalo::inicio));
		var unidos = new ArrayList<Intervalo>();
		for (Intervalo i : ordenados) {
			if (!unidos.isEmpty() && !i.inicio().isAfter(unidos.getLast().fim())) {
				Intervalo ultimo = unidos.removeLast();
				unidos.add(new Intervalo(ultimo.inicio(), i.fim().isAfter(ultimo.fim()) ? i.fim() : ultimo.fim()));
			}
			else {
				unidos.add(i);
			}
		}
		return unidos;
	}

	private static long minutosEmComum(Intervalo faixa, List<Intervalo> unidos) {
		long total = 0;
		for (Intervalo b : unidos) {
			Instant ini = b.inicio().isBefore(faixa.inicio()) ? faixa.inicio() : b.inicio();
			Instant fim = b.fim().isAfter(faixa.fim()) ? faixa.fim() : b.fim();
			if (fim.isAfter(ini)) {
				total += new Intervalo(ini, fim).minutos();
			}
		}
		return total;
	}
}
