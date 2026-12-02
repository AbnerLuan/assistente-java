package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.Nullable;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.infra.RepositorioDePedidos;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

import static br.com.confirmia.assistente.atendimento.Agendador.BATIMENTO_S;
import static br.com.confirmia.assistente.atendimento.Agendador.MARCA_AUTOMATICA;
import static br.com.confirmia.assistente.atendimento.Agendador.RECUPERAR_ABERTO_ATE_MIN;
import static br.com.confirmia.assistente.atendimento.Agendador.RECUPERAR_ATE_MIN;

/**
 * O que o agendador faz na subida para consertar o que uma queda interrompeu (pedidos em aberto, respondidos e não enviados,
 * transferências no meio do envio, agendados vencidos) e o batimento que mede a queda. Nunca refaz um envio que já começou
 * (garantia 7): o pedido marcado "enviando" vira "interrompido_no_envio" e não é refeito.
 */
@Component
@NoPerfilAtendimento
public class RecuperacaoNaSubida {

	// O logger é o do Agendador: o nome sai nas linhas de log e não muda com o corte da classe
	private static final Logger log = LoggerFactory.getLogger(Agendador.class);

	private final RepositorioDePedidos pedidos;
	private final Clock relogio;
	private final EstadoDaConversa estado;
	private final ConfigDoAtendimento configs;
	private final Modos modos;
	private final Transferencias transferencias;
	private final Realertas realertas;
	private final EstadoDoAgendador memoria;
	private final ConferenciaDoEnvio conferencia;
	private final TransferenciaAutomatica automaticas;
	private final PercursoDosClientes percurso;
	private final ContatosIgnorados ignorados;

	RecuperacaoNaSubida(RepositorioDePedidos pedidos, Clock relogio, EstadoDaConversa estado, ConfigDoAtendimento configs, Modos modos,
			Transferencias transferencias, Realertas realertas, EstadoDoAgendador memoria, ConferenciaDoEnvio conferencia,
			TransferenciaAutomatica automaticas, PercursoDosClientes percurso, ContatosIgnorados ignorados) {
		this.pedidos = pedidos;
		this.relogio = relogio;
		this.estado = estado;
		this.configs = configs;
		this.modos = modos;
		this.transferencias = transferencias;
		this.realertas = realertas;
		this.memoria = memoria;
		this.conferencia = conferencia;
		this.automaticas = automaticas;
		this.percurso = percurso;
		this.ignorados = ignorados;
	}

	private ProximosPassos proximosPassos;
	private br.com.confirmia.assistente.atendimento.agenda.RecuperacaoDaAgenda agenda;

	/** Por método (não pelo construtor): a agenda (AG4) é de uma fatia e o construtor segue o de sempre. */
	@org.springframework.beans.factory.annotation.Autowired
	void agenda(br.com.confirmia.assistente.atendimento.agenda.RecuperacaoDaAgenda agenda) {
		this.agenda = agenda;
	}

	/** Por método (não pelo construtor): o resumo do pré-agendamento (VP) é de uma fatia e o construtor segue o de sempre. */
	@org.springframework.beans.factory.annotation.Autowired
	void proximosPassos(ProximosPassos proximosPassos) {
		this.proximosPassos = proximosPassos;
	}

	private String agora() {
		return Tempo.agora(relogio);
	}

	private static String minutosAntes(String momento, int minutos) {
		return Tempo.mais(momento, Duration.ofMinutes(-minutos));
	}

	/** Pedido que ficou em aberto: concluído como "interrompido", e a conversa volta a ser agendada (se {@code reagendar}). */
	void interromper(long pedidoDbId, long conversaId, String momento, boolean reagendar) {
		estado.emTransacao(() -> {
			pedidos.concluirComoInterrompido(pedidoDbId, momento);
			if (reagendar) {
				pedidos.reagendar(conversaId, momento);
			}
		});
	}

	// --- batimento ---

	/** Grava que o agendador está vivo agora (ou em {@code momento}). */
	void bater(@Nullable String momento) {
		String em = momento == null ? agora() : momento;
		// O batimento é do processo, não de um cliente: meta é global (F3, D7)
		ContextoDoCliente.global(() -> {
			pedidos.gravarBatimento(em);
			return null;
		});
		memoria.ultimoBatimento(em);
	}

