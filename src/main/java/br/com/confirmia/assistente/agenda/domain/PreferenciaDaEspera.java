package br.com.confirmia.assistente.agenda.domain;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import br.com.confirmia.assistente.agenda.Periodo;

/**
 * O que a pessoa da lista de espera aceita (AG6, DG6.3): dias da semana e períodos do dia (manhã, tarde, noite), conferidos na hora local da agenda. Vazia serve qualquer horário. Dias e
 * períodos entre si são "e": o horário precisa estar num dos dias <b>e</b> num dos períodos (cada lista vazia não restringe).
 */
public record PreferenciaDaEspera(Set<DayOfWeek> dias, Set<Periodo> periodos) {

	private static final List<String> DIAS_NO_PLURAL = List.of("segundas", "terças", "quartas", "quintas", "sextas", "sábados", "domingos");

	public PreferenciaDaEspera {
		dias = dias.isEmpty() ? EnumSet.noneOf(DayOfWeek.class) : EnumSet.copyOf(dias);
		periodos = periodos.isEmpty() ? EnumSet.noneOf(Periodo.class) : EnumSet.copyOf(periodos);
	}

	public static PreferenciaDaEspera vazia() {
		return new PreferenciaDaEspera(Set.of(), Set.of());
	}

	public boolean semPreferencia() {
		return dias.isEmpty() && periodos.isEmpty();
	}

	/** O início combina com a preferência, no fuso da agenda? */
	public boolean combina(Instant inicio, ZoneId fuso) {
		ZonedDateTime local = inicio.atZone(fuso);
		if (!dias.isEmpty() && !dias.contains(local.getDayOfWeek())) {
			return false;
		}
		return periodos.isEmpty() || periodos.stream().anyMatch(p -> p.contem(local.getHour()));
	}

	/**
	 * O que a pessoa pediu, em português corrido, para a resposta da IA e para a tela: "às quintas, à tarde". Vazia: texto vazio. Dias de segunda a sexta levam "às"; com sábado ou domingo, "em".
	 */
	public String descricao() {
		var partes = new ArrayList<String>();
		if (!dias.isEmpty()) {
			var nomes = dias.stream().map(d -> DIAS_NO_PLURAL.get(d.getValue() - 1)).toList();
			boolean soDeSemana = dias.stream().allMatch(d -> d.getValue() <= 5);
			partes.add((soDeSemana ? "às " : "em ") + juntar(nomes, " e "));
		}
		if (!periodos.isEmpty()) {
			partes.add(juntar(periodos.stream().map(PreferenciaDaEspera::rotulo).toList(), " ou "));
		}
		return String.join(", ", partes);
	}

	private static String rotulo(Periodo p) {
		return switch (p) {
			case MANHA -> "de manhã";
			case TARDE -> "à tarde";
			case NOITE -> "à noite";
		};
	}

	/** "a", "a e b", "a, b e c". */
	private static String juntar(List<String> itens, String ultimo) {
		if (itens.size() == 1) {
			return itens.getFirst();
		}
		return String.join(", ", itens.subList(0, itens.size() - 1)) + ultimo + itens.getLast();
	}
}
