package br.com.confirmia.assistente.atendimento.nicho;

import java.util.List;

import br.com.confirmia.assistente.atendimento.retomada.TentativaDaRetomada;

/**
 * Um modelo de nicho versionado no repositório (spec "Atendimento que vende", D9): o que vira texto da clínica ({@code instrucoes}, {@code base},
 * {@code tentativas}, {@code mensagemTransferencia}, copiados, D10) e o que a clínica nunca edita ({@code regras}, herdadas a cada pedido).
 */
public record ModeloDeNicho(String nicho, int versao, String nome, String instrucoes, String base, List<TentativaDaRetomada> tentativas,
		String mensagemTransferencia, String regras) {
}