	/** No laço: no primeiro ciclo e depois a cada BATIMENTO_S, no máximo (não escreve a cada 2 s). */
	void baterSePreciso() {
		String momento = agora();
		String ultimo = memoria.ultimoBatimento();
		if (ultimo == null || momento.compareTo(Tempo.mais(ultimo, Duration.ofSeconds(BATIMENTO_S))) >= 0) {
			bater(momento);
		}
	}

	// --- recuperação ---

	/**
	 * Pedidos reais respondidos que não chegaram ao envio: "interrompido", e um pedido novo se o cliente ainda espera a IA e a
	 * resposta é recente. Os que caíram no meio do envio viram "interrompido_no_envio" e nunca são refeitos (garantia 7).
	 */
	private int recuperarNaoEnviados(String momento, boolean refazer) {
		int noEnvio = pedidos.marcarInterrompidosNoEnvio();
		if (noEnvio > 0) {
			log.warn("Atendimento: {} pedido(s) interrompido(s) no meio do envio ao cliente: não serão refeitos", noEnvio);
		}
		String recente = minutosAntes(momento, RECUPERAR_ATE_MIN);
		List<RepositorioDePedidos.Pendente> pendentes = pedidos.respondidosSemEnvio();
		for (RepositorioDePedidos.Pendente p : pendentes) {
			// AG4, DG4.12: o pedido que já escreveu na agenda não volta à IA; o contato recebe a mensagem padrão do efeito, uma vez (fora da transação)
			boolean daAgenda = agenda != null && agenda.recuperar(p.id(), p.conversaId(), p.numeroId(),
					() -> podeAvisarDaAgenda(p.conversaId(), p.numeroId(), p.ultimaMsgClienteId()));
			boolean refeito = estado.emTransacao(() -> {
				pedidos.descartarComoInterrompido(p.id());
				EstadoDaConversa.LinhaDeEstado atual = estado.linha(p.conversaId());
				// Spec O, O3: contato da lista "Não é cliente" não ganha pedido novo (a IA não responde a ele)
				if (refazer && !daAgenda && p.concluidoEm().compareTo(recente) >= 0 && atual != null && "ia".equals(atual.estado())
						&& !ignorados.ignoradaDaConversa(p.conversaId()) && pedidos.ultimaEDoCliente(p.conversaId())) {
					pedidos.reagendar(p.conversaId(), momento);
					return true;
				}
				return false;
			});
			// A empresa decidiu transferir e o pedido não será refeito: a decisão vale, sem mensagem ao cliente, e a equipe é
			// avisada. Só se nada mudou desde o pedido (as conferências do envio, só leitura)
			if (!refeito && "transferir".equals(p.acao())
					&& conferencia.motivoDoDescarte(p.conversaId(), p.numeroId(), p.ultimaMsgClienteId(), 0) == null
					&& transferirRecuperada(p.conversaId(), p.motivo(), pedidos.resumoDoPedido(p.id()).orElse(null))) {
				memoria.aviso(p.conversaId());
			}
		}
		return pendentes.size() + noEnvio;
	}

	/**
	 * A transferência que a empresa ou a IA decidiu, aplicada pela recuperação. Com o resumo do pré-agendamento guardado com o pedido (VP, D13) ela
	 * sai como a transferência com resumo: origem {@code sistema}, a linha de {@code proximo_passo} e a referência no evento, na mesma transação;
	 * sem ele, como sempre (origem {@code ia}). True se transferiu.
	 */
	private boolean transferirRecuperada(long conversaId, String motivo, RepositorioDePedidos.@Nullable ResumoDoPedido guardado) {
		ProximoPasso resumo = guardado == null ? null : ProximoPasso.ler(JsonDoPythonLido.ler(guardado.json()));
		if (guardado == null || resumo == null) {
			return estado.transferir(conversaId, motivo, "ia");
		}
		return estado.transferir(conversaId, ProximoPasso.MOTIVO, "sistema",
				() -> proximosPassos.gravarComId(conversaId, guardado.numeroId(), guardado.ultimaMsgClienteId(), guardado.pedidoId(), resumo));
	}

