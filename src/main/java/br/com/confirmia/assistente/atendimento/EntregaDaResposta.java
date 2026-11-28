package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;
import br.com.confirmia.assistente.atendimento.infra.RepositorioDePedidos;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.concorrencia.TravasDeEnvio;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.canal.CanalDoNumero;
import br.com.confirmia.assistente.canal.Envio;

import static br.com.confirmia.assistente.atendimento.Agendador.DIGITANDO_BASE_S;
import static br.com.confirmia.assistente.atendimento.Agendador.DIGITANDO_CARACTERES_POR_S;
import static br.com.confirmia.assistente.atendimento.Agendador.DIGITANDO_MAX_S;
import static br.com.confirmia.assistente.atendimento.Agendador.ENVIANDO;
import static br.com.confirmia.assistente.atendimento.Agendador.conferirCancelamento;

/**
 * Passos 5 a 7 dos modos reais: a resposta (ou a transferência pedida pela empresa) sai ao cliente sob o lock da conversa e a trava de
 * envio do destino. O "digitando" fica fora do lock; o envio e a marcação do pedido acontecem sob o mesmo lock, então um pedido nunca é
 * enviado duas vezes. A mensagem enviada fica em {@code mensagem_enviada} antes de soltar o lock (garantia 9) e a mensagem da IA é
 * gravada ainda sob ele. O aviso à equipe sai depois de soltar o lock da conversa: nenhuma thread segura dois locks de conversa.
 */
@Component
@NoPerfilAtendimento
public class EntregaDaResposta {

	// O logger é o do Agendador: o nome sai nas linhas de log e não muda com o corte da classe
	private static final Logger log = LoggerFactory.getLogger(Agendador.class);

	private final RepositorioDePedidos pedidos;
	private final Clock relogio;
	private final EstadoDaConversa estado;
	private final ConfigDoAtendimento configs;
	private final LocksDeConversa locks;
	private final TravasDeEnvio travas;
	private final NumerosDoAgendador numeros;
	private final EstadoDoAgendador memoria;
	private final ReservasDaHora reservas;
	private final EsperaDoDigitando espera;
	private final ConferenciaDoEnvio conferencia;
	private final ProximosPassos proximosPassos;
	private final EscolhaDoProvedor provedor;

	EntregaDaResposta(RepositorioDePedidos pedidos, Clock relogio, EstadoDaConversa estado, ConfigDoAtendimento configs,
			LocksDeConversa locks, TravasDeEnvio travas, NumerosDoAgendador numeros, EstadoDoAgendador memoria,
			ReservasDaHora reservas, EsperaDoDigitando espera, ConferenciaDoEnvio conferencia, ProximosPassos proximosPassos,
			EscolhaDoProvedor provedor) {
		this.provedor = provedor;
		this.pedidos = pedidos;
		this.relogio = relogio;
		this.estado = estado;
		this.configs = configs;
		this.locks = locks;
		this.travas = travas;
		this.numeros = numeros;
		this.memoria = memoria;
		this.reservas = reservas;
		this.espera = espera;
		this.conferencia = conferencia;
		this.proximosPassos = proximosPassos;
	}

	private String agora() {
		return Tempo.agora(relogio);
	}

	private void marcar(long pedidoDbId, int enviadas, @Nullable String descartadaMotivo) {
		pedidos.marcar(pedidoDbId, enviadas, descartadaMotivo);
	}

