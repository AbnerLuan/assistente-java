package br.com.confirmia.assistente.agenda;

import java.time.Instant;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * Os casos de uso do calendário que a equipe aciona no painel (spec AG3), com a regra de cada um: o contato que vem da conversa, os conflitos que acompanham o horário ocupado e o cancelamento
 * com o aviso ao contato. As rotas só validam, conferem a permissão e traduzem os erros.
 */
public interface CalendarioDaEquipe {

	/** O resultado do cancelamento: o compromisso como ficou e o desfecho do aviso ({@code enviado}, {@code incerto}, {@code falhou}) ou nulo se não houve aviso. */
	record CancelamentoFeito(Compromisso compromisso, @Nullable String aviso) {
	}

	/**
	 * Marca pelo painel. Com {@code conversaId} no contato, a conversa tem de ser de um número apontado para a agenda ({@code conversa_invalida} se não for); o nome em branco vale o da conversa e o
	 * telefone é sempre o dela. Horário ocupado volta com os conflitos e as alternativas do motor.
	 */
	Compromisso marcar(PedidoDeMarcacao pedido);

	/** Move pelo painel; horário ocupado volta com os conflitos e as alternativas. */
	Compromisso mover(long compromissoId, Instant novoInicio, @Nullable Map<Tipo, Long> recursos, boolean encaixe, Autor autor);

	/**
	 * Cancela e, só depois e fora da transação do cancelamento, avisa o contato pela conversa (chave {@code agenda-cancelado-<id>}). Sem conversa não há aviso. O cancelamento vale mesmo se o envio
	 * falhar.
	 */
	CancelamentoFeito cancelar(long compromissoId, Autor autor, boolean avisarContato);
}