	/**
	 * Na subida, antes de marcar os envios interrompidos: a transferência cuja mensagem ao cliente estava saindo quando o processo
	 * caiu (pedida pela empresa, com a marca "enviando", ou automática, com a MARCA_AUTOMATICA) é aplicada agora, sem reenviar nada.
	 * Só a partir de "ia". Devolve as conversas transferidas, para o aviso à equipe.
	 */
	private List<Long> recuperarTransferencias() {
		var transferidas = new ArrayList<Long>();
		for (RepositorioDePedidos.Marcado p : pedidos.transferenciasPedidasEmEnvio()) {
			// Spec O, O3: contato da lista "Não é cliente" nunca fica "esperando a equipe": a transferência que a recuperação recriaria não vale
			if (ignorados.ignoradaDaConversa(p.conversaId())) {
				continue;
			}
			if (transferirRecuperada(p.conversaId(), p.motivo(), pedidos.resumoDaTransferenciaEmEnvio(p.conversaId()).orElse(null))) {
				transferidas.add(p.conversaId());
			}
		}
		for (RepositorioDePedidos.Marcado a : pedidos.automaticasEmEnvio(MARCA_AUTOMATICA)) {
			String motivo = a.motivo().substring(MARCA_AUTOMATICA.length());
			if (ignorados.ignoradaDaConversa(a.conversaId())) {
				automaticas.desmarcarAutomatica(a.conversaId(), a.motivo(), null);
			}
			else if (estado.transferir(a.conversaId(), motivo, "sistema")) {
				transferidas.add(a.conversaId());
			}
			else {
				automaticas.desmarcarAutomatica(a.conversaId(), a.motivo(), null);
			}
		}
		if (!transferidas.isEmpty()) {
			log.warn("Atendimento: {} transferência(s) interrompida(s) no envio da mensagem ao cliente: aplicadas na subida, sem reenviar",
					transferidas.size());
		}
		return transferidas;
	}

	/** Avisa a equipe das transferências aplicadas pela recuperação (uma vez cada), em cada cliente ativo. Devolve quantas avisou. */
	int avisarRecuperadas() {
		var avisadas = new AtomicInteger();
		percurso.paraCada(Alcance.ATIVOS, "avisos das transferências recuperadas", cliente -> avisadas.addAndGet(avisarDoCliente()));
		return avisadas.get();
	}

	private int avisarDoCliente() {
		int avisadas = 0;
		for (long conversaId : memoria.tirarAvisosDaSubida()) {
			if (transferencias.avisar(conversaId, null, null)) {
				avisadas++;
			}
		}
		return avisadas;
	}

	/**
	 * Modos reais: um responder_em que venceu há mais de RECUPERAR_ATE_MIN mostra que o bot ficou fora do ar esse tempo, e o webhook
	 * pode ter perdido mensagens do atendente: a IA responderia fora de contexto. O agendado cai, e a próxima mensagem do cliente
	 * agenda. O sombra não envia nada: fica como está. Com {@code todos} (queda longa), cai também o agendado no futuro.
	 */
	private int descartarAgendadosAntigos(String momento, boolean todos) {
		String vencidoDemais = minutosAntes(momento, RECUPERAR_ATE_MIN);
		List<RepositorioDePedidos.Agendada> agendadas = pedidos.agendadas();
		int descartadas = 0;
		for (RepositorioDePedidos.Agendada a : agendadas) {
			if (!todos && a.responderEm().compareTo(vencidoDemais) >= 0) {
				continue;
			}
			if (!modos.real(configs.config(a.numeroId()).modo())) {
				continue;
			}
			pedidos.descartarAgendada(a.conversaId(), momento);
			descartadas++;
			if (!todos) {
				log.info("Atendimento: conversa {} com pedido agendado vencido há mais de {} min (bot fora do ar): não pede (a próxima "
						+ "mensagem do cliente agenda)", a.conversaId(), RECUPERAR_ATE_MIN);
			}
		}
		return descartadas;
	}

