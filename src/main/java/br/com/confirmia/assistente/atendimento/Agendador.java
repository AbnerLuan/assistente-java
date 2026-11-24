package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;
import br.com.confirmia.assistente.base.whatsapp.CanalDoNumero;
import br.com.confirmia.assistente.canal.Canais;
import br.com.confirmia.assistente.base.whatsapp.Envio;
import br.com.confirmia.assistente.base.whatsapp.NumeroDoCanal;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.concorrencia.TravasDeEnvio;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import br.com.confirmia.assistente.base.whatsapp.Jids;

/**
 * O agendador dos pedidos ao provedor da instalação (agendador.py, spec 12b): a cada 2 s, as conversas com {@code responder_em}
 * vencido viram um pedido, cada uma na sua thread virtual (o pedido pode levar até 5 min e o laço não espera).
 *
 * <ul>
 * <li>Uma conversa nunca tem dois pedidos em aberto: o laço não seleciona a conversa com pedido em aberto nem a que já tem tarefa
 * neste processo, e o índice único {@code ux_pedido_em_aberto} garante no banco. No máximo {@code concorrencia} tarefas ao mesmo
 * tempo, somando as conversas.</li>
 * <li>O lock da conversa só é segurado para preparar o pedido e para conferir e enviar: nunca durante a chamada ao provedor nem
 * durante o "digitando". Nenhuma conexão do banco fica presa durante HTTP (cada trecho síncrono do Python é uma transação).</li>
 * <li>Sombra: nada é enviado, o resultado fica no banco. Modos reais: antes de enviar, sob o lock e a trava de envio do destino, confere
 * pelos ids de mensagem que ninguém escreveu depois da mensagem pedida; o envio e a marcação acontecem sob o mesmo lock, então um
 * pedido nunca é enviado duas vezes. A mensagem enviada fica em {@code mensagem_enviada} antes de soltar o lock (garantia 9).</li>
 * <li>O aviso à equipe sai depois de soltar o lock da conversa: nenhuma thread segura dois locks de conversa.</li>
 * <li>O cancelamento do Python ({@code CancelledError}) é a interrupção da thread (D6); o HTTP em curso da nuvem é abortado.</li>
 * </ul>
 *
 * É um {@link SmartLifecycle}: na subida (com {@code assistente.atendimento.tarefas-de-fundo}) recupera o que uma queda interrompeu e
 * sobe os laços (realertas e agendador); no desligamento reproduz o {@code encerrar} do Python.
 */
