package br.com.confirmia.assistente.atendimento;

import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.infra.RepositorioDePedidos;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.canal.CanalDoNumero;

import static br.com.confirmia.assistente.atendimento.Agendador.MARCA_AUTOMATICA;

/**
 * As transferências que o sistema decide (erro_ia, muitos_turnos, limite_custo...), com a mensagem de transferência ao cliente: as
 * mesmas conferências do envio, sob o lock da conversa, com a {@link Agendador#MARCA_AUTOMATICA} gravada antes do POST para a subida
 * aplicar a transferência se o processo cair no meio (sem reenviar). Sem pedido para marcar: nada refaz uma automática na subida.
 */
@Component
@NoPerfilAtendimento
public class TransferenciaAutomatica {

	// O logger é o do Agendador: o nome sai nas linhas de log e não muda com o corte da classe
	private static final Logger log = LoggerFactory.getLogger(Agendador.class);

	private final RepositorioDePedidos pedidos;
	private final EstadoDaConversa estado;
	private final ConfigDoAtendimento configs;
	private final NumerosDoAgendador numeros;
	private final EstadoDoAgendador memoria;
	private final LocksDeConversa locks;
	private final Transferencias transferencias;
	private final EntregaDaResposta entrega;
	private final ConferenciaDoEnvio conferencia;

	TransferenciaAutomatica(RepositorioDePedidos pedidos, EstadoDaConversa estado, ConfigDoAtendimento configs,
			NumerosDoAgendador numeros, EstadoDoAgendador memoria, LocksDeConversa locks, Transferencias transferencias,
			EntregaDaResposta entrega, ConferenciaDoEnvio conferencia) {
		this.pedidos = pedidos;
		this.estado = estado;
		this.configs = configs;
		this.numeros = numeros;
		this.memoria = memoria;
		this.locks = locks;
		this.transferencias = transferencias;
		this.entrega = entrega;
		this.conferencia = conferencia;
	}

	/** Tira a marca da transferência em curso e devolve o motivo de antes. */
	void desmarcarAutomatica(long conversaId, String marca, @Nullable String anterior) {
		pedidos.desmarcarAutomatica(conversaId, marca, anterior);
	}

	/**
	 * Automáticas com mensagem ao cliente (erro_ia, muitos_turnos, limite_custo), sob o lock: as mesmas conferências do envio e a
	 * mensagem de transferência configurada. Sem pedido para marcar: nada refaz uma automática na subida. True se transferiu.
	 */
	private boolean transferirAutomatica(long conversaId, long numeroId, String jid, String motivo, @Nullable Long ultimaMsgClienteId) {
		CanalDoNumero canal = numeros.canal(numeroId);
		if (canal == null) {
			return false;
		}
		Supplier<String> conferir = () -> estado.emTransacao(() -> conferencia.motivoDoDescarte(conversaId, numeroId, ultimaMsgClienteId, 0));
		String descarte = conferir.get();
		if (descarte != null) {
			log.info("Atendimento: transferência automática ({}) da conversa {} descartada ({})", motivo, conversaId, descarte);
			return false;
		}
		// Antes do POST: numa queda daqui em diante, a subida aplica a transferência (sem reenviar)
		String anterior = estado.linha(conversaId).motivoTransferencia();
		String marca = MARCA_AUTOMATICA + motivo;
		pedidos.marcarAutomatica(conversaId, marca);
		Thread tarefa = Thread.currentThread();
		memoria.comecouEnviar(tarefa);
		boolean transferiu = false;
		boolean cancelada = false;
		EntregaDaResposta.MensagemETransferencia r = null;
		try {
			r = entrega.mensagemETransferencia(canal, conversaId, numeroId, jid,
					configs.config(numeroId).mensagemTransferencia(), motivo, "sistema", conferir, null);
			transferiu = r.transferiu();
		}
		catch (CancellationException interrompida) {
			// Cancelada com o POST em curso (desligamento, queda): a marca fica para a subida aplicar
			cancelada = true;
			throw interrompida;
		}
		finally {
			memoria.parouDeEnviar(tarefa);
			if (!transferiu && !cancelada) {
				// Descartada (nada saiu), o estado mudou durante o envio ou exceção: a marca sai e volta o motivo de antes
				desmarcarAutomatica(conversaId, marca, anterior);
			}
		}
		if (transferiu) {
			log.info("Atendimento: conversa {} transferida para o atendente pelo sistema ({})", conversaId, motivo);
		}
		else {
			log.info("Atendimento: transferência automática ({}) da conversa {} descartada ({})", motivo, conversaId, r.descarte());
		}
		return transferiu;
	}

	/** Sob o lock da conversa (passo 1). True se a conversa foi transferida. */
	boolean aplicarAutomatica(Automatica automatica, long conversaId, long numeroId, String jid) {
		if (automatica.transferida()) {
			return true;
		}
		return transferirAutomatica(conversaId, numeroId, jid, automatica.motivo(), automatica.ultimaMsgClienteId());
	}

	/** Logo depois de gravar uma falha de um pedido real: com duas seguidas, transfere (erro_ia). */
	boolean depoisDaFalha(long pedidoDbId, long conversaId, long numeroId, String jid) {
		if (!transferencias.falhasSeguidas(conversaId)) {
			return false;
		}
		return locks.comLock(numeroId, jid, () -> {
			var ultima = pedidos.ultimaDoPedido(pedidoDbId).orElse(null);
			if (ultima == null) {
				return false; // a conversa foi apagada
			}
			log.warn("Atendimento: duas falhas seguidas do endpoint da empresa na conversa {}: passa para o atendente", conversaId);
			return transferirAutomatica(conversaId, numeroId, jid, "erro_ia", ultima.id());
		});
	}
}