	/**
	 * Envia e grava como mensagem da IA exatamente o texto que veio do provedor. null = enviada; senão o motivo do descarte (de
	 * {@code conferir}) ou "erro_envio". Sob o lock da conversa; a trava de envio do destino deixa o envio visível a outro número do bot
	 * até o registro em mensagem_enviada. Ela pode esperar outro número enviando ao mesmo cliente: por isso a conferência roda depois
	 * de obtê-la, sem nenhuma espera até o enviarTexto.
	 */
	@Nullable
	String enviarUma(CanalDoNumero canal, long conversaId, long numeroId, String jid, String texto, Supplier<String> conferir,
			@Nullable Long pedidoDbId, ReservasDaHora.@Nullable Reserva reserva) {
		record Saida(String motivo, Envio envio) {
		}
		Saida saida;
		try {
			saida = travas.comTrava(jid, numeroId, texto, () -> {
				String motivo = conferir.get();
				if (motivo != null) {
					return new Saida(motivo, null);
				}
				return new Saida(null, canal.enviarTexto(jid, texto, conversaId));
			});
		}
		catch (CancellationException cancelada) {
			throw cancelada;
		}
		catch (RuntimeException erro) {
			log.error("Atendimento: falha ao enviar a resposta da IA na conversa {}", conversaId, erro);
			return "erro_envio";
		}
		if (saida.motivo() != null) {
			return saida.motivo();
		}
		Envio envio = saida.envio();
		if (!envio.ok()) {
			conferirCancelamento();
			log.error("Atendimento: o envio da resposta da IA na conversa {} falhou", conversaId);
			return "erro_envio";
		}
		String momento = agora();
		estado.emTransacao(() -> {
			pedidos.gravarMensagemDaIa(conversaId, texto, momento, envio.waMsgId(), pedidoDbId);
			pedidos.registrarUltimaIa(conversaId, momento);
			pedidos.registrarUltimaMensagem(conversaId, momento);
			if (reserva != null) {
				reserva.soltar(1); // já está em `mensagem`: a contagem gravada a inclui
			}
		});
		// Só depois de gravada: sendText confirmado => a mensagem 'assistant' fica (garantia 9)
		conferirCancelamento();
		return null;
	}

	/** Passos 5 a 7 dos modos reais. True se a conversa foi transferida (a equipe é avisada depois, fora do lock). */
	boolean entregar(long pedidoDbId, Resultado resultado, long conversaId, long numeroId, String jid) {
		CanalDoNumero canal = numeros.canal(numeroId);
		if (canal == null) {
			return false;
		}
		if (resultado.silenciosa()) {
			return transferirSilenciosa(pedidoDbId, resultado, conversaId, numeroId, jid);
		}
		if ("responder".equals(resultado.acao()) && !conferencia.jaDescartada(pedidoDbId, conversaId, numeroId, resultado.mensagens().size())) {
			String primeira = resultado.mensagens().get(0);
			double segundos = Math.min(DIGITANDO_BASE_S + br.com.confirmia.assistente.base.texto.PythonTexto.tamanho(primeira)
					/ (double) DIGITANDO_CARACTERES_POR_S, DIGITANDO_MAX_S);
			// A saída do bloco desliga o "digitando" (inclusive em erro), antes de tomar o lock
			try (var digitando = canal.digitando(jid)) {
				espera.dormir(Duration.ofNanos(Math.round(segundos * 1e9)));
			}
			conferirCancelamento();
		}
		return locks.comLock(numeroId, jid, () -> {
			var ultimaDoPedido = estado.emTransacao(() -> pedidos.ultimaDoPedido(pedidoDbId).orElse(null));
			if (ultimaDoPedido == null) {
				return false; // a conversa foi apagada
			}
			Long ultima = ultimaDoPedido.id();
			int aEnviar = "responder".equals(resultado.acao()) ? resultado.mensagens().size() : 0;
			String motivo = estado.emTransacao(() -> conferencia.motivoDoDescarte(conversaId, numeroId, ultima, aEnviar));
			if (motivo != null) {
				marcar(pedidoDbId, 0, motivo);
				log.info("Atendimento: resposta do pedido {} descartada ({}): nada enviado", pedidoDbId, motivo);
				return "limite_hora".equals(motivo) && estado.pararPorLimite(conversaId);
			}
			Thread tarefa = Thread.currentThread();
			memoria.comecouEnviar(tarefa);
			ReservasDaHora.Reserva reserva = reservas.reserva(numeroId);
			try {
				// Antes do primeiro POST: numa queda daqui em diante, o pedido não é refeito
				marcar(pedidoDbId, 0, ENVIANDO);
				Supplier<String> conferirTudo = () -> {
					String m = estado.emTransacao(() -> {
						String descarte = conferencia.motivoDoDescarte(conversaId, numeroId, ultima, aEnviar);
						if (descarte == null && aEnviar > 0 && reserva.n() == 0) {
							reserva.fazer(aEnviar);
						}
						return descarte;
					});
					return m;
				};
				if ("responder".equals(resultado.acao())) {
					return enviarRespostas(pedidoDbId, resultado.mensagens(), canal, conversaId, numeroId, jid, conferirTudo, reserva);
				}
				return enviarTransferencia(pedidoDbId, resultado, canal, conversaId, numeroId, jid, conferirTudo, ultima);
			}
			finally {
				reserva.soltar(null);
				memoria.parouDeEnviar(tarefa);
			}
		});
	}

