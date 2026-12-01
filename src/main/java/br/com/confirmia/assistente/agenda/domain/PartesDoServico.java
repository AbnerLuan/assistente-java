package br.com.confirmia.assistente.agenda.domain;

import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.agenda.Tipo;

/**
 * As partes de tempo que um serviço ocupa de cada recurso (pausa, CAG1.2): o profissional ganha duas ocupações quando o serviço tem pausa
 * ({@code [inicio, inicio+pausaInicio)} e {@code [inicio+pausaInicio+pausa, fim)}); sala e equipamento, uma ({@code [inicio, fim)}).
 */
public final class PartesDoServico {

	private PartesDoServico() {
	}

	public static List<Intervalo> ocupacoes(Tipo tipo, Instant inicio, int duracaoMin, @Nullable Integer pausaInicioMin, @Nullable Integer pausaMin) {
		Instant fim = inicio.plusSeconds(duracaoMin * 60L);
		if (tipo != Tipo.PROFISSIONAL || pausaInicioMin == null || pausaMin == null) {
			return List.of(new Intervalo(inicio, fim));
		}
		Instant inicioDaPausa = inicio.plusSeconds(pausaInicioMin * 60L);
		Instant fimDaPausa = inicioDaPausa.plusSeconds(pausaMin * 60L);
		return List.of(new Intervalo(inicio, inicioDaPausa), new Intervalo(fimDaPausa, fim));
	}
}
