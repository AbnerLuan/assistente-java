package br.com.confirmia.assistente.agenda;

import java.time.Instant;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * O pedido de marcação. Com serviço, o {@code fim} sai da duração dele (o informado é ignorado); compromisso livre (sem serviço, só da equipe) traz {@code titulo}, {@code fim} e pelo menos um
 * recurso em {@code recursos} (DA11). {@code recursos} escolhe um recurso por tipo; o que faltar o motor completa. {@code pendente} marca como pendente de aprovação.
 */
public record PedidoDeMarcacao(long agendaId, @Nullable Long servicoId, @Nullable String titulo, Instant inicio, @Nullable Instant fim,
		@Nullable Map<Tipo, Long> recursos,
		Contato contato, Origem origem, boolean encaixe, boolean pendente, String observacao, @Nullable String waMsgId, Autor autor) {

	/** Quem vai ser atendido: a conversa (quando veio do WhatsApp), o nome e o telefone (só dígitos). */
	public record Contato(@Nullable Long conversaId, String nome, @Nullable String telefone) {
	}
}