	/**
	 * Na subida, antes do primeiro ciclo: percorre os clientes ativos. O "vivo em" é lido uma vez (é do processo, F3 D7) e vale para todos; o
	 * batimento é gravado uma vez, no fim, e só se nenhum cliente falhou (uma subida que cai logo em seguida mede a queda a partir dele).
	 * Devolve quantos pedidos estavam em aberto ou respondidos sem envio, somando os clientes.
	 */
	int recuperarInterrompidos() {
		String momento = agora();
		String vivoEm = ContextoDoCliente.global(pedidos::batimento);
		var total = new AtomicInteger();
		var resultado = percurso.paraCada(Alcance.ATIVOS, "recuperação do agendador", cliente -> total.addAndGet(recuperarDoCliente(momento, vivoEm)));
		if (resultado.falhas() == 0) {
			bater(momento);
		}
		return total.get();
	}

	/** As mesmas conferências da recuperação do envio: IA ainda no comando, contato fora da lista "Não é cliente", ninguém escreveu depois (AG4, DG4.12). */
	private boolean podeAvisarDaAgenda(long conversaId, long numeroId, @Nullable Long ultimaMsgClienteId) {
		EstadoDaConversa.LinhaDeEstado atual = estado.linha(conversaId);
		return atual != null && "ia".equals(atual.estado()) && !ignorados.ignoradaDaConversa(conversaId)
				&& conferencia.motivoDoDescarte(conversaId, numeroId, ultimaMsgClienteId, 0) == null;
	}

	/** A recuperação de um cliente (no contexto dele), com o "vivo em" que o processo deixou. */
	private int recuperarDoCliente(String momento, @Nullable String vivoEm) {
		List<RepositorioDePedidos.Aberto> abertos = pedidos.emAberto();
		// Queda longa (fora do ar há mais de RECUPERAR_ATE_MIN pelo batimento, ou sem batimento): nos modos reais nada do que estava
		// agendado ou em curso é refeito. O sombra não envia nada: sem mudança
		boolean quedaLonga = vivoEm == null || vivoEm.compareTo(minutosAntes(momento, RECUPERAR_ATE_MIN)) < 0;
		String abertoRecente = minutosAntes(momento, RECUPERAR_ABERTO_ATE_MIN);
		int naoRefeitos = 0;
		memoria.avisosDaSubida(recuperarTransferencias());
		for (RepositorioDePedidos.Aberto p : abertos) {
			boolean reagendar = !"real".equals(p.modo()) || (!quedaLonga && p.iniciadoEm().compareTo(abertoRecente) >= 0);
			// AG4, DG4.12: o pedido que já escreveu na agenda não volta à IA (nem depois de queda longa); o contato recebe a mensagem padrão do efeito, uma vez
			if ("real".equals(p.modo()) && agenda != null && agenda.recuperar(p.id(), p.conversaId(), pedidos.numeroDaConversa(p.conversaId()),
					() -> podeAvisarDaAgenda(p.conversaId(), pedidos.numeroDaConversa(p.conversaId()),
							pedidos.ultimaDoPedido(p.id()).map(u -> u.id()).orElse(null)))) {
				reagendar = false;
			}
			if (!reagendar) {
				naoRefeitos++;
				log.info("Atendimento: pedido {} em aberto desde {} (bot fora do ar): interrompido, não refeito", p.id(), p.iniciadoEm());
			}
			interromper(p.id(), p.conversaId(), momento, reagendar);
		}
		int naoEnviados = recuperarNaoEnviados(momento, !quedaLonga);
		int agendados = descartarAgendadosAntigos(momento, quedaLonga);
		if (quedaLonga) {
			realertas.retomarDepoisDaQueda(momento, vivoEm);
			log.info("Atendimento: bot fora do ar desde {} (mais de {} min): {} agendado(s) descartado(s), {} pedido(s) em aberto e {} "
					+ "respondido(s) sem envio não refeitos nos modos com IA", vivoEm != null ? vivoEm : "(sem registro)",
					RECUPERAR_ATE_MIN, agendados, naoRefeitos, naoEnviados);
		}
		if (!abertos.isEmpty() || naoEnviados > 0) {
			log.warn("Atendimento: {} pedido(s) ao endpoint interrompido(s) na última execução ({} já respondido(s), sem envio); serão "
					+ "refeitos se o cliente ainda espera", abertos.size() + naoEnviados, naoEnviados);
		}
		return abertos.size() + naoEnviados;
	}
}
