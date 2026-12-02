package br.com.confirmia.assistente.agenda;

import java.time.Instant;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/** As operações da agenda: uma transação cada, gravando compromisso, ocupações e o evento. Os erros são {@link ErroDaAgenda}. */
public interface OperacoesDaAgenda {

	Compromisso marcar(PedidoDeMarcacao pedido);

	/** Remarca sem encaixe (o horário novo é conferido como o de qualquer marcação). */
	default Compromisso remarcar(long compromissoId, Instant novoInicio, @Nullable Map<Tipo, Long> recursos, Autor autor) {
		return remarcar(compromissoId, novoInicio, recursos, false, autor);
	}

	/** Remarca; {@code encaixe} (só da equipe, DAG3.5) deixa o compromisso no mesmo horário de outro. Da IA, com {@code encaixe}: {@code encaixe_so_da_equipe}. */
	Compromisso remarcar(long compromissoId, Instant novoInicio, @Nullable Map<Tipo, Long> recursos, boolean encaixe, Autor autor);

	Compromisso cancelar(long compromissoId, Autor autor);

	/** Cancela só se o compromisso ainda é pendente, sob o lock da linha (a oferta que a pessoa desfaz): se já virou outra coisa, {@code transicao_invalida}, sem mudar nada. */
	Compromisso cancelarSePendente(long compromissoId, Autor autor);

	Compromisso aprovar(long compromissoId, Autor autor);

	Compromisso confirmar(long compromissoId, Autor autor);

	Compromisso marcarFalta(long compromissoId, Autor autor);

	Compromisso marcarAtendido(long compromissoId, Autor autor);

	/** Os tipos de evento do sistema que {@link #registrarEnvio} grava: a confirmação pedida e o lembrete enviado (AG5) e a oferta da lista de espera enviada (AG6). */
	String CONFIRMACAO_PEDIDA = "confirmacao_pedida";
	String LEMBRETE_ENVIADO = "lembrete_enviado";
	String OFERTA_DA_ESPERA = "oferta_da_espera";

	/** Grava o evento {@code tipoDoEvento} (origem {@code sistema}, com o início atual) quando a confirmação ou o lembrete saiu; não muda o compromisso nem dispara os efeitos do evento. */
	void registrarEnvio(long compromissoId, String tipoDoEvento);

	/** Liga o compromisso à conversa (a criada no envio da confirmação, AG5 DG5.7) se ele ainda não tem uma; não grava evento. */
	void ligarAConversa(long compromissoId, long conversaId);

	Bloqueio bloquear(PedidoDeBloqueio pedido);

	void removerBloqueio(long bloqueioId, Autor autor);

	/** Vence os pendentes com {@code pendente_ate} no passado (viram cancelados, com o evento {@code expirado}); devolve quantos. */
	int expirarVencidos();
}
