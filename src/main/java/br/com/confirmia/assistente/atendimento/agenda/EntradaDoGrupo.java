package br.com.confirmia.assistente.atendimento.agenda;

import java.text.Normalizer;
import java.time.Clock;
import java.util.Set;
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
 */
@Component
@NoPerfilAtendimento
public class EntradaDoGrupo {

	private static final Logger log = LoggerFactory.getLogger(EntradaDoGrupo.class);
	private static final Set<String> TIPOS_DE_TEXTO = Set.of("conversation", "extendedTextMessage");
	private static final Pattern ACENTOS = Pattern.compile("\\p{M}+");
	private static final String PALAVRA = "agenda";
	private static final JsonNode VAZIO = tools.jackson.databind.json.JsonMapper.builder().build().createObjectNode();

	private final PortaoDaAgenda portao;
	private final ConfigDoAtendimento configs;
	private final OrigemDaMensagem origem;
	private final RepositorioDeComandos comandos;
	private final AgendaPeloGrupo agendaPeloGrupo;
	private final JdbcClient jdbc;
	private final Clock relogio;

	EntradaDoGrupo(PortaoDaAgenda portao, ConfigDoAtendimento configs, OrigemDaMensagem origem, RepositorioDeComandos comandos,
			AgendaPeloGrupo agendaPeloGrupo, JdbcClient jdbc, Clock relogio) {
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
		if (m.deMim() || !TIPOS_DE_TEXTO.contains(m.tipo()) || m.waMsgId() == null || m.waMsgId().isEmpty() || ContextoDoCliente.suspenso()) {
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
		boolean novo = comPrefixo(LeituraDoPayload.textoSimples(m.data()));
		String citadaId = LeituraDoPayload.texto(contexto.get("stanzaId"));
		if (!novo && (citadaId == null || !comandos.perguntaRecente(numero.id(), grupo, citadaId, relogio.instant()))) {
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
		String citada = novo ? null : textoCitado(contexto.path("quotedMessage"));
		agendaPeloGrupo.tratar(
				new AgendaPeloGrupo.Pedido(numero.id(), agenda, grupo, m.waMsgId(), participante, LeituraDoPayload.textoSimples(m.data()).strip(), citada));
	}

	/** O {@code contextInfo} da mensagem (vazio se não há). */
	private static JsonNode contextoDaMensagem(JsonNode data) {
		JsonNode message = LeituraDoPayload.objeto(data.get("message"));
		for (String tipo : TIPOS_DE_TEXTO) {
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
