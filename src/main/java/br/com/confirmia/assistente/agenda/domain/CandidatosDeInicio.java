package br.com.confirmia.assistente.agenda.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

/**
 * Os inícios que o motor testa em um dia (DA15): (a) a grade de {@code passo_min} ancorada no começo de cada faixa do expediente e (b) os inícios "colados": o fim (mais o intervalo) de cada
 * ocupação e o início de cada ocupação menos a duração e o intervalo, quando caem em múltiplo de 5 minutos. É o que faz a oferta inteligente achar o 10:00 mesmo com passo de 60 a partir de 09:30.
 */
public final class CandidatosDeInicio {

	/** Uma ocupação vista pelo motor: o intervalo físico e a folga que o serviço dela pede depois. */
	public record Ocupado(long recursoId, Intervalo intervalo, int folgaAposMin) {

		/** O fim contando a folga. */
		public Instant fimComFolga() {
			return intervalo.fim().plusSeconds(folgaAposMin * 60L);
		}
	}

	private CandidatosDeInicio() {
	}

	public static List<Instant> doDia(LocalDate dia, ZoneId fuso, List<Intervalo> faixas, int duracaoMin, int intervaloDepoisMin, int passoMin,
			Collection<Ocupado> ocupacoes) {
		var saida = new TreeSet<Instant>();
		long duracao = duracaoMin * 60L;
		for (Intervalo faixa : faixas) {
			for (Instant inicio = faixa.inicio(); !inicio.plusSeconds(duracao).isAfter(faixa.fim()); inicio = inicio.plusSeconds(passoMin * 60L)) {
				saida.add(inicio);
			}
		}
		for (Ocupado o : ocupacoes) {
			colar(saida, dia, fuso, o.fimComFolga());
			colar(saida, dia, fuso, o.intervalo().inicio().minusSeconds(duracao + intervaloDepoisMin * 60L));
		}
		return List.copyOf(saida);
	}

	private static void colar(java.util.Set<Instant> saida, LocalDate dia, ZoneId fuso, Instant candidato) {
		ZonedDateTime local = candidato.atZone(fuso);
		if (local.toLocalDate().equals(dia) && local.getMinute() % 5 == 0 && local.getSecond() == 0 && local.getNano() == 0) {
			saida.add(candidato);
		}
	}
}
