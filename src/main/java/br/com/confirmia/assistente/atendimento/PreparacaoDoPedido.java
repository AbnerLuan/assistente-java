package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.infra.RepositorioDePedidos;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.texto.SecoesDaBase;
import br.com.confirmia.assistente.base.whatsapp.Jids;

/**
 * Passo 1 do agendador, sob o lock da conversa: relê a config e o estado, zera {@code responder_em} e, se há o que pedir, abre o pedido
 * e monta o request. Só leituras rápidas e gravações curtas: o lock nunca é segurado durante a chamada ao provedor.
 */
@Component
@NoPerfilAtendimento
public class PreparacaoDoPedido {

	// O logger é o do Agendador: o nome sai nas linhas de log e não muda com o corte da classe
	private static final Logger log = LoggerFactory.getLogger(Agendador.class);

	/** O teto de respostas por conversa vale por 24 horas (spec RS, decisão do dono). */
	private static final Duration JANELA_DOS_TURNOS = Duration.ofHours(24);

	private final RepositorioDePedidos pedidos;
	private final Clock relogio;
	private final EstadoDaConversa estado;
	private final ConfigDoAtendimento configs;
	private final Modos modos;
	private final HorarioComercial horario;
	private final EscolhaDoProvedor escolha;
	private final ProvedorDoAtendimento provedor;
	private final MontagemDoPedido montagem;
	private final Transferencias transferencias;
	private final NumerosDoAgendador numeros;
	private final ConferenciaDoEnvio conferencia;
	private final ContatosIgnorados ignorados;

	PreparacaoDoPedido(RepositorioDePedidos pedidos, Clock relogio, EstadoDaConversa estado, ConfigDoAtendimento configs, Modos modos,
			HorarioComercial horario, EscolhaDoProvedor escolha, ProvedorDoAtendimento provedor, MontagemDoPedido montagem,
			Transferencias transferencias, NumerosDoAgendador numeros, ConferenciaDoEnvio conferencia, ContatosIgnorados ignorados) {
		this.pedidos = pedidos;
		this.relogio = relogio;
		this.estado = estado;
		this.configs = configs;
		this.modos = modos;
		this.horario = horario;
		this.escolha = escolha;
		this.provedor = provedor;
		this.montagem = montagem;
		this.transferencias = transferencias;
		this.numeros = numeros;
		this.conferencia = conferencia;
		this.ignorados = ignorados;
	}

	private String agora() {
		return Tempo.agora(relogio);
	}

	private Preparado abrirPedido(long conversaId, ConfigDoAtendimento.Config cfg, String modo, long ultima,
			String momento) {
		String pedidoId = UUID.randomUUID().toString();
		MontagemDoPedido.Montado montado = montagem.montar(conversaId, cfg, pedidoId, modo, ultima);
		long id = estado.emTransacao(() -> {
			pedidos.iniciarGeracao(conversaId, momento);
			// O provedor que vai responder fica no pedido, e o transporte
			return pedidos.abrir(pedidoId, conversaId, modo, ultima, montado.novasId(), momento,
					escolha.nuvemAtiva() ? EscolhaDoProvedor.NUVEM : EscolhaDoProvedor.EMPRESA, provedor.transporte());
		});
		return new Preparado(id, montado.tipado());
	}

	private boolean semTelefone(long conversaId, String jid) {
		if (Jids.telefoneDoJid(jid) != null) {
			return false;
		}
		log.warn("Atendimento: conversa {} sem telefone no jid: nenhum pedido ao endpoint", conversaId);
		return true;
	}

	private @Nullable Preparado prepararSombra(long conversaId, String jid, EstadoDaConversa.LinhaDeEstado atual,
			ConfigDoAtendimento.Config cfg, String momento) {
		if ("silenciada".equals(atual.estado())) {
			return null;
		}
		Long ultima = montagem.ultimaDoCliente(conversaId);
		if (ultima == null) {
			return null;
		}
		// Já pedido para esta mesma mensagem (inclusive se falhou): não repete o lote. O interrompido não conta
		boolean jaPedido = pedidos.jaPedidoNaSombra(conversaId, ultima);
		if (jaPedido || semTelefone(conversaId, jid)) {
			return null;
		}
		if (provedor.limiteAtingido(conversaId)) {
			log.info("Atendimento: conversa {} atingiu o limite de custo do dia: pedido sombra pulado", conversaId);
			return null;
		}
		return abrirPedido(conversaId, cfg, "sombra", ultima, momento);
	}

