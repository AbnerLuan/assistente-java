package br.com.confirmia.assistente.agenda;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * Os números da agenda no Início (DAG3.13). {@code total} = compromissos do dia (no fuso da agenda) não cancelados; {@code confirmados} = confirmado e atendido; {@code semConfirmacao} = marcado do dia;
 * {@code pendentesTotal} = pendentes com início depois de agora (qualquer dia), com os {@code pendentes} mais próximos; {@code marcadosPelaIa7Dias} = origem IA criados nos últimos 7 dias, em qualquer situação.
 */
public record ResumoDeHoje(LocalDate data, boolean ativa, int total, int confirmados, int semConfirmacao, int pendentesTotal, List<Pendente> pendentes,
		int marcadosPelaIa7Dias) {

	/** Um pendente de aprovação. */
	public record Pendente(long id, Instant inicio, String contatoNome, @Nullable String servicoNome) {
	}
}
