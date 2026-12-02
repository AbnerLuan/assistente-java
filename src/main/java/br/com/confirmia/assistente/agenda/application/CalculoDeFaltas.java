package br.com.confirmia.assistente.agenda.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.agenda.RelatorioDeFaltas;
import br.com.confirmia.assistente.agenda.infra.RepositorioDaAgenda.LinhaDeFaltas;

/** Monta o {@link RelatorioDeFaltas} das linhas agrupadas por serviço e situação (AG5, DG5.12): a conta é pura, sem banco. */
final class CalculoDeFaltas {

	/** O nome do grupo dos compromissos livres da equipe (sem serviço). */
	static final String SEM_SERVICO = "Sem serviço";

	private static final class Soma {
		int atendidos;
		int faltas;
		int semRegistro;

		int total() {
			return atendidos + faltas + semRegistro;
		}
	}

	private CalculoDeFaltas() {
	}

	static RelatorioDeFaltas montar(LocalDate de, LocalDate ate, List<LinhaDeFaltas> linhas, Map<Long, String> nomes) {
		var geral = new Soma();
		var porServico = new LinkedHashMap<@Nullable Long, Soma>();
		for (LinhaDeFaltas l : linhas) {
			Soma s = porServico.computeIfAbsent(l.servicoId(), k -> new Soma());
			switch (l.situacao()) {
				case "atendido" -> {
					s.atendidos += l.quantos();
					geral.atendidos += l.quantos();
				}
				case "faltou" -> {
					s.faltas += l.quantos();
					geral.faltas += l.quantos();
				}
				default -> {
					s.semRegistro += l.quantos();
					geral.semRegistro += l.quantos();
				}
			}
		}
		var saida = new ArrayList<RelatorioDeFaltas.PorServico>();
		for (var e : porServico.entrySet()) {
			Soma s = e.getValue();
			String nome = e.getKey() == null ? SEM_SERVICO : nomes.getOrDefault(e.getKey(), SEM_SERVICO);
			saida.add(new RelatorioDeFaltas.PorServico(e.getKey(), nome, s.total(), s.atendidos, s.faltas, s.semRegistro,
					RelatorioDeFaltas.taxa(s.faltas, s.atendidos)));
		}
		saida.sort(Comparator.comparingInt(RelatorioDeFaltas.PorServico::total).reversed().thenComparing(RelatorioDeFaltas.PorServico::nome));
		return new RelatorioDeFaltas(de, ate, geral.total(), geral.atendidos, geral.faltas, geral.semRegistro,
				RelatorioDeFaltas.taxa(geral.faltas, geral.atendidos), saida);
	}
}