@Component
@NoPerfilAtendimento
public class Agendador implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(Agendador.class);

	public static final int INTERVALO_S = 2;
	/** Marca no pedido enquanto as mensagens saem: numa queda nesse meio o pedido nunca é refeito. */
	public static final String ENVIANDO = "enviando";
	/** Pedido respondido e não enviado só é refeito na subida se concluiu há até este prazo. */
	public static final int RECUPERAR_ATE_MIN = 10;
	/** endpoint.PRAZO_TOTAL_S // 60 + RECUPERAR_ATE_MIN = 15, constante (não muda com assistente.atendimento.prazo-total). */
	public static final int RECUPERAR_ABERTO_ATE_MIN = (int) (ContratoDaResposta.PRAZO_TOTAL.toMinutes()) + RECUPERAR_ATE_MIN;
	public static final String CHAVE_VIVO = "atendimento_vivo_em";
	public static final int BATIMENTO_S = 30;
	public static final int DIGITANDO_BASE_S = 2;
	public static final int DIGITANDO_CARACTERES_POR_S = 40;
	public static final int DIGITANDO_MAX_S = 8;
	/** Marca da automática com mensagem em curso (transferencia.MARCA_AUTOMATICA). */
	public static final String MARCA_AUTOMATICA = "enviando:";
	/** Recibos do gateway (spec 28) que transferem sem mensagem ao cliente. */
	private static final String NAO_ASSOCIADO = "NAO_ASSOCIADO";
	private static final String FALHA_CADASTRO = "FALHA_CADASTRO";

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final EstadoDaConversa estado;
	private final ConfigDoAtendimento configs;
	private final Modos modos;
	private final HorarioComercial horario;
	private final EscolhaDoProvedor escolha;
	private final ProvedorDoAtendimento provedor;
	private final MontagemDoPedido montagem;
	private final Transferencias transferencias;
	private final Realertas realertas;
	private final EstadoDoAgendador memoria;
	private final ReservasDaHora reservas;
	private final EsperaDoDigitando espera;
	private final RecuperacaoDosComandos recuperacaoDosComandos;
	private final LocksDeConversa locks;
	private final TravasDeEnvio travas;
	private final Canais canais;
	private final RepositorioDeNumeros numeros;
	private final boolean ligado;
	private final Duration esperaNoDesligamento;
	private final br.com.confirmia.assistente.base.tempo.Monotonico monotonico;
	private volatile boolean rodando;
	private volatile Thread laco;
	private volatile Thread lacoDeRealertas;

	Agendador(JdbcClient jdbc, Clock relogio, EstadoDaConversa estado, ConfigDoAtendimento configs, Modos modos,
			HorarioComercial horario, EscolhaDoProvedor escolha, ProvedorDoAtendimento provedor, MontagemDoPedido montagem,
			Transferencias transferencias, Realertas realertas, EstadoDoAgendador memoria, ReservasDaHora reservas,
			EsperaDoDigitando espera, RecuperacaoDosComandos recuperacaoDosComandos, LocksDeConversa locks, TravasDeEnvio travas,
			Canais canais, RepositorioDeNumeros numeros, @Value("${assistente.atendimento.tarefas-de-fundo:true}") boolean ligado,
			@Value("${assistente.atendimento.espera-envio-no-desligamento:15s}") Duration esperaNoDesligamento,
			br.com.confirmia.assistente.base.tempo.Monotonico monotonico) {
		this.monotonico = monotonico;
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.estado = estado;
		this.configs = configs;
		this.modos = modos;
		this.horario = horario;
		this.escolha = escolha;
		this.provedor = provedor;
		this.montagem = montagem;
		this.transferencias = transferencias;
		this.realertas = realertas;
		this.memoria = memoria;
		this.reservas = reservas;
		this.espera = espera;
		this.recuperacaoDosComandos = recuperacaoDosComandos;
		this.locks = locks;
		this.travas = travas;
		this.canais = canais;
		this.numeros = numeros;
		this.ligado = ligado;
		this.esperaNoDesligamento = esperaNoDesligamento;
	}

	private String agora() {
		return Tempo.agora(relogio);
	}

	private static String minutosAntes(String momento, int minutos) {
		return Tempo.mais(momento, Duration.ofMinutes(-minutos));
	}

	/** O ponto de cancelamento: a thread interrompida (desligamento) para aqui, como o {@code await} do Python. */
	private static void conferirCancelamento() {
		if (Thread.currentThread().isInterrupted()) {
			throw new CancellationException("tarefa do agendador cancelada");
		}
	}

	// --- batimento e recuperação ---

	/** Pedido que ficou em aberto: concluído como "interrompido", e a conversa volta a ser agendada (se {@code reagendar}). */
	private void interromper(long pedidoDbId, long conversaId, String momento, boolean reagendar) {
		estado.emTransacao(() -> {
			jdbc.sql("UPDATE atendimento_pedido SET concluido_em = ?, erro = 'interrompido' WHERE id = ? AND concluido_em IS NULL")
					.params(momento, pedidoDbId).update();
			if (reagendar) {
				jdbc.sql("UPDATE atendimento_conversa SET responder_em = ?, atualizado_em = ? WHERE conversa_id = ? "
						+ "AND responder_em IS NULL").params(momento, momento, conversaId).update();
			}
		});
	}

	private boolean ultimaEDoCliente(long conversaId) {
		String papel = jdbc.sql("SELECT papel FROM mensagem WHERE conversa_id = ? ORDER BY id DESC LIMIT 1").param(conversaId)
				.query(String.class).optional().orElse(null);
		return "user".equals(papel);
	}

	/** Grava que o agendador está vivo agora (ou em {@code momento}). */
	public void bater(String momento) {
		String em = momento == null ? agora() : momento;
		jdbc.sql("INSERT INTO meta (chave, valor) VALUES (?, ?) ON CONFLICT(chave) DO UPDATE SET valor = excluded.valor")
				.params(CHAVE_VIVO, em).update();
		memoria.ultimoBatimento(em);
	}

	/** No laço: no primeiro ciclo e depois a cada BATIMENTO_S, no máximo (não escreve a cada 2 s). */
	public void baterSePreciso() {
		String momento = agora();
		String ultimo = memoria.ultimoBatimento();
		if (ultimo == null || momento.compareTo(Tempo.mais(ultimo, Duration.ofSeconds(BATIMENTO_S))) >= 0) {
			bater(momento);
		}
	}

	private String vivoEm() {
		return jdbc.sql("SELECT valor FROM meta WHERE chave = ?").param(CHAVE_VIVO).query(String.class).optional().orElse(null);
	}

	private record Pendente(long id, long conversaId, String concluidoEm, String acao, String motivo, Long ultimaMsgClienteId,
			long numeroId) {
	}

	/**
	 * Pedidos reais respondidos que não chegaram ao envio: "interrompido", e um pedido novo se o cliente ainda espera a IA e a
	 * resposta é recente. Os que caíram no meio do envio viram "interrompido_no_envio" e nunca são refeitos (garantia 7).
	 */
	private int recuperarNaoEnviados(String momento, boolean refazer) {
		int noEnvio = jdbc.sql("UPDATE atendimento_pedido SET descartada_motivo = 'interrompido_no_envio' "
				+ "WHERE modo = 'real' AND descartada_motivo = ?").param(ENVIANDO).update();
		if (noEnvio > 0) {
			log.warn("Atendimento: {} pedido(s) interrompido(s) no meio do envio ao cliente: não serão refeitos", noEnvio);
		}
		String recente = minutosAntes(momento, RECUPERAR_ATE_MIN);
		List<Pendente> pendentes = jdbc.sql("SELECT p.id, p.conversa_id, p.concluido_em, p.acao, p.motivo, p.ultima_msg_cliente_id, "
				+ "c.numero_id FROM atendimento_pedido p JOIN conversa c ON c.id = p.conversa_id WHERE p.modo = 'real' "
				+ "AND p.concluido_em IS NOT NULL AND p.acao IN ('responder', 'transferir') AND p.enviadas = 0 "
				+ "AND p.descartada_motivo IS NULL AND coalesce(p.gateway_status, '') NOT IN (?, ?)")
				.params(NAO_ASSOCIADO, FALHA_CADASTRO)
				.query((rs, i) -> new Pendente(rs.getLong("id"), rs.getLong("conversa_id"), rs.getString("concluido_em"),
						rs.getString("acao"), rs.getString("motivo"), longOuNulo(rs, "ultima_msg_cliente_id"), rs.getLong("numero_id")))
				.list();
		for (Pendente p : pendentes) {
			boolean refeito = estado.emTransacao(() -> {
				jdbc.sql("UPDATE atendimento_pedido SET descartada_motivo = 'interrompido' WHERE id = ?").param(p.id()).update();
				EstadoDaConversa.LinhaDeEstado atual = estado.linha(p.conversaId());
				if (refazer && p.concluidoEm().compareTo(recente) >= 0 && atual != null && "ia".equals(atual.estado())
						&& ultimaEDoCliente(p.conversaId())) {
					jdbc.sql("UPDATE atendimento_conversa SET responder_em = ?, atualizado_em = ? WHERE conversa_id = ? "
							+ "AND responder_em IS NULL").params(momento, momento, p.conversaId()).update();
					return true;
				}
				return false;
			});
			// A empresa decidiu transferir e o pedido não será refeito: a decisão vale, sem mensagem ao cliente, e a equipe é
			// avisada. Só se nada mudou desde o pedido (as conferências do envio, só leitura)
			if (!refeito && "transferir".equals(p.acao)
					&& motivoDoDescarte(p.conversaId(), p.numeroId(), p.ultimaMsgClienteId(), 0) == null
					&& estado.transferir(p.conversaId(), p.motivo(), "ia")) {
				memoria.aviso(p.conversaId());
			}
		}
		return pendentes.size() + noEnvio;
	}

	private static Long longOuNulo(java.sql.ResultSet rs, String coluna) throws java.sql.SQLException {
		long v = rs.getLong(coluna);
		return rs.wasNull() ? null : v;
	}

	/**
	 * Na subida, antes de marcar os envios interrompidos: a transferência cuja mensagem ao cliente estava saindo quando o processo
	 * caiu (pedida pela empresa, com a marca "enviando", ou automática, com a MARCA_AUTOMATICA) é aplicada agora, sem reenviar nada.
	 * Só a partir de "ia". Devolve as conversas transferidas, para o aviso à equipe.
	 */
	private List<Long> recuperarTransferencias() {
		var transferidas = new ArrayList<Long>();
		record Marcado(long conversaId, String motivo) {
		}
		for (Marcado p : jdbc.sql("SELECT conversa_id, motivo FROM atendimento_pedido WHERE modo = 'real' AND acao = 'transferir' "
				+ "AND descartada_motivo = ?").param(ENVIANDO)
				.query((rs, i) -> new Marcado(rs.getLong("conversa_id"), rs.getString("motivo"))).list()) {
			if (estado.transferir(p.conversaId(), p.motivo(), "ia")) {
				transferidas.add(p.conversaId());
			}
		}
		for (Marcado a : jdbc.sql("SELECT conversa_id, motivo_transferencia FROM atendimento_conversa WHERE motivo_transferencia LIKE ?")
				.param(MARCA_AUTOMATICA + "%")
				.query((rs, i) -> new Marcado(rs.getLong("conversa_id"), rs.getString("motivo_transferencia"))).list()) {
			String motivo = a.motivo().substring(MARCA_AUTOMATICA.length());
			if (estado.transferir(a.conversaId(), motivo, "sistema")) {
				transferidas.add(a.conversaId());
			}
			else {
				desmarcarAutomatica(a.conversaId(), a.motivo(), null);
			}
		}
		if (!transferidas.isEmpty()) {
			log.warn("Atendimento: {} transferência(s) interrompida(s) no envio da mensagem ao cliente: aplicadas na subida, sem reenviar",
					transferidas.size());
		}
		return transferidas;
	}

	private void desmarcarAutomatica(long conversaId, String marca, String anterior) {
		jdbc.sql("UPDATE atendimento_conversa SET motivo_transferencia = ? WHERE conversa_id = ? AND motivo_transferencia = ?")
				.params(anterior, conversaId, marca).update();
	}

	/** Avisa a equipe das transferências aplicadas pela recuperação (uma vez cada). Devolve quantas avisou. */
	public int avisarRecuperadas() {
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
		record Agendada(long conversaId, long numeroId, String responderEm) {
		}
		String vencidoDemais = minutosAntes(momento, RECUPERAR_ATE_MIN);
		List<Agendada> agendadas = jdbc.sql("SELECT a.conversa_id, c.numero_id, a.responder_em FROM atendimento_conversa a "
				+ "JOIN conversa c ON c.id = a.conversa_id WHERE a.responder_em IS NOT NULL")
				.query((rs, i) -> new Agendada(rs.getLong("conversa_id"), rs.getLong("numero_id"), rs.getString("responder_em"))).list();
		int descartadas = 0;
		for (Agendada a : agendadas) {
			if (!todos && a.responderEm().compareTo(vencidoDemais) >= 0) {
				continue;
			}
			if (!modos.real(configs.config(a.numeroId()).modo())) {
				continue;
			}
			jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL, atualizado_em = ? WHERE conversa_id = ?")
					.params(momento, a.conversaId()).update();
			descartadas++;
			if (!todos) {
				log.info("Atendimento: conversa {} com pedido agendado vencido há mais de {} min (bot fora do ar): não pede (a próxima "
						+ "mensagem do cliente agenda)", a.conversaId(), RECUPERAR_ATE_MIN);
			}
		}
		return descartadas;
	}

	/** Na subida, antes do primeiro ciclo. Devolve quantos pedidos estavam em aberto ou respondidos sem envio. */
	public int recuperarInterrompidos() {
		record Aberto(long id, long conversaId, String modo, String iniciadoEm) {
		}
		List<Aberto> abertos = jdbc.sql("SELECT id, conversa_id, modo, iniciado_em FROM atendimento_pedido WHERE concluido_em IS NULL")
				.query((rs, i) -> new Aberto(rs.getLong("id"), rs.getLong("conversa_id"), rs.getString("modo"), rs.getString("iniciado_em")))
				.list();
		String momento = agora();
		// Queda longa (fora do ar há mais de RECUPERAR_ATE_MIN pelo batimento, ou sem batimento): nos modos reais nada do que estava
		// agendado ou em curso é refeito. O sombra não envia nada: sem mudança
		String vivoEm = vivoEm();
		boolean quedaLonga = vivoEm == null || vivoEm.compareTo(minutosAntes(momento, RECUPERAR_ATE_MIN)) < 0;
		String abertoRecente = minutosAntes(momento, RECUPERAR_ABERTO_ATE_MIN);
		int naoRefeitos = 0;
		memoria.avisosDaSubida(recuperarTransferencias());
		for (Aberto p : abertos) {
			boolean reagendar = !"real".equals(p.modo()) || (!quedaLonga && p.iniciadoEm().compareTo(abertoRecente) >= 0);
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
		// Depois da recuperação: uma subida que cai logo em seguida mede a queda a partir daqui
		bater(momento);
		if (!abertos.isEmpty() || naoEnviados > 0) {
			log.warn("Atendimento: {} pedido(s) ao endpoint interrompido(s) na última execução ({} já respondido(s), sem envio); serão "
					+ "refeitos se o cliente ainda espera", abertos.size() + naoEnviados, naoEnviados);
		}
		return abertos.size() + naoEnviados;
	}

	// --- passo 1 ---

	private record Preparado(long pedidoDbId, java.util.Map<String, Object> requisicao) {
	}

	private Preparado abrirPedido(long conversaId, long numeroId, ConfigDoAtendimento.Config cfg, String modo, long ultima,
			String momento) {
		String pedidoId = UUID.randomUUID().toString();
		MontagemDoPedido.Montado montado = montagem.montar(conversaId, cfg, pedidoId, modo, ultima);
		long id = estado.emTransacao(() -> {
			jdbc.sql("UPDATE atendimento_conversa SET geracao_iniciada_em = ?, atualizado_em = ? WHERE conversa_id = ?")
					.params(momento, momento, conversaId).update();
			// O provedor que vai responder fica no pedido, e o transporte (spec 28)
			return jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, novas_a_partir_de_id, "
					+ "iniciado_em, provedor, transporte) VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id")
					.params(pedidoId, conversaId, modo, ultima, montado.novasId(), momento,
							escolha.nuvemAtiva() ? EscolhaDoProvedor.NUVEM : EscolhaDoProvedor.EMPRESA, provedor.transporte())
					.query(Long.class).single();
		});
		return new Preparado(id, montado.pedido());
	}

	private boolean semTelefone(long conversaId, String jid) {
		if (Jids.telefoneDoJid(jid) != null) {
			return false;
		}
		log.warn("Atendimento: conversa {} sem telefone no jid: nenhum pedido ao endpoint", conversaId);
		return true;
	}

	private Preparado prepararSombra(long conversaId, String jid, long numeroId, EstadoDaConversa.LinhaDeEstado atual,
			ConfigDoAtendimento.Config cfg, String momento) {
		if ("silenciada".equals(atual.estado())) {
			return null;
		}
		Long ultima = montagem.ultimaDoCliente(conversaId);
		if (ultima == null) {
			return null;
		}
		// Já pedido para esta mesma mensagem (inclusive se falhou): não repete o lote. O interrompido não conta
		boolean jaPedido = jdbc.sql("SELECT 1 FROM atendimento_pedido WHERE conversa_id = ? AND modo = 'sombra' "
				+ "AND ultima_msg_cliente_id = ? AND concluido_em IS NOT NULL AND coalesce(erro, '') != 'interrompido'")
				.params(conversaId, ultima).query(Integer.class).optional().isPresent();
		if (jaPedido || semTelefone(conversaId, jid)) {
			return null;
		}
		if (provedor.limiteAtingido(conversaId)) {
			log.info("Atendimento: conversa {} atingiu o limite de custo do dia: pedido sombra pulado", conversaId);
			return null;
		}
		return abrirPedido(conversaId, numeroId, cfg, "sombra", ultima, momento);
	}

	/** As mensagens da IA da última hora já gravadas e as reservadas por envios em curso. */
	private int respostasNaHora(long numeroId) {
		return estado.respostasNaUltimaHora(numeroId) + reservas.reservadas(numeroId);
	}

	/** Número desativado (o webhook ignora tudo dele) ou desconectado: a IA não responde às cegas por ele. */
	private static boolean numeroParado(Numero numero) {
		return numero == null || !numero.ativo() || "desconectado".equals(numero.status());
	}

	/** Preparado, Automatica ou null. */
	private Object prepararReal(long conversaId, String jid, long numeroId, EstadoDaConversa.LinhaDeEstado atual,
			ConfigDoAtendimento.Config cfg, String momento) {
		if (!"ia".equals(atual.estado())) {
			return null;
		}
		if (numeroParado(numeros.achar(numeroId).orElse(null))) {
			log.info("Atendimento: número {} desativado ou desconectado: nenhum pedido para a conversa {}", numeroId, conversaId);
			return null;
		}
		if ("so_fora_do_horario".equals(cfg.modo()) && horario.dentroAgora(cfg)) {
			return null;
		}
		// O atendente ou a IA já falaram depois do cliente: não há o que responder
		if (!ultimaEDoCliente(conversaId)) {
			return null;
		}
		if (respostasNaHora(numeroId) >= cfg.maxRespostasHora()) {
			log.warn("Atendimento: número {} atingiu {} respostas da IA na última hora: a conversa {} passa para o atendente", numeroId,
					cfg.maxRespostasHora(), conversaId);
			if (estado.pararPorLimite(conversaId)) {
				return new Automatica("limite_hora", null, true);
			}
			return null;
		}
		Long ultima = montagem.ultimaDoCliente(conversaId);
		// A IA já respondeu demais sem um atendente: transfere em vez de pedir de novo
		if (transferencias.turnosDaIa(conversaId) >= cfg.maxTurnosIa()) {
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
		return abrirPedido(conversaId, numeroId, cfg, "real", ultima, momento);
	}

	/**
	 * Passo 1, sob o lock da conversa: relê a config e o estado, zera responder_em e, se há o que pedir, abre o pedido e monta o
	 * request. null = nada a pedir; Automatica = transferir em vez de pedir (spec 07).
	 */
	private Object preparar(long conversaId) {
		return estado.emTransacao(() -> {
			record Conversa(long numeroId, String jid) {
			}
			Conversa conversa = jdbc.sql("SELECT numero_id, jid FROM conversa WHERE id = ?").param(conversaId)
					.query((rs, i) -> new Conversa(rs.getLong("numero_id"), rs.getString("jid"))).optional().orElse(null);
			EstadoDaConversa.LinhaDeEstado atual = estado.linha(conversaId);
			if (conversa == null || atual == null) {
				return null;
			}
			String momento = agora();
			jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL, atualizado_em = ? WHERE conversa_id = ?")
					.params(momento, conversaId).update();
			ConfigDoAtendimento.Config cfg = configs.config(conversa.numeroId());
			if (!"sombra".equals(cfg.modo()) && !modos.real(cfg.modo())) {
				log.info("Atendimento: pedido da conversa {} descartado (modo {})", conversaId, cfg.modo());
				return null;
			}
			if (!escolha.configurado()) {
				escolha.avisarSemProvedor(conversa.numeroId());
				return null;
			}
			if ("sombra".equals(cfg.modo())) {
				return prepararSombra(conversaId, conversa.jid(), conversa.numeroId(), atual, cfg, momento);
			}
			return prepararReal(conversaId, conversa.jid(), conversa.numeroId(), atual, cfg, momento);
		});
	}

	/** false se o pedido não está mais em aberto (a conversa foi apagada). */
	private boolean gravar(long pedidoDbId, Resultado r) {
		String mensagens = r.mensagens() != null ? JsonDoPythonLido.dumps(new ArrayList<Object>(r.mensagens()), false) : null;
		int linhas = jdbc.sql("UPDATE atendimento_pedido SET concluido_em = ?, duracao_ms = ?, http_status = ?, acao = ?, "
				+ "mensagens_json = ?, motivo = ?, mensagem_cliente = ?, erro = ?, gateway_mensagem_id = ?, gateway_status = ?, "
				+ "aceito_em = ?, retorno_em = ? WHERE id = ? AND concluido_em IS NULL")
				.params(agora(), r.duracaoMs(), r.httpStatus(), r.acao(), mensagens, r.motivo(), r.mensagemCliente(), r.erro(),
						r.gatewayMensagemId(), r.gatewayStatus(), r.aceitoEm(), r.retornoEm(), pedidoDbId)
				.update();
		if (linhas == 0) {
			log.warn("Atendimento: pedido {} não está mais em aberto (conversa apagada?): resultado descartado", pedidoDbId);
			return false;
		}
		return true;
	}

	// --- envio (modos reais) ---

	/**
	 * Conferido sob o lock antes de cada mensagem: o painel, o comando e o bloqueio mudam o estado e o modo sem o lock da conversa,
	 * então uma mudança feita enquanto uma mensagem saía vale a partir da seguinte.
	 */
	private String motivoDoEstado(long conversaId, long numeroId) {
		EstadoDaConversa.LinhaDeEstado atual = estado.linha(conversaId);
		if (atual == null || !"ia".equals(atual.estado())) {
			return "estado_mudou";
		}
		if (!modos.real(configs.config(numeroId).modo())) {
			return "modo_mudou";
		}
		if (numeroParado(numeros.achar(numeroId).orElse(null))) {
			return "numero_inativo";
		}
		return null;
	}

	/**
	 * Passo 7, sob o lock: o que mudou desde o pedido, pelos ids de mensagem (o agora tem resolução de segundos e não desempata). null =
	 * pode enviar. A mensagem do atendente também muda o estado: por isso é conferida antes. Com {@code aEnviar} > 0 (responder), o
	 * limite por hora é conferido de novo com as mensagens do pedido.
	 */
	private String motivoDoDescarte(long conversaId, long numeroId, Long ultimaMsgClienteId, int aEnviar) {
		long depoisDe = ultimaMsgClienteId == null ? 0 : ultimaMsgClienteId;
		if (jdbc.sql("SELECT 1 FROM mensagem WHERE conversa_id = ? AND papel = 'atendente' AND id > ? LIMIT 1")
				.params(conversaId, depoisDe).query(Integer.class).optional().isPresent()) {
			return "humano_assumiu";
		}
		if (jdbc.sql("SELECT 1 FROM mensagem WHERE conversa_id = ? AND papel = 'user' AND id > ? LIMIT 1")
				.params(conversaId, depoisDe).query(Integer.class).optional().isPresent()) {
			return "cliente_mandou_mais";
		}
		String motivo = motivoDoEstado(conversaId, numeroId);
		if (motivo != null) {
			return motivo;
		}
		if (aEnviar > 0 && respostasNaHora(numeroId) + aEnviar > configs.config(numeroId).maxRespostasHora()) {
			return "limite_hora";
		}
		return null;
	}

	private void marcar(long pedidoDbId, int enviadas, String descartadaMotivo) {
		jdbc.sql("UPDATE atendimento_pedido SET enviadas = ?, descartada_motivo = ? WHERE id = ?")
				.params(enviadas, descartadaMotivo, pedidoDbId).update();
	}

	/**
	 * Envia e grava como mensagem da IA exatamente o texto que veio do provedor. null = enviada; senão o motivo do descarte (de
	 * {@code conferir}) ou "erro_envio". Sob o lock da conversa; a trava de envio do destino deixa o envio visível a outro número do bot
	 * até o registro em mensagem_enviada. Ela pode esperar outro número enviando ao mesmo cliente: por isso a conferência roda depois
	 * de obtê-la, sem nenhuma espera até o enviarTexto.
	 */
	private String enviarUma(CanalDoNumero canal, long conversaId, long numeroId, String jid, String texto, Supplier<String> conferir,
			Long pedidoDbId, ReservasDaHora.Reserva reserva) {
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
			jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, autor_jid, autor_nome, conteudo, criado_em, wa_msg_id, pedido_id) "
					+ "VALUES (?, (SELECT jid FROM conversa WHERE id = ?), 'assistant', NULL, NULL, ?, ?, ?, ?)")
					.params(conversaId, conversaId, texto, momento, envio.waMsgId() == null || envio.waMsgId().isEmpty() ? null : envio.waMsgId(),
							pedidoDbId)
					.update();
			jdbc.sql("UPDATE atendimento_conversa SET ultima_ia_em = ?, atualizado_em = ? WHERE conversa_id = ?")
					.params(momento, momento, conversaId).update();
			jdbc.sql("UPDATE conversa SET ultima_mensagem_em = ? WHERE id = ?").params(momento, conversaId).update();
			if (reserva != null) {
				reserva.soltar(1); // já está em `mensagem`: a contagem gravada a inclui (agendador.py:525-529)
			}
		});
		// Só depois de gravada: sendText confirmado => a mensagem 'assistant' fica (garantia 9; no Python não há await entre os dois)
		conferirCancelamento();
		return null;
	}

	/**
	 * Antes do "digitando", só leitura: se o atendente ou o cliente já escreveram durante a espera do provedor (ou o estado mudou), o
	 * cliente não vê "digitando…" para nada. A conferência sob o lock continua valendo.
	 */
	private boolean jaDescartada(long pedidoDbId, long conversaId, long numeroId, int aEnviar) {
		return estado.emTransacao(() -> {
			var linha = jdbc.sql("SELECT ultima_msg_cliente_id FROM atendimento_pedido WHERE id = ?").param(pedidoDbId)
					.query((rs, i) -> new Object[]{longOuNulo(rs, "ultima_msg_cliente_id")}).optional().orElse(null);
			return linha == null || motivoDoDescarte(conversaId, numeroId, (Long) linha[0], aEnviar) != null;
		});
	}

	private CanalDoNumero canalDo(Numero n) {
		return canais.doNumero(new NumeroDoCanal(n.id(), n.instancia(), n.telefone(), n.botLid(), n.ativo(), n.status()));
	}

	/** Passos 5 a 7 dos modos reais. True se a conversa foi transferida (a equipe é avisada depois, fora do lock). */
	private boolean entregar(long pedidoDbId, Resultado resultado, long conversaId, long numeroId, String jid) {
		Numero numero = numeros.achar(numeroId).orElse(null);
		if (numero == null) {
			return false;
		}
		if (resultado.silenciosa()) {
			return transferirSilenciosa(pedidoDbId, resultado, conversaId, numeroId, jid);
		}
		CanalDoNumero canal = canalDo(numero);
		if ("responder".equals(resultado.acao()) && !jaDescartada(pedidoDbId, conversaId, numeroId, resultado.mensagens().size())) {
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
			Long[] ultimaDoPedido = estado.emTransacao(() -> jdbc.sql("SELECT ultima_msg_cliente_id FROM atendimento_pedido WHERE id = ?")
					.param(pedidoDbId).query((rs, i) -> new Long[]{longOuNulo(rs, "ultima_msg_cliente_id")}).optional().orElse(null));
			if (ultimaDoPedido == null) {
				return false; // a conversa foi apagada
			}
			Long ultima = ultimaDoPedido[0];
			int aEnviar = "responder".equals(resultado.acao()) ? resultado.mensagens().size() : 0;
			String motivo = estado.emTransacao(() -> motivoDoDescarte(conversaId, numeroId, ultima, aEnviar));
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
						String descarte = motivoDoDescarte(conversaId, numeroId, ultima, aEnviar);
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
				return enviarTransferencia(pedidoDbId, resultado, canal, conversaId, numeroId, jid, conferirTudo);
			}
			finally {
				reserva.soltar(null);
				memoria.parouDeEnviar(tarefa);
			}
		});
	}

	/**
	 * Recibo NAO_ASSOCIADO ou FALHA_CADASTRO do gateway (spec 28): sob o lock, com as conferências do envio, a conversa vai para o
	 * colaborador sem nenhuma mensagem ao cliente (motivo do sistema). True se transferiu.
	 */
	private boolean transferirSilenciosa(long pedidoDbId, Resultado resultado, long conversaId, long numeroId, String jid) {
		boolean transferiu = locks.comLock(numeroId, jid, () -> {
			Long[] ultimaDoPedido = jdbc.sql("SELECT ultima_msg_cliente_id FROM atendimento_pedido WHERE id = ?").param(pedidoDbId)
					.query((rs, i) -> new Long[]{longOuNulo(rs, "ultima_msg_cliente_id")}).optional().orElse(null);
			if (ultimaDoPedido == null) {
				return false;
			}
			String motivo = estado.emTransacao(() -> motivoDoDescarte(conversaId, numeroId, ultimaDoPedido[0], 0));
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
			Supplier<String> conferir = jaEnviadas > 0 ? () -> estado.emTransacao(() -> motivoDoEstado(conversaId, numeroId))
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

	private record MensagemETransferencia(boolean transferiu, boolean enviou, String descarte) {
	}

	/**
	 * Comum à transferência pedida pela empresa e às automáticas com mensagem, sob o lock: a mensagem ao cliente (com as conferências de
	 * {@code conferir}, dentro da trava de envio) e, mesmo se o envio falhar, a transferência (o atendente precisa assumir de qualquer
	 * jeito). Descartada na conferência, nada é enviado nem transferido.
	 */
	private MensagemETransferencia mensagemETransferencia(CanalDoNumero canal, long conversaId, long numeroId, String jid, String texto,
			String motivo, String origem, Supplier<String> conferir, Long pedidoDbId) {
		String descarte = enviarUma(canal, conversaId, numeroId, jid, texto, conferir, pedidoDbId, null);
		if (descarte != null && !"erro_envio".equals(descarte)) {
			return new MensagemETransferencia(false, false, descarte);
		}
		boolean enviou = descarte == null;
		if (!estado.transferir(conversaId, motivo, origem)) {
			// O estado mudou enquanto a mensagem saía (bloqueio, painel): ele vale, nada por cima
			return new MensagemETransferencia(false, enviou, "estado_mudou");
		}
		return new MensagemETransferencia(true, enviou, descarte);
	}

	/** A transferência pedida pela empresa. O motivo é interno: nunca vai ao cliente. */
	private boolean enviarTransferencia(long pedidoDbId, Resultado resultado, CanalDoNumero canal, long conversaId, long numeroId,
			String jid, Supplier<String> conferirTudo) {
		String texto = resultado.mensagemCliente() != null && !resultado.mensagemCliente().isEmpty() ? resultado.mensagemCliente()
				: configs.config(numeroId).mensagemTransferencia();
		MensagemETransferencia r = mensagemETransferencia(canal, conversaId, numeroId, jid, texto, resultado.motivo(), "ia",
				conferirTudo, pedidoDbId);
		marcar(pedidoDbId, r.enviou() ? 1 : 0, r.descarte());
		if (r.transferiu()) {
			log.info("Atendimento: conversa {} transferida para o atendente pela empresa (pedido {})", conversaId, pedidoDbId);
		}
		else {
			log.info("Atendimento: transferência do pedido {} descartada ({})", pedidoDbId, r.descarte());
		}
		return r.transferiu();
	}

	// --- automáticas ---

	/**
	 * Automáticas com mensagem ao cliente (erro_ia, muitos_turnos, limite_custo), sob o lock: as mesmas conferências do envio da spec
	 * 06 e a mensagem de transferência configurada. Sem pedido para marcar: nada refaz uma automática na subida. True se transferiu.
	 */
	private boolean transferirAutomatica(long conversaId, long numeroId, String jid, String motivo, Long ultimaMsgClienteId) {
		Numero numero = numeros.achar(numeroId).orElse(null);
		if (numero == null) {
			return false;
		}
		Supplier<String> conferir = () -> estado.emTransacao(() -> motivoDoDescarte(conversaId, numeroId, ultimaMsgClienteId, 0));
		String descarte = conferir.get();
		if (descarte != null) {
			log.info("Atendimento: transferência automática ({}) da conversa {} descartada ({})", motivo, conversaId, descarte);
			return false;
		}
		// Antes do POST: numa queda daqui em diante, a subida aplica a transferência (sem reenviar)
		String anterior = estado.linha(conversaId).motivoTransferencia();
		String marca = MARCA_AUTOMATICA + motivo;
		jdbc.sql("UPDATE atendimento_conversa SET motivo_transferencia = ? WHERE conversa_id = ?").params(marca, conversaId).update();
		Thread tarefa = Thread.currentThread();
		memoria.comecouEnviar(tarefa);
		boolean transferiu = false;
		boolean cancelada = false;
		MensagemETransferencia r = null;
		try {
			r = mensagemETransferencia(canalDo(numero), conversaId, numeroId, jid, configs.config(numeroId).mensagemTransferencia(), motivo,
					"sistema", conferir, null);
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
	private boolean aplicarAutomatica(Automatica automatica, long conversaId, long numeroId, String jid) {
		if (automatica.transferida()) {
			return true;
		}
		return transferirAutomatica(conversaId, numeroId, jid, automatica.motivo(), automatica.ultimaMsgClienteId());
	}

	/** Logo depois de gravar uma falha de um pedido real: com duas seguidas, transfere (erro_ia). */
	private boolean depoisDaFalha(long pedidoDbId, long conversaId, long numeroId, String jid) {
		if (!transferencias.falhasSeguidas(conversaId)) {
			return false;
		}
		return locks.comLock(numeroId, jid, () -> {
			Long[] ultima = jdbc.sql("SELECT ultima_msg_cliente_id FROM atendimento_pedido WHERE id = ?").param(pedidoDbId)
					.query((rs, i) -> new Long[]{longOuNulo(rs, "ultima_msg_cliente_id")}).optional().orElse(null);
			if (ultima == null) {
				return false; // a conversa foi apagada
			}
			log.warn("Atendimento: duas falhas seguidas do endpoint da empresa na conversa {}: passa para o atendente", conversaId);
			return transferirAutomatica(conversaId, numeroId, jid, "erro_ia", ultima[0]);
		});
	}

	// --- uma conversa ---

	private record Passo1(Object preparado, boolean transferida) {
	}

	/**
	 * Uma conversa: prepara sob o lock, chama o provedor fora dele e grava o resultado; nos modos reais, envia (sob o lock de novo). O
	 * pedido nunca fica em aberto depois que a tarefa termina. Se a conversa foi transferida, a equipe é avisada no fim, já sem nenhum
	 * lock de conversa. Chamado na thread da tarefa (os testes o chamam direto).
	 */
	public void processar(long conversaId, long numeroId, String jid) {
		Long aberto = null;
		try {
			Passo1 passo = locks.comLock(numeroId, jid, () -> {
				Object preparado = preparar(conversaId);
				boolean transferida = preparado instanceof Automatica a && aplicarAutomatica(a, conversaId, numeroId, jid);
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
			Resultado resultado = provedor.chamar(preparado.requisicao(), conversaId, configs.config(numeroId));
			conferirCancelamento();
			boolean gravado = gravar(aberto, resultado);
			long pedidoDbId = aberto;
			aberto = null;
			boolean transferida = false;
			if (gravado && "real".equals(preparado.requisicao().get("modo"))) {
				// Falha e nao_responder: nada é enviado (o motivo, ou o erro, fica no pedido)
				if ("responder".equals(resultado.acao()) || "transferir".equals(resultado.acao())) {
					transferida = entregar(pedidoDbId, resultado, conversaId, numeroId, jid);
				}
				else if (resultado.erro() != null) {
					transferida = depoisDaFalha(pedidoDbId, conversaId, numeroId, jid);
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
					interromper(aberto, conversaId, agora(), true);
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
					gravar(aberto, Resultado.comErro("interno"));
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

	/** len(_em_processo). */
	public int ocupadas() {
		return memoria.ocupadas();
	}

	/** Cria as threads virtuais das conversas vencidas, até as vagas livres, e devolve as criadas. */
	public List<Thread> ciclo() {
		int livres = provedor.concorrencia() - memoria.ocupadas();
		if (livres <= 0) {
			return List.of();
		}
		record Vencida(long conversaId, long numeroId, String jid) {
		}
		List<Vencida> linhas = jdbc.sql("SELECT a.conversa_id, c.numero_id, c.jid FROM atendimento_conversa a "
				+ "JOIN conversa c ON c.id = a.conversa_id WHERE a.responder_em IS NOT NULL AND a.responder_em <= ? AND NOT EXISTS "
				+ "(SELECT 1 FROM atendimento_pedido p WHERE p.conversa_id = a.conversa_id AND p.concluido_em IS NULL) "
				+ "ORDER BY a.responder_em, a.conversa_id LIMIT ?")
				.params(agora(), livres + memoria.ocupadas())
				.query((rs, i) -> new Vencida(rs.getLong("conversa_id"), rs.getLong("numero_id"), rs.getString("jid"))).list();
		var criadas = new ArrayList<Thread>();
		for (Vencida linha : linhas) {
			if (criadas.size() >= livres) {
				break;
			}
			if (!memoria.ocupar(linha.conversaId())) {
				continue;
			}
			Thread tarefa = Thread.ofVirtual().name("agendador-" + linha.conversaId()).unstarted(() -> {
				try {
					processar(linha.conversaId(), linha.numeroId(), linha.jid());
				}
				catch (CancellationException cancelada) {
					// o desligamento: o pedido já foi marcado
				}
				catch (Throwable erro) {
					log.error("Atendimento: falha na tarefa da conversa {}", linha.conversaId(), erro);
				}
				finally {
					memoria.terminou(Thread.currentThread(), linha.conversaId());
				}
			});
			memoria.registrarTarefa(tarefa);
			tarefa.start();
			criadas.add(tarefa);
		}
		return criadas;
	}

	// --- ciclo de vida ---

	@Override
	public synchronized void start() {
		if (!ligado || rodando) {
			return;
		}
		rodando = true;
		// A recuperação roda antes de qualquer ciclo (e antes do contexto ficar pronto): cada passo com falha só vai para o log
		try {
			recuperarInterrompidos();
		}
		catch (RuntimeException erro) {
			log.error("Atendimento: falha ao recuperar os pedidos interrompidos", erro);
		}
		try {
			// Spec 27: os comandos dos colaboradores em aberto (nunca reenviados ao gateway)
			recuperacaoDosComandos.recuperar();
		}
		catch (RuntimeException erro) {
			log.error("Atendimento: falha ao recuperar os comandos interrompidos", erro);
		}
		laco = Thread.ofVirtual().name("laco-do-agendador").start(this::rodar);
	}

	private void rodar() {
		try {
			avisarRecuperadas();
		}
		catch (RuntimeException erro) {
			log.error("Atendimento: falha ao avisar a equipe das transferências recuperadas", erro);
		}
		// Os realertas (a cada 60 s) num laço à parte: um aviso lento não segura os pedidos
		lacoDeRealertas = Thread.ofVirtual().name("laco-de-realertas").start(this::rodarRealertas);
		while (rodando) {
			try {
				baterSePreciso();
			}
			catch (RuntimeException erro) {
				log.error("Atendimento: falha ao gravar o batimento do agendador", erro);
			}
			try {
				ciclo();
			}
			catch (RuntimeException erro) {
				log.error("Atendimento: falha no ciclo do agendador", erro);
			}
			if (!dormir(Duration.ofSeconds(INTERVALO_S))) {
				return;
			}
		}
	}

	private void rodarRealertas() {
		while (rodando) {
			try {
				realertas.realertar();
			}
			catch (RuntimeException erro) {
				log.error("Atendimento: falha no laço de realertas", erro);
			}
			if (!dormir(Duration.ofSeconds(Realertas.INTERVALO_S))) {
				return;
			}
		}
	}

	/** False se o desligamento interrompeu a espera. */
	private boolean dormir(Duration tempo) {
		try {
			Thread.sleep(tempo);
			return rodando;
		}
		catch (InterruptedException interrompido) {
			return false;
		}
	}

	/**
	 * O desligamento (agendador.encerrar): os pedidos em curso viram "interrompido" e a conversa volta a ser agendada. A tarefa que já
	 * está enviando ao cliente tem até a espera configurada (o prazo do sendText) para terminar; cancelada no meio, o pedido não é
	 * refeito. O batimento é gravado no fim.
	 */
	public void encerrar() {
		List<Thread> tarefas = memoria.tarefas();
		var enviando = new ArrayList<Thread>();
		for (Thread t : tarefas) {
			if (memoria.enviando(t)) {
				enviando.add(t);
			}
			else {
				t.interrupt();
			}
		}
		try {
			if (!enviando.isEmpty()) {
				long limite = monotonico.nanos() + esperaNoDesligamento.toNanos();
				for (Thread t : enviando) {
					long resto = limite - monotonico.nanos();
					if (resto > 0) {
						t.join(Duration.ofNanos(resto));
					}
				}
				for (Thread t : enviando) {
					if (t.isAlive()) {
						log.warn("Atendimento: envio ao cliente ainda em curso no desligamento: cancelado (não será refeito)");
						t.interrupt();
					}
				}
			}
			for (Thread t : tarefas) {
				t.join(Duration.ofSeconds(30));
			}
		}
		catch (InterruptedException interrompido) {
			// O próprio desligamento cancelado: as tarefas seguem e o batimento não é gravado (como o CancelledError do Python)
			Thread.currentThread().interrupt();
			return;
		}
		// Desligamento limpo: vivo até aqui (a próxima subida mede a queda a partir deste momento)
		try {
			bater(null);
		}
		catch (RuntimeException erro) {
			log.error("Atendimento: falha ao gravar o batimento no desligamento", erro);
		}
	}

	@Override
	public void stop(Runnable callback) {
		pararLacos();
		Thread.ofPlatform().name("desligamento-do-agendador").start(() -> {
			try {
				stop();
			}
			finally {
				callback.run();
			}
		});
	}

	private void pararLacos() {
		rodando = false;
		for (Thread t : new Thread[]{laco, lacoDeRealertas}) {
			if (t != null) {
				t.interrupt();
			}
		}
	}

	@Override
	public synchronized void stop() {
		pararLacos();
		for (Thread t : new Thread[]{laco, lacoDeRealertas}) {
			try {
				if (t != null) {
					t.join(Duration.ofSeconds(5));
				}
			}
			catch (InterruptedException interrompido) {
				Thread.currentThread().interrupt();
			}
		}
		laco = null;
		lacoDeRealertas = null;
		encerrar();
	}

	@Override
	public boolean isRunning() {
		return rodando;
	}

	@Override
	public int getPhase() {
		// Menor que a do servidor web (MAX-2048): a recuperação do start() termina antes da primeira requisição, como no Python
		// (main.py:149, agendador.py:834-838). No desligamento, o web server (e os outros laços) param antes; o stop(Runnable) segue
		// em paralelo e o contexto espera o callback.
		return Integer.MAX_VALUE - 2100;
	}
}
