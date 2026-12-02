package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.NoSuchElementException;
import java.util.function.LongConsumer;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.agentes.EscritaDoHistorico;
import br.com.confirmia.assistente.agentes.SystemPromptDoAgente;
import br.com.confirmia.assistente.historico.ExibicaoDeMensagem;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.whatsapp.Entrada;

/**
 * Estado das conversas de atendimento (estado.py): a máquina {@code ia | humano | silenciada}, os eventos, o registro da fala do
 * cliente e do atendente, a volta à IA por tempo e o agendamento do pedido (responder_em).
 *
 * <p>
 * Atomicidade (D6): o Python é de uma thread só e cada trecho sem {@code await} é atômico, inclusive as mudanças de estado do
 * painel e dos comandos, que não seguem o lock da conversa. Aqui cada função de estado vira uma transação na conexão única do
 * pool (spec 03): as leituras de antes do {@code with db.transacao()} ficam dentro dela. Toda consulta filtra por
 * {@code conversa_id} ou {@code numero_id}.
 */
@Component
@NoPerfilAtendimento
public class EstadoDaConversa {

	private static final Logger log = LoggerFactory.getLogger(EstadoDaConversa.class);

	public static final String NOME = "atendimento";
	public static final List<String> ESTADOS = List.of("ia", "humano", "silenciada");
	static final String NAO_TRANSCRITO = "(não transcrito)";
	/** A mensagem do atendente vira a resposta de comparação do pedido sombra iniciado até este prazo antes. */
	static final int LIGACAO_ATENDENTE_MIN = 30;
	private static final Map<String, String> MARCADORES = Map.of("imagem", "[imagem]", "audio", "[áudio]", "midia", "[mídia]");

	/** A linha de {@code atendimento_conversa}. */
	public record LinhaDeEstado(long conversaId, String estado, String ultimoClienteEm, String ultimoHumanoEm, String ultimaIaEm,
			String responderEm, String geracaoIniciadaEm, String aguardandoHumanoDesde, int alertasEnviados,
			String motivoTransferencia, String atualizadoEm) {
	}

	/** O ValueError do estado.py: estado fora da lista, ou contato bloqueado. */
	public static class EstadoRecusado extends IllegalArgumentException {

		public EstadoRecusado(String mensagem) {
			super(mensagem);
		}
	}

	private static final RowMapper<LinhaDeEstado> LINHA = (rs, i) -> new LinhaDeEstado(rs.getLong("conversa_id"),
			rs.getString("estado"), rs.getString("ultimo_cliente_em"), rs.getString("ultimo_humano_em"),
			rs.getString("ultima_ia_em"), rs.getString("responder_em"), rs.getString("geracao_iniciada_em"),
			rs.getString("aguardando_humano_desde"), rs.getInt("alertas_enviados"), rs.getString("motivo_transferencia"),
			rs.getString("atualizado_em"));

	private static final RowMapper<ConversaDoModulo> CONVERSA = (rs, i) -> new ConversaDoModulo(rs.getLong("id"),
			rs.getLong("numero_id"), rs.getString("jid"), rs.getString("apelido"), rs.getBoolean("autorizada"),
			rs.getString("destino_tipo"), rs.getString("destino_modulo"));

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final TransactionTemplate transacao;
	private final ConfigDoAtendimento configs;
	private final Modos modos;
	private final EscolhaDoProvedor provedor;
	private final SystemPromptDoAgente prompt;

