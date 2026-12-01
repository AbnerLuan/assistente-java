package br.com.confirmia.assistente.agenda;

import java.time.Instant;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/** As operações da agenda: uma transação cada, gravando compromisso, ocupações e o evento. Os erros são {@link ErroDaAgenda}. */
public interface OperacoesDaAgenda {

	Compromisso marcar(PedidoDeMarcacao pedido);

	Compromisso remarcar(long compromissoId, Instant novoInicio, @Nullable Map<Tipo, Long> recursos, Autor autor);

	Compromisso cancelar(long compromissoId, Autor autor);

	Compromisso aprovar(long compromissoId, Autor autor);

	Compromisso confirmar(long compromissoId, Autor autor);

	Compromisso marcarFalta(long compromissoId, Autor autor);

	Compromisso marcarAtendido(long compromissoId, Autor autor);

	Bloqueio bloquear(PedidoDeBloqueio pedido);

	void removerBloqueio(long bloqueioId, Autor autor);

	/** Vence os pendentes com {@code pendente_ate} no passado (viram cancelados, com o evento {@code expirado}); devolve quantos. */
	int expirarVencidos();
}
