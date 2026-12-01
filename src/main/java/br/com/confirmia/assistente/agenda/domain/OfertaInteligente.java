package br.com.confirmia.assistente.agenda.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import br.com.confirmia.assistente.agenda.Opcao;

/**
 * A oferta inteligente (CAG1.4): entre os inícios livres, primeiro o grupo "encosta sem buraco menor que o menor serviço" (o início toca o fim de outra ocupação, o começo ou o fim do
 * expediente, e nenhum lado deixa um vão menor que o menor serviço), depois os demais; dentro do grupo, o mais cedo primeiro; no máximo 2 por dia (salvo consulta de um dia só);
 * o recurso preferido vem antes de tudo.
 */
public final class OfertaInteligente {

	/** Um início livre, com o que a ordenação precisa saber. */
	public record Candidata(Opcao opcao, LocalDate dia, boolean encosta, boolean usaPreferido) {
	}

	static final int MAXIMO_POR_DIA = 2;

	private OfertaInteligente() {
	}

	/** O vão (em minutos) antes e depois da opção entre o que a cerca: {@code encosta} é verdadeiro quando toca um lado e nenhum lado fica com vão entre 0 e o menor serviço. */
	public static boolean encosta(long vaoAntesMin, long vaoDepoisMin, int menorServicoMin) {
		boolean toca = vaoAntesMin == 0 || vaoDepoisMin == 0;
		return toca && !pequeno(vaoAntesMin, menorServicoMin) && !pequeno(vaoDepoisMin, menorServicoMin);
	}

	public static boolean toca(long vaoMin) {
		return vaoMin == 0;
	}

	/** Um vão entre 0 e o menor serviço (em minutos): sobra que nenhum serviço aproveita. */
	public static boolean pequeno(long vao, int menorServicoMin) {
		return vao > 0 && vao < menorServicoMin;
	}

	public static List<Opcao> selecionar(List<Candidata> livres, int quantidade, boolean umDiaSo) {
		var ordenadas = new ArrayList<>(livres);
		ordenadas.sort(Comparator.comparing((Candidata c) -> !c.usaPreferido()).thenComparing(c -> !c.encosta()).thenComparing(c -> c.opcao().inicio()));
		var porDia = new HashMap<LocalDate, Integer>();
		var saida = new ArrayList<Opcao>();
		for (Candidata c : ordenadas) {
			if (saida.size() >= quantidade) {
				break;
			}
			Map<LocalDate, Integer> contagem = porDia;
			int ja = contagem.getOrDefault(c.dia(), 0);
			if (!umDiaSo && ja >= MAXIMO_POR_DIA) {
				continue;
			}
			contagem.put(c.dia(), ja + 1);
			saida.add(c.opcao());
		}
		return saida;
	}
}