	EstadoDaConversa(JdbcClient jdbc, Clock relogio, TransactionTemplate transacao, ConfigDoAtendimento configs, Modos modos,
			EscolhaDoProvedor provedor, SystemPromptDoAgente prompt) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.transacao = transacao;
		this.configs = configs;
		this.modos = modos;
		this.provedor = provedor;
		this.prompt = prompt;
	}

	private String agora() {
		return Tempo.agora(relogio);
	}

	/** A transação do db.transacao(): na conexão única, nenhuma outra thread lê ou grava no meio. */
	<T> T emTransacao(java.util.function.Supplier<T> acao) {
		return transacao.execute(status -> acao.get());
	}

	void emTransacao(Runnable acao) {
		transacao.executeWithoutResult(status -> acao.run());
	}

	// --- conversa, bloqueio e linha ---

	/** A conversa do número com o jid (garantia 3: nunca só pelo jid), ou null. */
	ConversaDoModulo conversaPorJid(long numeroId, String jid) {
		return jdbc.sql("SELECT id, numero_id, jid, apelido, autorizada, destino_tipo, destino_modulo FROM conversa "
				+ "WHERE numero_id = ? AND jid = ?").params(numeroId, jid).query(CONVERSA).optional().orElse(null);
	}

	boolean bloqueado(long numeroId, String jid) {
		// A mesma chave da lista "Não é cliente": o celular brasileiro com ou sem o nono dígito é o mesmo contato (spec O, O3)
		return jdbc.sql(
				"SELECT 1 FROM bloqueio_contato WHERE numero_id = ? AND " + ContatosIgnorados.chaveSql("jid") + " = " + ContatosIgnorados.chaveSql("?::text")
						+ " LIMIT 1")
				.params(numeroId, jid).query(Integer.class).optional().isPresent();
	}

	/** Linha de estado da conversa: 'ia', ou 'silenciada' se o contato está bloqueado no número. */
	void garantirLinha(ConversaDoModulo conversa) {
		jdbc.sql("INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) "
				+ "SELECT ?, CASE WHEN EXISTS (SELECT 1 FROM bloqueio_contato b WHERE b.numero_id = ? AND " + ContatosIgnorados.chaveSql("b.jid") + " = "
				+ ContatosIgnorados.chaveSql("?::text") + ") "
				+ "THEN 'silenciada' ELSE 'ia' END, ? WHERE true ON CONFLICT(conversa_id) DO NOTHING")
				.params(conversa.id(), conversa.numeroId(), conversa.jid(), agora()).update();
	}

	public LinhaDeEstado linha(long conversaId) {
		return jdbc.sql("SELECT * FROM atendimento_conversa WHERE conversa_id = ?").param(conversaId).query(LINHA).optional()
				.orElse(null);
	}

	/** O {@code json.dumps(dados or {}, ensure_ascii=False)} do Python. */
	private static String json(Map<String, Object> dados) {
		return dados == null || dados.isEmpty() ? "{}" : JsonDoPythonLido.dumps(dados, false);
	}

	void evento(long conversaId, String tipo, String de, String para, String origem, Map<String, Object> dados) {
		jdbc.sql("INSERT INTO atendimento_evento (conversa_id, tipo, de, para, origem, dados_json, criado_em) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?)").params(conversaId, tipo, de, para, origem, json(dados), agora()).update();
	}

	private boolean modoRealDaConversa(long conversaId) {
		Long numeroId = jdbc.sql("SELECT numero_id FROM conversa WHERE id = ?").param(conversaId).query(Long.class).optional()
				.orElse(null);
		return numeroId != null && modos.real(configs.config(numeroId).modo());
	}

	void trocarEstado(long conversaId, String de, String para, String tipo, String origem, Map<String, Object> dados) {
		// Nos modos reais, a conversa que vai para o humano perde o pedido agendado: ele seria de antes do humano assumir (no
		// sombra fica, o sombra ignora o estado)
		String limpar = "humano".equals(para) && modoRealDaConversa(conversaId) ? ", responder_em = NULL" : "";
		if ("silenciada".equals(para)) {
			// Silenciada ninguém espera um atendente: a transferência pendente acaba aqui. Sem isso, ao voltar a 'humano'
			// (desbloqueio, painel) ela reapareceria na fila com a espera antiga e os realertas sairiam seguidos (spec 07)
			limpar += ", aguardando_humano_desde = NULL, alertas_enviados = 0, motivo_transferencia = NULL";
		}
		jdbc.sql("UPDATE atendimento_conversa SET estado = ?" + limpar + ", atualizado_em = ? WHERE conversa_id = ?")
				.params(para, agora(), conversaId).update();
		evento(conversaId, tipo, de, para, origem, dados);
	}

	/**
	 * Conversa nova já autorizada, com destino MODULO/atendimento e o limite diário da config do número. Idempotente.
	 */
	public ConversaDoModulo abrirConversa(long numeroId, String instancia, String jid, String apelido) {
		Double limite = configs.config(numeroId).limiteDiarioUsd();
		ConversaDoModulo conversa = emTransacao(() -> {
			String momento = agora();
			jdbc.sql("INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, "
					+ "autorizada, limite_diario_usd, criada_em, ultima_mensagem_em) "
					+ "VALUES (?, ?, ?, 'individual', 'MODULO', NULL, ?, TRUE, ?, ?, ?) ON CONFLICT(numero_id, jid) DO NOTHING")
					.params(numeroId, jid, apelido, NOME, limite, momento, momento).update();
			ConversaDoModulo aberta = conversaPorJid(numeroId, jid);
			garantirLinha(aberta);
			return aberta;
		});
		log.info("Atendimento: conversa {} aberta no número {}", conversa.id(), instancia);
		return conversa;
	}

	/** Texto da entrada; áudio que não deu para transcrever fica marcado. */
	private static String corpo(Entrada entrada) {
		if ("audio".equals(entrada.tipo()) && (entrada.texto() == null || entrada.texto().isEmpty())) {
			return NAO_TRANSCRITO;
		}
		return entrada.texto();
	}

	/**
	 * Grava a mensagem e devolve o id, ou null se a conversa já tem esse {@code wa_msg_id} no papel (spec F3, D17: o índice único parcial
	 * {@code ux_mensagem_wa_msg_id} é o ponto de idempotência do reprocesso do webhook, garantia 6): quem recebe null já tratou esta
	 * mensagem e não repete o resto.
	 */
	private @Nullable Long gravarMensagem(long conversaId, String papel, String conteudo, String autorJid, String autorNome,
			String waMsgId) {
		return jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, autor_jid, autor_nome, conteudo, criado_em, wa_msg_id, "
				+ "pedido_id) VALUES (?, (SELECT jid FROM conversa WHERE id = ?), ?, ?, ?, ?, ?, ?, NULL) "
				+ "ON CONFLICT(tenant_id, conversa_id, papel, wa_msg_id) WHERE wa_msg_id IS NOT NULL AND papel IN ('user', 'atendente') "
				+ "DO NOTHING RETURNING id")
				.params(conversaId, conversaId, papel, vazioViraNulo(autorJid), vazioViraNulo(autorNome), conteudo, agora(),
						vazioViraNulo(waMsgId))
				.query(Long.class).optional().orElse(null);
	}

	/** O id da mensagem que já ocupa o {@code wa_msg_id} (o INSERT acima perdeu para ela). */
	private long mensagemExistente(long conversaId, String papel, String waMsgId) {
		return jdbc.sql("SELECT id FROM mensagem WHERE conversa_id = ? AND papel = ? AND wa_msg_id = ?")
				.params(conversaId, papel, waMsgId).query(Long.class).single();
	}

	/** O {@code x or None} do Python sobre texto. */
	private static String vazioViraNulo(String texto) {
		return texto == null || texto.isEmpty() ? null : texto;
	}

	/** O apelido da conversa (vazio limpa: o nome do contato volta na próxima mensagem dele). */
	void definirApelido(long conversaId, String apelido) {
		jdbc.sql("UPDATE conversa SET apelido = nullif(?, '') WHERE id = ?").params(apelido, conversaId).update();
	}

	private void tocarConversa(long conversaId) {
		jdbc.sql("UPDATE conversa SET ultima_mensagem_em = ? WHERE id = ?").params(agora(), conversaId).update();
	}

	/** True se gravou a mensagem do cliente; false se ela já existia (reprocesso do webhook): nada mais foi feito e o chamador não agenda a resposta. */
	public boolean registrarCliente(ConversaDoModulo conversa, Entrada entrada) {
		// O mesmo formato do assistente: carimbo + texto escapado (ou marcador + legenda/transcrição)
		Entrada completa = entrada.comTexto(corpo(entrada), entrada.tipo());
		String conteudo = EscritaDoHistorico.conteudoDoUsuario(completa, false, prompt.carimboAgora());
		return emTransacao(() -> {
			String momento = agora();
			garantirLinha(conversa);
			if (gravarMensagem(conversa.id(), "user", conteudo, entrada.autorJid(), entrada.autorNome(), entrada.mensagemId()) == null) {
				log.info("Atendimento: mensagem {} da conversa {} já registrada (reprocesso do webhook): nada a refazer", entrada.mensagemId(),
						conversa.id());
				return false;
			}
			jdbc.sql("UPDATE atendimento_conversa SET ultimo_cliente_em = ?, atualizado_em = ? WHERE conversa_id = ?")
					.params(momento, momento, conversa.id()).update();
			// Conversa aberta pelo atendente nasce sem apelido: fica o nome do cliente quando ele escrever
			if (entrada.autorNome() != null && !entrada.autorNome().isEmpty()) {
				jdbc.sql("UPDATE conversa SET apelido = ? WHERE id = ? AND apelido IS NULL")
						.params(entrada.autorNome(), conversa.id()).update();
			}
			tocarConversa(conversa.id());
			return true;
		});
	}

	/**
	 * Desde quando o humano está com a conversa: a última mensagem do atendente ou a última passagem para 'humano' (painel,
	 * desbloqueio, limite por hora), o que for mais recente.
	 */
	private String referenciaDoHumano(long conversaId, LinhaDeEstado atual) {
		String evento = jdbc.sql("SELECT max(criado_em) AS em FROM atendimento_evento WHERE conversa_id = ? AND para = 'humano'")
				.param(conversaId).query(String.class).optional().orElse(null);
		String ultimo = atual.ultimoHumanoEm();
		if (ultimo == null || ultimo.isEmpty()) {
			return evento == null || evento.isEmpty() ? null : evento;
		}
		return evento != null && !evento.isEmpty() && evento.compareTo(ultimo) > 0 ? evento : ultimo;
	}

	/**
	 * Estado 'humano' sem o atendente há retorno_ia_min volta para 'ia' (nada é enviado agora). Não vale enquanto o cliente espera
	 * um humano porque a empresa transferiu (aguardando_humano_desde). Roda sob o lock da conversa. True se voltou.
	 */
	public boolean voltarPorTimeout(long conversaId, ConfigDoAtendimento.Config cfg) {
		boolean voltou = emTransacao(() -> {
			LinhaDeEstado atual = linha(conversaId);
			if (atual == null || !"humano".equals(atual.estado()) || atual.aguardandoHumanoDesde() != null) {
				return false;
			}
			String referencia = referenciaDoHumano(conversaId, atual);
			String momento = agora();
			if (referencia == null || referencia.compareTo(Tempo.mais(momento, Duration.ofMinutes(-cfg.retornoIaMin()))) > 0) {
				return false;
			}
			trocarEstado(conversaId, "humano", "ia", "estado_alterado", "timeout", mapa("retorno_ia_min", cfg.retornoIaMin()));
			return true;
		});
		if (voltou) {
			log.info("Atendimento: conversa {} voltou para a IA (sem o atendente há {} min)", conversaId, cfg.retornoIaMin());
		}
		return voltou;
	}

	private static Map<String, Object> mapa(Object... paresChaveValor) {
		var saida = new LinkedHashMap<String, Object>();
		for (int i = 0; i < paresChaveValor.length; i += 2) {
			saida.put((String) paresChaveValor[i], paresChaveValor[i + 1]);
		}
		return saida;
	}

	/**
	 * Depois de gravar a mensagem do cliente, sob o lock da conversa: aplica o timeout do humano e agenda o pedido ao provedor
	 * (responder_em) conforme o modo (modos.py). No sombra o estado 'humano' não impede: a ideia é comparar com o atendente.
	 * Nos modos reais, só com estado 'ia'. Uma transação só (D6).
	 */
	public void agendarResposta(ConversaDoModulo conversa) {
		emTransacao(() -> {
			ConfigDoAtendimento.Config cfg = configs.config(conversa.numeroId());
			voltarPorTimeout(conversa.id(), cfg);
			if ("desligado".equals(cfg.modo())) {
				return;
			}
			if (!provedor.configurado()) {
				provedor.avisarSemProvedor(conversa.numeroId());
				return;
			}
			LinhaDeEstado atual = linha(conversa.id());
			if (atual == null || "silenciada".equals(atual.estado())) {
				return;
			}
			if (modos.real(cfg.modo()) && !"ia".equals(atual.estado())) {
				return;
			}
			String momento = agora();
			String quando = modos.responderEm(cfg, atual, momento);
			if (quando == null) {
				return;
			}
			jdbc.sql("UPDATE atendimento_conversa SET responder_em = ?, atualizado_em = ? WHERE conversa_id = ?")
					.params(quando, momento, conversa.id()).update();
		});
	}

	/**
	 * O pedido sombra mais recente da conversa, iniciado há até 30 min e ainda sem resposta do atendente, recebe esta mensagem
	 * para a comparação no painel. Só a primeira conta.
	 */
	private void ligarRespostaDoAtendente(long conversaId, String texto, String momento) {
		record Pedido(long id, String iniciadoEm, String respostaAtendente) {
		}
		Pedido pedido = jdbc.sql("SELECT id, iniciado_em, resposta_atendente FROM atendimento_pedido WHERE conversa_id = ? "
				+ "AND modo = 'sombra' ORDER BY id DESC LIMIT 1").param(conversaId)
				.query((rs, i) -> new Pedido(rs.getLong("id"), rs.getString("iniciado_em"), rs.getString("resposta_atendente")))
				.optional().orElse(null);
		if (pedido == null || pedido.respostaAtendente() != null
				|| pedido.iniciadoEm().compareTo(Tempo.mais(momento, Duration.ofMinutes(-LIGACAO_ATENDENTE_MIN))) < 0) {
			return;
		}
		jdbc.sql("UPDATE atendimento_pedido SET resposta_atendente = ?, respondida_em = ? WHERE id = ?")
				.params(texto, momento, pedido.id()).update();
	}

	/** O registro do atendente (origem 'atendente_mensagem'), sem o gancho da reserva do painel. */
	public long registrarAtendente(ConversaDoModulo conversa, String instancia, Entrada entrada) {
		return registrarAtendente(conversa, instancia, entrada, "atendente_mensagem", null);
	}

	/**
	 * Mensagem escrita no celular (ou no WhatsApp Web) do número, ou pelo painel (spec 25, origem 'painel_mensagem'). Texto puro,
	 * como o do assistente; mídia leva o marcador. Estado 'ia' vira 'humano'; 'silenciada' continua. Devolve o id da mensagem.
	 * {@code dentro(mensagemId)}, se vier, roda na mesma transação (a reserva do envio pelo painel).
	 */
	public long registrarAtendente(ConversaDoModulo conversa, String instancia, Entrada entrada, String origem,
			LongConsumer dentro) {
		String corpo = corpo(entrada);
		String marcador = MARCADORES.get(entrada.tipo());
		String conteudo = marcador != null ? PythonTexto.strip(marcador + " " + corpo) : corpo;
		// Só o marcador gravado aqui vale como mídia: o texto digitado ganha o escape reversível do papel user
		// (para_exibicao o desfaz), senão um "[imagem] x" digitado ganharia o botão "Ver imagem"
		String gravado = marcador != null
				? PythonTexto.strip(marcador + " " + ExibicaoDeMensagem.escaparDigitado(corpo, false))
				: ExibicaoDeMensagem.escaparDigitado(corpo, true);
		long mensagemId = emTransacao(() -> {
			String momento = agora();
			garantirLinha(conversa);
			Long gravada = gravarMensagem(conversa.id(), "atendente", gravado, entrada.autorJid(), null, entrada.mensagemId());
			if (gravada == null) {
				// Reprocesso do webhook (D17): o estado, o evento e a ligação ao pedido sombra já saíram da primeira vez
				log.info("Atendimento: mensagem {} do atendente na conversa {} já registrada (reprocesso do webhook): nada a refazer",
						entrada.mensagemId(), conversa.id());
				return mensagemExistente(conversa.id(), "atendente", vazioViraNulo(entrada.mensagemId()));
			}
			long id = gravada;
			// O humano respondeu: o cliente não está mais esperando por um (spec 06)
			jdbc.sql("UPDATE atendimento_conversa SET ultimo_humano_em = ?, aguardando_humano_desde = NULL, "
					+ "alertas_enviados = 0, atualizado_em = ? WHERE conversa_id = ?").params(momento, momento, conversa.id())
					.update();
			LinhaDeEstado atual = linha(conversa.id());
			if ("ia".equals(atual.estado())) {
				trocarEstado(conversa.id(), "ia", "humano", "estado_alterado", origem,
						mapa("wa_msg_id", vazioViraNulo(entrada.mensagemId())));
			}
			// O texto como o painel mostra: o do atendente é gravado puro
			ligarRespostaDoAtendente(conversa.id(), conteudo, momento);
			tocarConversa(conversa.id());
			if (dentro != null) {
				dentro.accept(id);
			}
			return id;
		});
		log.info("Atendimento: mensagem do atendente na conversa {} (número {})", conversa.id(), instancia);
		return mensagemId;
	}

	/**
	 * Mensagem de um envio em massa (spec 26), sob o lock da conversa: papel 'atendente' e evento 'envio_em_massa' com o lote. Não
	 * muda o estado nem ultimo_humano_em (o atendente não falou) e não liga a mensagem a nenhum pedido sombra. O chamador vem na
	 * spec 16.
	 */
	public long registrarEnvioEmMassa(ConversaDoModulo conversa, String instancia, String texto, String waMsgId, long loteId,
			LongConsumer dentro) {
		long mensagemId = registrarSaidaAutomatica(conversa, texto, waMsgId, "envio_em_massa", "envio_em_massa",
				mapa("lote_id", loteId, "wa_msg_id", vazioViraNulo(waMsgId)), dentro);
		log.info("Atendimento: mensagem do lote {} na conversa {} (número {})", loteId, conversa.id(), instancia);
		return mensagemId;
	}

	/**
	 * Mensagem de uma retomada (spec "Atendimento que vende", VR), sob o lock da conversa: papel 'atendente' (como o envio em massa: não muda o
	 * estado nem ultimo_humano_em) e evento 'retomada_enviada' com a tentativa. {@code dentro} roda na mesma transação com o id da mensagem: a
	 * retomada grava aí o id da mensagem na reserva, que a distingue da última mensagem "de verdade" da clínica.
	 */
	public long registrarRetomada(ConversaDoModulo conversa, String instancia, String texto, String waMsgId, int tentativa,
			LongConsumer dentro) {
		long mensagemId = registrarSaidaAutomatica(conversa, texto, waMsgId, "retomada_enviada", "retomada",
				mapa("tentativa", tentativa, "wa_msg_id", vazioViraNulo(waMsgId)), dentro);
		log.info("Atendimento: retomada {} na conversa {} (número {})", tentativa, conversa.id(), instancia);
		return mensagemId;
	}

	/**
	 * Mensagem da agenda ao contato (AG4: a aprovação, o vencimento e a resposta da recuperação), sob o lock da conversa: como o envio em massa, não muda o estado nem
	 * {@code ultimo_humano_em} (a IA continua a conversa). Evento {@code agenda_mensagem} com o tipo da mensagem.
	 */
	public long registrarMensagemDaAgenda(ConversaDoModulo conversa, String texto, String waMsgId, String tipo) {
		return registrarSaidaAutomatica(conversa, texto, waMsgId, "agenda_mensagem", "agenda", mapa("tipo", tipo, "wa_msg_id", vazioViraNulo(waMsgId)), id -> {
		});
	}

	/** A mensagem 'atendente' de uma saída automática (envio em massa, retomada) e o evento dela, na mesma transação, sob o lock da conversa. */
	private long registrarSaidaAutomatica(ConversaDoModulo conversa, String texto, String waMsgId, String tipoDoEvento, String origem,
			Map<String, Object> dadosDoEvento, LongConsumer dentro) {
		// O mesmo escape reversível de registrarAtendente: o painel, o envelope à empresa e a prévia mostram o texto certo
		String gravado = ExibicaoDeMensagem.escaparDigitado(texto, true);
		return emTransacao(() -> {
			garantirLinha(conversa);
			Long gravada = gravarMensagem(conversa.id(), "atendente", gravado, null, null, waMsgId);
			long id = gravada != null ? gravada : mensagemExistente(conversa.id(), "atendente", vazioViraNulo(waMsgId));
			evento(conversa.id(), tipoDoEvento, null, null, origem, dadosDoEvento);
			tocarConversa(conversa.id());
			if (dentro != null) {
				dentro.accept(id);
			}
			return id;
		});
	}

	/**
	 * Muda o estado e grava o evento (painel ou comando do atendente). False se já estava nele. EstadoRecusado se o contato está
	 * bloqueado e o estado pedido não é 'silenciada'; NoSuchElementException (o LookupError do Python) se a conversa não tem linha.
	 */
	public boolean mudarEstado(long conversaId, String para, String origem) {
		if (para == null || !ESTADOS.contains(para)) {
			throw new EstadoRecusado("estado deve ser " + String.join(", ", ESTADOS));
		}
		return emTransacao(() -> {
			record Atual(String estado, long numeroId, String jid) {
			}
			Atual atual = jdbc.sql("SELECT a.estado, c.numero_id, c.jid FROM atendimento_conversa a JOIN conversa c "
					+ "ON c.id = a.conversa_id WHERE a.conversa_id = ?").param(conversaId)
					.query((rs, i) -> new Atual(rs.getString("estado"), rs.getLong("numero_id"), rs.getString("jid"))).optional()
					.orElse(null);
			if (atual == null) {
				throw new NoSuchElementException(String.valueOf(conversaId));
			}
			if (!"silenciada".equals(para) && bloqueado(atual.numeroId(), atual.jid())) {
				throw new EstadoRecusado("contato bloqueado neste número: desbloqueie antes de mudar o estado");
			}
			if ("ia".equals(para)) {
				// Devolvida à IA: ninguém mais está esperando o humano, e o timeout volta a valer. Nos modos reais, um pedido
				// agendado antes do humano assumir também cai: devolver à IA não manda nada ao cliente (a IA responde à
				// próxima mensagem dele)
				String limpar = modos.real(configs.config(atual.numeroId()).modo()) ? ", responder_em = NULL" : "";
				jdbc.sql("UPDATE atendimento_conversa SET aguardando_humano_desde = NULL" + limpar
						+ ", atualizado_em = ? WHERE conversa_id = ?").params(agora(), conversaId).update();
			}
			if (atual.estado().equals(para)) {
				return false;
			}
			trocarEstado(conversaId, atual.estado(), para, "estado_alterado", origem, null);
			return true;
		});
	}

	/** Mensagens da IA nas conversas do número na última hora (limite max_respostas_hora). */
	public int respostasNaUltimaHora(long numeroId) {
		String desde = Tempo.mais(agora(), Duration.ofHours(-1));
		return jdbc.sql("SELECT count(*) FROM mensagem JOIN conversa ON conversa.id = mensagem.conversa_id "
				+ "WHERE conversa.numero_id = ? AND mensagem.papel = 'assistant' AND mensagem.criado_em >= ?")
				.params(numeroId, desde).query(Integer.class).single();
	}

	/** As mensagens da IA da última hora de todos os números do cliente, numa consulta só (número sem resposta não aparece). */
	public java.util.Map<Long, Integer> respostasNaUltimaHoraPorNumero() {
		String desde = Tempo.mais(agora(), Duration.ofHours(-1));
		var saida = new java.util.HashMap<Long, Integer>();
		jdbc.sql("SELECT conversa.numero_id AS numero_id, count(*) AS n FROM mensagem JOIN conversa ON conversa.id = mensagem.conversa_id "
				+ "WHERE mensagem.papel = 'assistant' AND mensagem.criado_em >= ? GROUP BY conversa.numero_id").param(desde)
				.query(rs -> {
					saida.put(rs.getLong("numero_id"), rs.getInt("n"));
				});
		return saida;
	}

	/**
	 * Limite por hora do número atingido: transferência automática 'limite_hora', sem mensagem ao cliente (spec 07; o aviso à
	 * equipe sai depois, fora do lock). Sob o lock da conversa. True se transferiu.
	 */
	public boolean pararPorLimite(long conversaId) {
		return transferir(conversaId, "limite_hora", "sistema");
	}

	/**
	 * Passa a conversa para o atendente: estado 'humano' e o cliente fica aguardando um humano (o timeout não devolve à IA; os
	 * realertas da spec 07 contam a partir daqui). {@code origem} 'ia' quando a empresa pediu, 'sistema' nas automáticas. Só a
	 * partir de 'ia': se o estado mudou durante o envio (silenciada por bloqueio, painel), não grava 'humano' por cima. True se
	 * transferiu.
	 */
	public boolean transferir(long conversaId, String motivo, String origem) {
		return transferir(conversaId, motivo, origem, null);
	}

	/**
	 * Num número com nicho todo motivo passa por {@link Transferencias#motivoParaGravar} aqui, o ponto único de todo caminho de transferência
	 * (resposta, recuperação na subida, automáticas); assim nenhum chamador grava o texto livre da IA. A passagem manual da equipe pelo painel não
	 * usa este método (não grava motivo): o que a equipe escreve não é tocado.
	 */
	private String motivoParaGravar(String motivo, long conversaId) {
		Long numeroId = jdbc.sql("SELECT numero_id FROM conversa WHERE id = ?").param(conversaId).query(Long.class).optional().orElse(null);
		return numeroId == null ? motivo : Transferencias.motivoParaGravar(motivo, configs.config(numeroId).nicho() != null);
	}

	/**
	 * A mesma, com {@code aoTransferir} na mesma transação: o resumo do pré-agendamento (VP, D13) e a passagem para o atendente saem juntos ou nenhum
	 * dos dois. O que ele devolve (o id da linha de {@code proximo_passo}) vai ao evento só como referência e rótulo: o texto do resumo mora na
	 * tabela, que tem o expurgo (D12.5), e nunca no evento.
	 */
	boolean transferir(long conversaId, String motivoPedido, String origem, @Nullable Supplier<@Nullable Long> aoTransferir) {
		return emTransacao(() -> {
			String motivo = motivoParaGravar(motivoPedido, conversaId);
			String momento = agora();
			int linhas = jdbc.sql("UPDATE atendimento_conversa SET estado = 'humano', aguardando_humano_desde = ?, "
					+ "motivo_transferencia = ?, alertas_enviados = 0, responder_em = NULL, atualizado_em = ? "
					+ "WHERE conversa_id = ? AND estado = 'ia'").params(momento, motivo, momento, conversaId).update();
			if (linhas == 0) {
				return false;
			}
			Map<String, Object> dados = mapa("motivo", motivo);
			Long linhaDoResumo = aoTransferir != null ? aoTransferir.get() : null;
			if (linhaDoResumo != null) {
				dados.put(ProximoPasso.CAMPO, mapa("id", linhaDoResumo, "rotulo", ProximoPasso.MOTIVO));
			}
			evento(conversaId, "estado_alterado", "ia", "humano", origem, dados);
			return true;
		});
	}
}