	/** Preparado, Automatica ou null. */
	private @Nullable Preparacao prepararReal(long conversaId, String jid, long numeroId, EstadoDaConversa.LinhaDeEstado atual,
			ConfigDoAtendimento.Config cfg, String momento) {
		if (!"ia".equals(atual.estado())) {
			return null;
		}
		if (numeros.parado(numeroId)) {
			log.info("Atendimento: número {} desativado ou desconectado: nenhum pedido para a conversa {}", numeroId, conversaId);
			return null;
		}
		if ("so_fora_do_horario".equals(cfg.modo()) && horario.dentroAgora(cfg)) {
			return null;
		}
		// O atendente ou a IA já falaram depois do cliente: não há o que responder
		if (!pedidos.ultimaEDoCliente(conversaId)) {
			return null;
		}
		if (conferencia.respostasNaHora(numeroId) >= cfg.maxRespostasHora()) {
			log.warn("Atendimento: número {} atingiu {} respostas da IA na última hora: a conversa {} passa para o atendente", numeroId,
					cfg.maxRespostasHora(), conversaId);
			if (estado.pararPorLimite(conversaId)) {
				return new Automatica("limite_hora", null, true);
			}
			return null;
		}
		Long ultima = montagem.ultimaDoCliente(conversaId);
		// A IA já respondeu demais sem um atendente: transfere em vez de pedir de novo
		if (transferencias.turnosDaIa(conversaId, Tempo.mais(momento, JANELA_DOS_TURNOS.negated())) >= cfg.maxTurnosIa()) {
			log.info("Atendimento: conversa {} com {} ou mais respostas da IA seguidas: passa para o atendente", conversaId,
					cfg.maxTurnosIa());
			return new Automatica("muitos_turnos", ultima, false);
		}
		if (semTelefone(conversaId, jid)) {
			// Sem telefone o endpoint não pode ser chamado: a conversa vai para o atendente, sem mensagem ao cliente, uma vez só
			if (!transferencias.jaTransferidaPor(conversaId, "sem_telefone")
					&& estado.transferir(conversaId, "sem_telefone", "sistema")) {
				return new Automatica("sem_telefone", null, true);
			}
			return null;
		}
		if (provedor.limiteAtingido(conversaId)) {
			// Sem chamar a IA: a conversa vai para o atendente, com a mensagem de transferência
			log.warn("Atendimento: conversa {} atingiu o limite de custo do dia: passa para o atendente", conversaId);
			return new Automatica("limite_custo", ultima, false);
		}
		return abrirPedido(conversaId, cfg, "real", ultima, momento);
	}

	/**
	 * Passo 1, sob o lock da conversa: relê a config e o estado, zera responder_em e, se há o que pedir, abre o pedido e monta o
	 * pedido. null = nada a pedir; Automatica = transferir em vez de pedir.
	 */
	@Nullable
	Preparacao preparar(long conversaId) {
		return estado.emTransacao(() -> {
			RepositorioDePedidos.DaConversa conversa = pedidos.daConversa(conversaId);
			EstadoDaConversa.LinhaDeEstado atual = estado.linha(conversaId);
			if (conversa == null || atual == null) {
				return null;
			}
			String momento = agora();
			pedidos.zerarResponderEm(conversaId, momento);
			// Contato da lista "a IA não responde" (spec G, G3): mesmo com um pedido agendado antes da marca, nada é pedido nem enviado
			if (ignorados.ignorado(conversa.numeroId(), conversa.jid())) {
				log.info("Atendimento: conversa {} de contato que a IA não responde: nenhum pedido", conversaId);
				return null;
			}
			ConfigDoAtendimento.Config cfg = configs.config(conversa.numeroId());
			if (!"sombra".equals(cfg.modo()) && !modos.real(cfg.modo())) {
				log.info("Atendimento: pedido da conversa {} descartado (modo {})", conversaId, cfg.modo());
				return null;
			}
			// Spec I, I4 (D7): sem "Serviços e preços" na base a IA não responde (a sombra só rascunha, não fala com o cliente)
			if (modos.real(cfg.modo()) && !"comandos".equals(cfg.papel()) && !SecoesDaBase.temServicos(cfg.iaBase())) {
				log.info("Atendimento: pedido da conversa {} descartado (base sem Serviços e preços)", conversaId);
				return null;
			}
			if (!escolha.configurado()) {
				escolha.avisarSemProvedor(conversa.numeroId());
				return null;
			}
			if ("sombra".equals(cfg.modo())) {
				return prepararSombra(conversaId, conversa.jid(), atual, cfg, momento);
			}
			return prepararReal(conversaId, conversa.jid(), conversa.numeroId(), atual, cfg, momento);
		});
	}
}
