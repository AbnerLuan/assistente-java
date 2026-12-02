package br.com.confirmia.assistente.agenda;

import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;

/** A configuração da agenda do cliente como a tela a lê: a agenda, a primeira vez em que foi ligada, todos os recursos e todos os serviços (inclusive os desativados). */
public record VisaoDaConfiguracao(Agenda agenda, @Nullable Instant ligadaEm, List<RecursoComUso> recursos, List<ServicoComUso> servicos) {
}
