package br.com.confirmia.assistente.agenda;

import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;

/** Um compromisso da agenda: o que a IA, o painel ou o grupo marcaram (ou um compromisso livre da equipe, sem serviço). */
public record Compromisso(long id, long agendaId, @Nullable Long servicoId, String titulo, @Nullable Long conversaId, String contatoNome,
		@Nullable String contatoTelefone, Instant inicio, Instant fim, Situacao situacao, Origem origem, boolean encaixe, String observacao,
		@Nullable Instant pendenteAte, @Nullable String waMsgId, @Nullable Long criadoPor, List<RecursoEscolhido> recursos) {
}
