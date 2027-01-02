package br.com.confirmia.assistente.atendimento.agenda;

import java.text.Normalizer;
import java.time.Clock;
import java.util.Set;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import br.com.confirmia.assistente.atendimento.ContatosIgnorados;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.AgendaDoNumero;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.webhook.LeituraDoPayload;
import br.com.confirmia.assistente.webhook.MensagemRecebida;
import br.com.confirmia.assistente.webhook.OrigemDaMensagem;
import tools.jackson.databind.JsonNode;

/**
 * A porta do grupo da equipe (AG7, DG7.1, DG7.2 e DG7.5): o {@code ProcessadorDoModulo} entrega aqui toda mensagem de grupo, e só passa adiante a do grupo interno do número, com a agenda valendo para ele
 * (sem olhar o {@code modo_ia}), que não é do próprio número nem de outro número do bot, é texto não encaminhado e <b>começa com a palavra "agenda"</b> (sem acento nem maiúscula, seguida de espaço, pontuação
 * ou do fim) ou cita uma pergunta nossa dos últimos 30 minutos. Nada além do prefixo (e do {@code stanzaId} da citação) é lido: o resto do grupo segue ignorado, sem registro, sem chamada e sem log com texto.
 * Dois números do cliente no mesmo grupo: só o de menor id ativo trata (sem eco duplo).
 *
 * <p>
 * Spec AGD: com o grupo sem prefixo toda mensagem de texto ou áudio dele é um pedido; e o privado de um telefone que pode comandar ({@code opera}) é desviado <b>antes</b> de virar conversa de cliente
 * ({@link #tratarPrivado}).
 */
@Component
@NoPerfilAtendimento
public class EntradaDoGrupo {

	private static final Logger log = LoggerFactory.getLogger(EntradaDoGrupo.class);
	private static final Set<String> TIPOS_DE_TEXTO = Set.of("conversation", "extendedTextMessage");
	private static final Pattern ACENTOS = Pattern.compile("\\p{M}+");
	private static final String PALAVRA = "agenda";
	private static final Pattern NONO_DE_CELULAR = Pattern.compile("^(55[0-9]{2})9([6-9][0-9]{7})$");
	private static final JsonNode VAZIO = tools.jackson.databind.json.JsonMapper.builder().build().createObjectNode();

	/** Os tipos que a pessoa manda e o agente não lê: ganham a resposta curta no privado (reação, edição e apagar ficam em silêncio). */
	private static final Set<String> TIPOS_NAO_LIDOS = Set.of("imageMessage", "videoMessage", "ptvMessage", "documentMessage", "documentWithCaptionMessage",
			"stickerMessage", "contactMessage", "contactsArrayMessage", "locationMessage", "liveLocationMessage");
	private static final String AUDIO = "audioMessage";
	static final String SO_TEXTO_OU_AUDIO = "Aqui eu só leio texto ou áudio, sem ser encaminhado. Pode escrever o que precisa?";
	private static final Duration ENTRE_AVISOS_DE_TIPO = Duration.ofHours(1);

	private final Map<String, Instant> avisosDeTipo = new ConcurrentHashMap<>();
	private final ContatosIgnorados ignorados;
	private final PortaoDaAgenda portao;
	private final ConfigDoAtendimento configs;
	private final OrigemDaMensagem origem;
	private final RepositorioDeComandos comandos;
	private final AgendaPeloGrupo agendaPeloGrupo;
	private final JdbcClient jdbc;
	private final Clock relogio;