	/**
	 * Recibo NAO_ASSOCIADO ou FALHA_CADASTRO do gateway: sob o lock, com as conferências do envio, a conversa vai para o colaborador sem
	 * nenhuma mensagem ao cliente (motivo do sistema). True se transferiu.
	 */
	private boolean transferirSilenciosa(long pedidoDbId, Resultado resultado, long conversaId, long numeroId, String jid) {
		boolean transferiu = locks.comLock(numeroId, jid, () -> {
			var ultimaDoPedido = pedidos.ultimaDoPedido(pedidoDbId).orElse(null);
			if (ultimaDoPedido == null) {
				return false;
			}
			String motivo = estado.emTransacao(() -> conferencia.motivoDoDescarte(conversaId, numeroId, ultimaDoPedido.id(), 0));
			if (motivo != null) {
				marcar(pedidoDbId, 0, motivo);
				log.info("Atendimento: transferência sem mensagem do pedido {} descartada ({})", pedidoDbId, motivo);
				return false;
			}
			boolean transferido = estado.transferir(conversaId, resultado.motivo(), "sistema");
			marcar(pedidoDbId, 0, transferido ? null : "estado_mudou");
			return transferido;
		});
		if (transferiu) {
			log.info("Atendimento: conversa {} passa para o colaborador sem mensagem ao cliente ({}, pedido {})", conversaId,
					resultado.motivo(), pedidoDbId);
		}
		return transferiu;
	}

	/** Antes da 1ª mensagem, a conferência completa de novo; antes das seguintes, estado, modo e número. */
	private boolean enviarRespostas(long pedidoDbId, List<String> mensagens, CanalDoNumero canal, long conversaId, long numeroId,
			String jid, Supplier<String> conferirTudo, ReservasDaHora.Reserva reserva) {
		for (int jaEnviadas = 0; jaEnviadas < mensagens.size(); jaEnviadas++) {
			Supplier<String> conferir = jaEnviadas > 0 ? () -> estado.emTransacao(() -> conferencia.motivoDoEstado(conversaId, numeroId))
					: conferirTudo;
			String motivo = enviarUma(canal, conversaId, numeroId, jid, mensagens.get(jaEnviadas), conferir, pedidoDbId,
					reserva);
			if (motivo != null) {
				// As seguintes não saem, e não há nova tentativa
				marcar(pedidoDbId, jaEnviadas, motivo);
				log.info("Atendimento: pedido {} parou depois de {} mensagem(ns) ({})", pedidoDbId, jaEnviadas, motivo);
				return "limite_hora".equals(motivo) && estado.pararPorLimite(conversaId);
			}
			marcar(pedidoDbId, jaEnviadas + 1, ENVIANDO);
		}
		marcar(pedidoDbId, mensagens.size(), null);
		return false;
	}

	record MensagemETransferencia(boolean transferiu, boolean enviou, @Nullable String descarte) {
	}

	/**
	 * Comum à transferência pedida pela empresa e às automáticas com mensagem, sob o lock: a mensagem ao cliente (com as conferências de
	 * {@code conferir}, dentro da trava de envio) e, mesmo se o envio falhar, a transferência (o atendente precisa assumir de qualquer
	 * jeito). Descartada na conferência, nada é enviado nem transferido.
	 */
	MensagemETransferencia mensagemETransferencia(CanalDoNumero canal, long conversaId, long numeroId, String jid, String texto,
			String motivo, String origem, Supplier<String> conferir, @Nullable Long pedidoDbId) {
		return mensagemETransferencia(canal, conversaId, numeroId, jid, texto, motivo, origem, conferir, pedidoDbId, null);
	}

