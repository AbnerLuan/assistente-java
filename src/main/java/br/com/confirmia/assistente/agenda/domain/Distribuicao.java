package br.com.confirmia.assistente.agenda.domain;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/** Qual recurso fica com o horário quando mais de um está livre (D3): {@code equilibrio} = menos minutos marcados no dia; {@code prioridade} = menor {@code ordem}. */
public final class Distribuicao {

	/** Um recurso candidato. */
	public record Candidato(long id, int ordem) {
	}

	private Distribuicao() {
	}

	/** O escolhido entre os livres (não vazio); {@code preferido}, se estiver entre eles, vence. */
	public static Candidato escolher(String modo, List<Candidato> livres, Map<Long, Long> minutosNoDia, @Nullable Long preferido) {
		if (preferido != null) {
			for (Candidato c : livres) {
				if (c.id() == preferido) {
					return c;
				}
			}
		}
		Comparator<Candidato> porOrdem = Comparator.comparingInt(Candidato::ordem).thenComparingLong(Candidato::id);
		Comparator<Candidato> ordem = "prioridade".equals(modo) ? porOrdem
				: Comparator.<Candidato>comparingLong(c -> minutosNoDia.getOrDefault(c.id(), 0L)).thenComparing(porOrdem);
		return livres.stream().min(ordem).orElseThrow();
	}
}