	EntradaDoGrupo(PortaoDaAgenda portao, ConfigDoAtendimento configs, OrigemDaMensagem origem, RepositorioDeComandos comandos,
			AgendaPeloGrupo agendaPeloGrupo, JdbcClient jdbc, Clock relogio, ContatosIgnorados ignorados) {
		this.ignorados = ignorados;
		this.portao = portao;
		this.configs = configs;
		this.origem = origem;
		this.comandos = comandos;
		this.agendaPeloGrupo = agendaPeloGrupo;
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** O texto aparado e normalizado (minúsculas, sem acento) começa com a palavra {@code agenda} seguida de espaço, pontuação ou do fim? "agendamento" não conta. */
	static boolean comPrefixo(String texto) {
		String t = ACENTOS.matcher(Normalizer.normalize(texto.strip(), Normalizer.Form.NFD)).replaceAll("").toLowerCase(java.util.Locale.ROOT);
		if (!t.startsWith(PALAVRA)) {
			return false;
		}
		return t.length() == PALAVRA.length() || !Character.isLetterOrDigit(t.charAt(PALAVRA.length()));
	}

	/** Trata a mensagem do grupo. Nunca lança (a não ser o cancelamento). */
	public void tratar(MensagemRecebida m) {
		try {
			tratarSemProteger(m);
		}
		catch (CancellationException parando) {
			throw parando;
		}
		catch (RuntimeException falha) {
			log.error("Agenda pelo grupo: falha ao receber a mensagem (número {}, {})", m.numeroId(), falha.getClass().getSimpleName());
		}
	}

	private void tratarSemProteger(MensagemRecebida m) {
		boolean audio = AUDIO.equals(m.tipo());
		if (m.deMim() || (!audio && !TIPOS_DE_TEXTO.contains(m.tipo())) || m.waMsgId() == null || m.waMsgId().isEmpty() || ContextoDoCliente.suspenso()) {
			return;
		}
		DoNumero numero = doNumero(m.numeroId());
		if (numero == null || !numero.ativo()) {
			return;
		}
		String grupo = configs.config(numero.id()).grupoInternoJid();
		if (grupo == null || grupo.isEmpty() || !grupo.equals(m.jid())) {
			return;
		}
		AgendaDoNumero agenda = portao.valeParaEquipe(numero.id()).orElse(null);
		if (agenda == null) {
			return;
		}
		JsonNode contexto = contextoDaMensagem(m.data());
		if (contexto.path("isForwarded").asBoolean(false)) {
			return;
		}
		boolean semPrefixo = jdbc.sql("SELECT grupo_sem_prefixo FROM agenda WHERE id = ?").param(agenda.agendaId()).query(Boolean.class).optional()
				.orElse(false);
		boolean novo = !audio && comPrefixo(LeituraDoPayload.textoSimples(m.data()));
		String citadaId = LeituraDoPayload.texto(contexto.get("stanzaId"));
		boolean citaNossa = !novo && citadaId != null && comandos.perguntaRecente(numero.id(), grupo, citadaId, relogio.instant());
		// Sem prefixo exigido, nada do grupo é lido (nem o áudio é baixado) a não ser o comando ou a resposta a uma pergunta nossa
		if (!semPrefixo && !novo && !citaNossa) {
			return;
		}
		String texto = audio ? "" : LeituraDoPayload.textoSimples(m.data()).strip();
		if (!audio && texto.isEmpty()) {
			return;
		}
		// Daqui em diante a mensagem é um comando: as conferências de origem e de dono do grupo
		if (jaEnviadaPeloBot(numero.id(), m.waMsgId()) || origem.deOutroNumeroDoBot(m.waMsgId(), m.key())
				|| origem.ecoDeEnvioEmCurso(numero.id(), numero.telefone() == null ? "" : numero.telefone(), numero.botLid() == null ? "" : numero.botLid(),
						m.jid(), m.data())) {
			log.debug("Agenda pelo grupo: mensagem do próprio bot ignorada (número {})", numero.id());
			return;
		}
		if (numeroQueTrata(grupo) != numero.id()) {
			return;
		}
		String participante = LeituraDoPayload.texto(m.key().get("participant"));
		String citada = citaNossa ? textoCitado(contexto.path("quotedMessage")) : null;
		agendaPeloGrupo.tratar(new AgendaPeloGrupo.Pedido(numero.id(), agenda, grupo, m.waMsgId(), participante, texto, citada, citadaId, false, semPrefixo,
				audio ? audioDe(m) : null, quandoFoiEnviada(m)));
	}

	/**
	 * O instante mais antigo que se conhece da mensagem, em segundos: a chegada do webhook, gravada com o evento antes da fila da conversa (o reprocesso mantém a da primeira chegada), ou o
	 * {@code messageTimestamp} do aparelho, se for anterior (mensagem atrasada ou escrita sem rede). Nulo se a chegada não foi gravada: na dúvida, quem confirma tem de citar a proposta.
	 */
	private @Nullable Instant quandoFoiEnviada(MensagemRecebida m) {
		Instant chegada = jdbc.sql("SELECT recebido_em FROM webhook_evento WHERE numero_id = ? AND wa_msg_id = ?").params(m.numeroId(), m.waMsgId())
				.query((rs, i) -> rs.getObject("recebido_em", OffsetDateTime.class).toInstant()).optional().orElse(null);
		if (chegada == null) {
			return null;
		}
		JsonNode doAparelho = m.data().get("messageTimestamp");
		if (doAparelho == null || !doAparelho.isIntegralNumber()) {
			return chegada;
		}
		Instant escrita = Instant.ofEpochSecond(doAparelho.asLong());
		return escrita.isBefore(chegada) ? escrita : chegada;
	}

	private static AgendaPeloGrupo.Audio audioDe(MensagemRecebida m) {
		JsonNode segundos = LeituraDoPayload.objeto(LeituraDoPayload.objeto(m.data().get("message")).get(AUDIO)).get("seconds");
		return new AgendaPeloGrupo.Audio(m.key(), segundos != null && segundos.isNumber() ? segundos.doubleValue() : null);
	}

	// --- o privado de quem comanda (AGD, DAGD.4) ---

	/**
	 * Verdadeiro se a mensagem é de um telefone que pode comandar a agenda deste número: ela é tratada (ou descartada) aqui e <b>não</b> vira conversa de cliente. Falso: o fluxo de sempre segue. Nunca
	 * lança (a não ser o cancelamento): uma falha depois de reconhecido o operador também consome a mensagem.
	 */
	public boolean tratarPrivado(MensagemRecebida m) {
		String telefone = m.deMim() ? null : Jids.telefoneDoJid(m.jid());
		if (telefone == null || m.waMsgId() == null || m.waMsgId().isEmpty()) {
			return false;
		}
		AgendaDoNumero agenda;
		DoNumero numero;
		try {
			numero = doNumero(m.numeroId());
			agenda = numero == null || !numero.ativo() ? null : portao.valeParaEquipe(numero.id()).orElse(null);
			if (numero == null || agenda == null || !opera(agenda.agendaId(), telefone) || ignorados.restrito(numero.id(), m.jid())
					|| jaEnviadaPeloBot(numero.id(), m.waMsgId()) || origem.deOutroNumeroDoBot(m.waMsgId(), m.key()) || origem.ecoDeEnvioEmCurso(numero.id(),
							numero.telefone() == null ? "" : numero.telefone(), numero.botLid() == null ? "" : numero.botLid(), m.jid(), m.data())) {
				return false;
			}
		}
		catch (RuntimeException falha) {
			log.error("Agenda pelo privado: falha ao reconhecer o remetente (número {}, {})", m.numeroId(), falha.getClass().getSimpleName());
			return false;
		}
		try {
			doOperador(m, numero, agenda);
		}
		catch (CancellationException parando) {
			throw parando;
		}
		catch (RuntimeException falha) {
			log.error("Agenda pelo privado: falha ao tratar a mensagem (número {}, {})", m.numeroId(), falha.getClass().getSimpleName());
		}
		return true;
	}

	/**
	 * O telefone é exatamente um dos que podem comandar. É autorização: a chave de {@link ContatosIgnorados} não serve, porque junta um fixo e um celular com os mesmos oito dígitos. A falta do nono
	 * dígito só é aceita quando o número de oito dígitos é de celular (começa com 6 a 9).
	 */
	private boolean opera(long agendaId, String telefone) {
		String procurado = semNonoDigitoDeCelular(telefone);
		return jdbc.sql("SELECT telefone FROM agenda_aviso_telefone WHERE agenda_id = ? AND opera").param(agendaId).query(String.class).list().stream()
				.anyMatch(t -> semNonoDigitoDeCelular(t).equals(procurado));
	}

	static String semNonoDigitoDeCelular(String telefone) {
		return NONO_DE_CELULAR.matcher(telefone).replaceFirst("$1$2");
	}

	private void doOperador(MensagemRecebida m, DoNumero numero, AgendaDoNumero agenda) {
		if (ContextoDoCliente.suspenso()) {
			return;
		}
		boolean audio = AUDIO.equals(m.tipo());
		boolean lido = audio || TIPOS_DE_TEXTO.contains(m.tipo());
		JsonNode contexto = contextoDaMensagem(m.data());
		if (!lido && !TIPOS_NAO_LIDOS.contains(m.tipo())) {
			return;
		}
		if (!lido || contexto.path("isForwarded").asBoolean(false)) {
			avisarDoTipo(numero.id(), m.jid());
			return;
		}
		String texto = audio ? "" : LeituraDoPayload.textoSimples(m.data()).strip();
		if (!audio && texto.isEmpty()) {
			return;
		}
		String citadaId = LeituraDoPayload.texto(contexto.get("stanzaId"));
		String citada = citadaId != null && comandos.perguntaRecente(numero.id(), m.jid(), citadaId, relogio.instant())
				? textoCitado(contexto.path("quotedMessage"))
				: null;
		agendaPeloGrupo.tratar(new AgendaPeloGrupo.Pedido(numero.id(), agenda, m.jid(), m.waMsgId(), null, texto, citada, citadaId, true, false,
				audio ? audioDe(m) : null, quandoFoiEnviada(m)));
	}

	private void avisarDoTipo(long numeroId, String jid) {
		Instant agora = relogio.instant();
		String chave = ContextoDoCliente.exigir().valor() + ":" + numeroId + ":" + jid;
		Instant anterior = avisosDeTipo.get(chave);
		if (anterior != null && anterior.isAfter(agora.minus(ENTRE_AVISOS_DE_TIPO))) {
			return;
		}
		avisosDeTipo.put(chave, agora);
		agendaPeloGrupo.dizer(numeroId, jid, SO_TEXTO_OU_AUDIO);
	}

	/** O {@code contextInfo} da mensagem (vazio se não há). */
	private static JsonNode contextoDaMensagem(JsonNode data) {
		JsonNode message = LeituraDoPayload.objeto(data.get("message"));
		for (String tipo : message.propertyNames()) {
			JsonNode corpo = message.get(tipo);
			if (corpo != null && corpo.isObject() && corpo.path("contextInfo").isObject()) {
				return corpo.get("contextInfo");
			}
		}
		JsonNode doData = data.get("contextInfo");
		return doData != null && doData.isObject() ? doData : LeituraDoPayload.objeto(VAZIO);
	}

	/** O texto da mensagem citada (a nossa pergunta, que vem no próprio payload; nada é guardado). */
	private static @Nullable String textoCitado(JsonNode quoted) {
		String texto = LeituraDoPayload.texto(quoted.get("conversation"));
		if (texto == null) {
			texto = LeituraDoPayload.texto(LeituraDoPayload.objeto(quoted.get("extendedTextMessage")).get("text"));
		}
		return texto == null || texto.isBlank() ? null : texto.strip();
	}

	/** O que a porta precisa do número (lido direto: o módulo de números só se usa pela raiz). */
	private record DoNumero(long id, boolean ativo, @Nullable String telefone, @Nullable String botLid) {
	}

	private @Nullable DoNumero doNumero(long numeroId) {
		return jdbc.sql("SELECT id, ativo, telefone, bot_lid FROM numero WHERE id = ?").param(numeroId)
				.query((rs, i) -> new DoNumero(rs.getLong("id"), rs.getBoolean("ativo"), rs.getString("telefone"), rs.getString("bot_lid"))).optional()
				.orElse(null);
	}

	private boolean jaEnviadaPeloBot(long numeroId, String waMsgId) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM mensagem_enviada WHERE numero_id = ? AND wa_msg_id = ?)").params(numeroId, waMsgId).query(Boolean.class)
				.single();
	}

	/** O número de menor id ativo com este grupo interno (DG7.2). */
	private long numeroQueTrata(String grupo) {
		// Só quem pode tratar: ativo, apontado para a agenda e de pé (um número desconectado ou sem agenda não segura o grupo)
		return jdbc.sql("SELECT min(c.numero_id) FROM atendimento_config c JOIN numero n ON n.id = c.numero_id JOIN agenda_numero an ON an.numero_id = n.id "
				+ "WHERE c.grupo_interno_jid = ? AND n.ativo AND n.status <> 'desconectado'").param(grupo)
				.query(Long.class).optional().orElse(-1L);
	}
}
