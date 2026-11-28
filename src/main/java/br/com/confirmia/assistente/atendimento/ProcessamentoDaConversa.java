package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.util.ArrayList;
import java.util.concurrent.CancellationException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;
import br.com.confirmia.assistente.atendimento.infra.RepositorioDePedidos;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;

import static br.com.confirmia.assistente.atendimento.Agendador.conferirCancelamento;

/**
 * O pedido de uma conversa, do começo ao fim, na thread da tarefa: prepara sob o lock, chama o provedor fora dele, grava o resultado
 * e, nos modos reais, entrega (sob o lock de novo). O pedido nunca fica em aberto depois que a tarefa termina. O lock da conversa só
 * é segurado para preparar e para conferir e enviar: nunca durante a chamada ao provedor nem durante o "digitando".
 */
@Component
@NoPerfilAtendimento
public class ProcessamentoDaConversa {

	// O logger é o do Agendador: o nome sai nas linhas de log e não muda com o corte da classe
	private static final Logger log = LoggerFactory.getLogger(Agendador.class);

	private final RepositorioDePedidos pedidos;
	private final Clock relogio;
	private final LocksDeConversa locks;
	private final PreparacaoDoPedido preparacao;
	private final TransferenciaAutomatica automaticas;
	private final EntregaDaResposta entrega;
	private final Transferencias transferencias;
	private final ProvedorDoAtendimento provedor;
	private final ConfigDoAtendimento configs;
	private final RecuperacaoNaSubida recuperacao;

	ProcessamentoDaConversa(RepositorioDePedidos pedidos, Clock relogio, LocksDeConversa locks, PreparacaoDoPedido preparacao,
			TransferenciaAutomatica automaticas, EntregaDaResposta entrega, Transferencias transferencias,
			ProvedorDoAtendimento provedor, ConfigDoAtendimento configs, RecuperacaoNaSubida recuperacao) {
		this.pedidos = pedidos;
		this.relogio = relogio;
		this.locks = locks;
		this.preparacao = preparacao;
		this.automaticas = automaticas;
		this.entrega = entrega;
		this.transferencias = transferencias;
		this.provedor = provedor;
		this.configs = configs;
		this.recuperacao = recuperacao;
	}

	private String agora() {
		return Tempo.agora(relogio);
	}

	/** false se o pedido não está mais em aberto (a conversa foi apagada). */
	private boolean gravar(long pedidoDbId, Resultado r, long numeroId) {
		var lista = r.mensagens();
		String mensagens = lista != null ? JsonDoPythonLido.dumps(new ArrayList<Object>(lista), false) : null;
		if (!pedidos.concluir(pedidoDbId, comMotivoSeguro(r, numeroId), agora(), mensagens)) {
			log.warn("Atendimento: pedido {} não está mais em aberto (conversa apagada?): resultado descartado", pedidoDbId);
			return false;
		}
		return true;
	}

	/**
	 * Em número com nicho o pedido não guarda o motivo livre da IA numa transferência (D12/D17): o banco só vê o código conhecido ou
	 * {@link Transferencias#MOTIVO_GENERICO}. A entrega e a recuperação usam o mesmo critério ({@link Transferencias#motivoParaGravar}).
	 */
	private Resultado comMotivoSeguro(Resultado r, long numeroId) {
		if (!"transferir".equals(r.acao()) || r.motivo() == null || configs.config(numeroId).nicho() == null) {
			return r;
		}
		return new Resultado(r.acao(), r.mensagens(), Transferencias.motivoParaGravar(r.motivo(), true), r.mensagemCliente(), r.erro(),
				r.httpStatus(), r.duracaoMs(), r.detalhe(), r.transporte(), r.gatewayMensagemId(), r.gatewayStatus(), r.aceitoEm(), r.retornoEm(),
				r.silenciosa(), r.semInteresse(), r.proximoPasso());
	}

	private record Passo1(Preparacao preparado, boolean transferida) {
	}

	/**
	 * Uma conversa: prepara sob o lock, chama o provedor fora dele e grava o resultado; nos modos reais, envia (sob o lock de novo). O
	 * pedido nunca fica em aberto depois que a tarefa termina. Se a conversa foi transferida, a equipe é avisada no fim, já sem nenhum
	 * lock de conversa. Chamado na thread da tarefa (os testes o chamam direto).
	 */
	void processar(long conversaId, long numeroId, String jid) {
		Long aberto = null;
		try {
			Passo1 passo = locks.comLock(numeroId, jid, () -> {
				Preparacao preparado = preparacao.preparar(conversaId);
				boolean transferida = preparado instanceof Automatica a && automaticas.aplicarAutomatica(a, conversaId, numeroId, jid);
				return new Passo1(preparado, transferida);
			});
			if (passo.transferida()) {
				transferencias.avisar(conversaId, null, null);
			}
			if (!(passo.preparado() instanceof Preparado preparado)) {
				return;
			}
			aberto = preparado.pedidoDbId();
			// A config do número da conversa (a IA na nuvem lê dela as instruções, a base e o modelo)
			Resultado resultado = provedor.chamar(preparado.pedido(), conversaId, configs.config(numeroId));
			conferirCancelamento();
			boolean gravado = gravar(aberto, resultado, numeroId);
			long pedidoDbId = aberto;
			aberto = null;
			boolean transferida = false;
			if (gravado && "real".equals(preparado.pedido().modo())) {
				// Falha e nao_responder: nada é enviado (o motivo, ou o erro, fica no pedido)
				if ("responder".equals(resultado.acao()) || "transferir".equals(resultado.acao())) {
					transferida = entrega.entregar(pedidoDbId, resultado, conversaId, numeroId, jid);
				}
				else if (resultado.erro() != null) {
					transferida = automaticas.depoisDaFalha(pedidoDbId, conversaId, numeroId, jid);
				}
			}
			if (transferida) {
				transferencias.avisar(conversaId, null, null);
			}
		}
		catch (CancellationException cancelada) {
			if (aberto != null) {
				// Limpa a interrupção: o banco não pode falhar por causa dela
				boolean interrompida = Thread.interrupted();
				try {
					recuperacao.interromper(aberto, conversaId, agora(), true);
				}
				catch (RuntimeException erro) {
					log.error("Atendimento: falha ao marcar o pedido {} como interrompido", aberto, erro);
				}
				aberto = null;
				if (interrompida) {
					Thread.currentThread().interrupt();
				}
			}
			throw cancelada;
		}
		catch (RuntimeException erro) {
			log.error("Atendimento: falha no pedido ao endpoint da conversa {}", conversaId, erro);
		}
		finally {
			if (aberto != null) {
				boolean interrompida = Thread.interrupted();
				try {
					gravar(aberto, Resultado.comErro("interno"), numeroId);
				}
				catch (RuntimeException erro) {
					log.error("Atendimento: falha ao concluir o pedido {} com erro", aberto, erro);
				}
				if (interrompida) {
					Thread.currentThread().interrupt();
				}
			}
		}
	}
}
