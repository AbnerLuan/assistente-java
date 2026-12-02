package br.com.confirmia.assistente.agenda;

import java.util.List;

/** Um serviço ativo como a IA o enxerga (DG4.10): sem {@code iaPodeMarcar} só o id e o nome importam; {@code quemFaz} são os profissionais ativos que o atendem. */
public record ServicoParaIa(long id, String nome, int duracaoMin, boolean iaPodeMarcar, String notaParaIa, List<String> quemFaz,
		List<Long> profissionalIds) {
}
