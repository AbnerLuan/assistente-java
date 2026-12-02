package br.com.confirmia.assistente.agenda;

import java.time.LocalDate;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * O relatório Agenda › Faltas (AG5, DG5.12) do período (datas no fuso da agenda, inclusivas): os compromissos com início no período e já passados, sem os cancelados e os pendentes.
 * {@code total} = atendidos + faltas + sem registro; a {@code taxa} (percentual, uma casa) é faltas sobre atendidos + faltas: quem passou sem ninguém marcar atendido nem falta fica à parte.
 */
public record RelatorioDeFaltas(LocalDate de, LocalDate ate, int total, int atendidos, int faltas, int semRegistro, double taxa, List<PorServico> porServico) {

	/** O mesmo, de um serviço (compromisso livre, sem serviço, vem com {@code servicoId} nulo). */
	public record PorServico(@Nullable Long servicoId, String nome, int total, int atendidos, int faltas, int semRegistro, double taxa) {
	}

	/** A taxa de faltas em percentual com uma casa: 0 quando ninguém foi registrado. */
	public static double taxa(int faltas, int atendidos) {
		int registrados = faltas + atendidos;
		return registrados == 0 ? 0.0 : Math.round(faltas * 1000.0 / registrados) / 10.0;
	}
}