	/** A mesma, com {@code aoTransferir} na transação da transferência (grava o resumo do pré-agendamento, VP D13, e devolve o id da linha). */
	MensagemETransferencia mensagemETransferencia(CanalDoNumero canal, long conversaId, long numeroId, String jid, String texto,
			String motivo, String origem, Supplier<String> conferir, @Nullable Long pedidoDbId,
			@Nullable Supplier<@Nullable Long> aoTransferir) {
		String descarte = enviarUma(canal, conversaId, numeroId, jid, texto, conferir, pedidoDbId, null);
		if (descarte != null && !"erro_envio".equals(descarte)) {
			return new MensagemETransferencia(false, false, descarte);
		}
		boolean enviou = descarte == null;
		if (!estado.transferir(conversaId, motivo, origem, aoTransferir)) {
			// O estado mudou enquanto a mensagem saía (bloqueio, painel): ele vale, nada por cima
			return new MensagemETransferencia(false, enviou, "estado_mudou");
		}
		return new MensagemETransferencia(true, enviou, descarte);
	}

	/**
	 * VE, D12: a IA na nuvem que passa a conversa com {@code pergunta_de_saude} faz uma transferência automática (origem {@code sistema}, rótulo fixo
	 * de {@link Transferencias#AUTOMATICAS}); no sistema da empresa o motivo é livre e segue como pedido dela.
	 */
	private boolean automaticaDeSaude(Resultado resultado) {
		return provedor.nuvemAtiva() && Transferencias.MOTIVO_PERGUNTA_DE_SAUDE.equals(Transferencias.normalizarMotivo(resultado.motivo()));
	}

	/**
	 * Num número com nicho (saúde e estética, D12/D17) o motivo livre da IA pode carregar o que a pessoa contou e iria ao aviso do grupo e ao banco: só os códigos conhecidos
	 * ({@link Transferencias#AUTOMATICAS}) passam, o resto vira o rótulo {@link Transferencias#MOTIVO_GENERICO}. Os números sem nicho ficam como estão.
	 */
	private String motivoParaGravar(String motivo, long numeroId) {
		if (configs.config(numeroId).nicho() == null) {
			return motivo;
		}
		return Transferencias.AUTOMATICAS.containsKey(Transferencias.normalizarMotivo(motivo)) ? Transferencias.normalizarMotivo(motivo)
				: Transferencias.MOTIVO_GENERICO;
	}

	/**
	 * A transferência pedida pela empresa ou pela IA na nuvem. O motivo é interno: nunca vai ao cliente. Com o resumo do pré-agendamento (VP, D13)
	 * ela é gravada como do sistema (o motivo {@code pre_agendamento} é um dos rótulos de {@link Transferencias#AUTOMATICAS}), com o resumo no
	 * evento e na tabela {@code proximo_passo}, e o mesmo pedido reprocessado não reavisa a equipe.
	 */
	private boolean enviarTransferencia(long pedidoDbId, Resultado resultado, CanalDoNumero canal, long conversaId, long numeroId,
			String jid, Supplier<String> conferirTudo, @Nullable Long ultimaMensagemId) {
		String texto = resultado.mensagemCliente() != null && !resultado.mensagemCliente().isEmpty() ? resultado.mensagemCliente()
				: configs.config(numeroId).mensagemTransferencia();
		ProximoPasso resumo = resultado.proximoPasso();
		Supplier<@Nullable Long> gravar = resumo == null ? null
				: () -> proximosPassos.gravarComId(conversaId, numeroId, ultimaMensagemId, pedidoDbId, resumo);
		// "Pergunta de saúde" e variações iguais ao código, depois de normalizadas, gravam o código (o rótulo e a contagem dependem dele)
		boolean automatica = automaticaDeSaude(resultado);
		MensagemETransferencia r = mensagemETransferencia(canal, conversaId, numeroId, jid, texto,
				automatica ? Transferencias.MOTIVO_PERGUNTA_DE_SAUDE : motivoParaGravar(resultado.motivo(), numeroId),
				automatica || resumo != null ? "sistema" : "ia", conferirTudo, pedidoDbId, gravar);
		marcar(pedidoDbId, r.enviou() ? 1 : 0, r.descarte());
		if (r.transferiu()) {
			log.info("Atendimento: conversa {} transferida para o atendente pela empresa (pedido {})", conversaId, pedidoDbId);
		}
		else {
			log.info("Atendimento: transferência do pedido {} descartada ({})", pedidoDbId, r.descarte());
		}
		// O reprocesso real (a conversa já em humano) não chega aqui como transferência: transferir devolve false antes
		return r.transferiu();
	}
}
