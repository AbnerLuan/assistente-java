package br.com.confirmia.assistente.webhook.infra;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.canal.ConversaDaMensagem;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import br.com.confirmia.assistente.base.whatsapp.Telefones;
import br.com.confirmia.assistente.canal.NumeroDoCanal;
import br.com.confirmia.assistente.numeros.banco.Lids;

/**
 * O que o receptor lê e grava no banco: numero, webhook_evento, conversa, mensagem_enviada. Cada comando pega e devolve a
 * conexão sozinho: o processamento é concorrente e o pool é de 1.
 */
@Component
public class BancoDoWebhook {

	private static final Logger log = LoggerFactory.getLogger(BancoDoWebhook.class);
	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	/** O que o expurgo diário apagou (eventos do webhook com mais de 7 dias e envios com mais de 30. */
	public record Expurgados(int eventos, int envios) {
	}

	/** Apaga os eventos com mais de 7 dias e os envios com mais de 30 (pelo relógio). */
	public Expurgados expurgarDedupe() {
		LocalDateTime momento = LocalDateTime.now(relogio);
		int eventos = jdbc.sql("DELETE FROM webhook_evento WHERE recebido_em < ?")
				.param(momento.minusDays(7).format(SEGUNDOS)).update();
		int envios = jdbc.sql("DELETE FROM mensagem_enviada WHERE enviada_em < ?")
				.param(momento.minusDays(30).format(SEGUNDOS)).update();
		return new Expurgados(eventos, envios);
	}

	/** O número da instância, só com o que o receptor usa. */
	public record NumeroDoWebhook(long id, String instancia, boolean ativo, String telefone, String botLid) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;

	public BancoDoWebhook(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** Hora local, sem fuso, em segundos. */
	private String agora() {
		return LocalDateTime.now(relogio).format(SEGUNDOS);
	}

	public Optional<NumeroDoWebhook> numeroPorInstancia(String instancia) {
		return jdbc.sql("SELECT id, instancia, ativo, telefone, bot_lid FROM numero WHERE instancia = ?")
				.param(instancia)
				.query((rs, i) -> new NumeroDoWebhook(rs.getLong("id"), rs.getString("instancia"), rs.getBoolean("ativo"),
						rs.getString("telefone"), rs.getString("bot_lid")))
				.optional();
	}

	/** O número pelo id (o reprocesso parte do evento, que só guarda o id). */
	public Optional<NumeroDoWebhook> numeroPorId(long id) {
		return jdbc.sql("SELECT id, instancia, ativo, telefone, bot_lid FROM numero WHERE id = ?")
				.param(id)
				.query((rs, i) -> new NumeroDoWebhook(rs.getLong("id"), rs.getString("instancia"), rs.getBoolean("ativo"),
						rs.getString("telefone"), rs.getString("bot_lid")))
				.optional();
	}

	/** O número como o canal o usa, lido agora (o telefone e o LID podem ter sido descobertos há pouco). */
	public Optional<NumeroDoCanal> numeroDoCanal(long id) {
		return jdbc.sql("SELECT id, instancia, telefone, bot_lid, ativo, status FROM numero WHERE id = ?").param(id)
				.query((rs, i) -> new NumeroDoCanal(rs.getLong("id"), rs.getString("instancia"), rs.getString("telefone"),
						rs.getString("bot_lid"), rs.getBoolean("ativo"), rs.getString("status")))
				.optional();
	}

	/** A conversa pelo id, relida sob o lock. */
	public Optional<ConversaDaMensagem> conversaPorId(long id) {
		return jdbc.sql("SELECT id, jid, tipo_jid, autorizada, responder_sempre, destino_tipo, destino_id, "
				+ "limite_diario_usd, limite_avisado_em FROM conversa WHERE id = ?").param(id)
				.query((rs, i) -> {
					long destinoId = rs.getLong("destino_id");
					Long destino = rs.wasNull() ? null : destinoId;
					double limite = rs.getDouble("limite_diario_usd");
					Double limiteUsd = rs.wasNull() ? null : limite;
					return new ConversaDaMensagem(rs.getLong("id"), rs.getString("jid"), rs.getString("tipo_jid"),
							rs.getBoolean("autorizada"), rs.getBoolean("responder_sempre"), rs.getString("destino_tipo"),
							destino, limiteUsd, rs.getString("limite_avisado_em"));
				})
				.optional();
	}

	public void tocarConversa(long id) {
		jdbc.sql("UPDATE conversa SET ultima_mensagem_em = ? WHERE id = ?").param(agora()).param(id).update();
	}

	/** True se o evento é novo. Um único INSERT: dois iguais ao mesmo tempo não passam os dois. Entra já {@code tratado} (sem corpo, sem reprocesso). */
	public boolean registrarEvento(long numeroId, String waMsgId) {
		return jdbc.sql("INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em) VALUES (?, ?, ?) "
				+ "ON CONFLICT(numero_id, wa_msg_id) DO NOTHING")
				.param(numeroId).param(waMsgId).param(agora()).update() > 0;
	}

	/** O que a chegada de um evento de mensagem decidiu (spec F3, D16): tratar (já com a tentativa contada) ou ignorar. */
	public record Chegada(boolean tratar, int tentativas, boolean suspenso) {

		static final Chegada IGNORAR = new Chegada(false, 0, false);
	}

	/**
	 * A chegada de um {@code messages.upsert} com {@code key.id}: grava na caixa de entrada ({@code recebido}, com o corpo, tentativa 1) e manda tratar.
	 * Já existia: {@code tratado} e {@code falhou} são ignorados, {@code recebido} recente também (outro tratamento em curso); {@code recebido}
	 * vencido é tomado por compare-and-set (reentrega e reprocesso ao mesmo tempo: só um toma) e tratado de novo, ou vira {@code falhou} se
	 * esgotou as tentativas.
	 */
	public Chegada receberEvento(long numeroId, String waMsgId, String corpo, Duration prazo, int maxTentativas, boolean suspenso) {
		String momento = agora();
		int inseriu = jdbc.sql("INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em, estado, corpo, tentativas, tentativa_em, suspenso) "
				+ "VALUES (?, ?, ?, 'recebido', CAST(? AS jsonb), 1, ?, ?) ON CONFLICT(numero_id, wa_msg_id) DO NOTHING")
				.param(numeroId).param(waMsgId).param(momento).param(corpo).param(momento).param(suspenso).update();
		if (inseriu > 0) {
			return new Chegada(true, 1, suspenso);
		}
		// Reentrega de evento já na caixa: vale a marca gravada na chegada OU a de agora (D14: a suspensão não vira resposta retroativa)
		var tomada = tomarVencido(numeroId, waMsgId, prazo, maxTentativas);
		return tomada.tentativa() > 0 ? new Chegada(true, tomada.tentativa(), tomada.suspenso() || suspenso) : Chegada.IGNORAR;
	}

	/** O que a tomada devolve: a tentativa (0 = não tomou) e a marca de suspenso gravada com o evento. */
	public record Tomada(int tentativa, boolean suspenso) {

		static final Tomada NENHUMA = new Tomada(0, false);
	}

	/**
	 * Toma o evento {@code recebido} cuja última tentativa passou do prazo: um único UPDATE condicionado ao que foi lido (a {@code tentativa_em}
	 * velha), então dois tomadores ao mesmo tempo não levam os dois (o segundo reavalia a condição depois do primeiro e não casa). Devolve o número
	 * da tentativa tomada (e a marca de suspenso), ou tentativa 0 (não está vencido, outro tomou, já foi tratado ou esgotou as tentativas: neste caso vira {@code falhou}).
	 */
	public Tomada tomarVencido(long numeroId, String waMsgId, Duration prazo, int maxTentativas) {
		String momento = agora();
		String limite = LocalDateTime.now(relogio).minus(prazo).format(SEGUNDOS);
		Tomada tomada = jdbc.sql("UPDATE webhook_evento SET tentativas = tentativas + 1, tentativa_em = ? "
				+ "WHERE numero_id = ? AND wa_msg_id = ? AND estado = 'recebido' AND tentativa_em < ? AND tentativas < ? "
				+ "RETURNING tentativas, suspenso")
				.param(momento).param(numeroId).param(waMsgId).param(limite).param(maxTentativas)
								.query((rs, i) -> new Tomada(rs.getInt("tentativas"), rs.getBoolean("suspenso"))).optional().orElse(null);
		if (tomada != null) {
			return tomada;
		}
		int esgotados = jdbc.sql("UPDATE webhook_evento SET estado = 'falhou' "
				+ "WHERE numero_id = ? AND wa_msg_id = ? AND estado = 'recebido' AND tentativa_em < ? AND tentativas >= ?")
				.param(numeroId).param(waMsgId).param(limite).param(maxTentativas).update();
		if (esgotados > 0) {
			log.error("Evento {} do número {} esgotou as {} tentativas: marcado como falhou (não será mais tratado)", waMsgId, numeroId,
					maxTentativas);
		}
		return Tomada.NENHUMA;
	}

	/** Um evento {@code recebido} vencido, com o corpo guardado na chegada (só o reprocesso lê). */
	public record Vencido(long numeroId, String waMsgId, String corpo, boolean suspenso) {
	}

	/** Os {@code recebido} do cliente do contexto cuja última tentativa passou do prazo, do mais antigo ao mais novo. */
	public List<Vencido> vencidos(Duration prazo, int limite) {
		String corte = LocalDateTime.now(relogio).minus(prazo).format(SEGUNDOS);
		return jdbc.sql("SELECT numero_id, wa_msg_id, CAST(corpo AS text) AS corpo, suspenso FROM webhook_evento "
				+ "WHERE estado = 'recebido' AND tentativa_em < ? ORDER BY tentativa_em, wa_msg_id LIMIT ?")
				.param(corte).param(limite)
				.query((rs, i) -> new Vencido(rs.getLong("numero_id"), rs.getString("wa_msg_id"), rs.getString("corpo"), rs.getBoolean("suspenso"))).list();
	}

	/**
	 * Devolve a tentativa gasta quando o desligamento a cortou: uma a menos e a vez de volta ({@code tentativa_em = recebido_em}, já vencida), para
	 * a próxima volta do reprocesso tomá-lo. Só se ainda é a tentativa em curso.
	 */
	public void devolverTentativa(long numeroId, String waMsgId, int tentativa) {
		jdbc.sql("UPDATE webhook_evento SET tentativas = tentativas - 1, tentativa_em = recebido_em "
				+ "WHERE numero_id = ? AND wa_msg_id = ? AND estado = 'recebido' AND tentativas = ? AND tentativas > 0")
				.param(numeroId).param(waMsgId).param(tentativa).update();
	}

	/** O evento terminou (também quando o tratamento decidiu ignorá-lo): fica {@code tratado} e o corpo, com conteúdo de conversa, some. */
	public void marcarTratado(long numeroId, String waMsgId) {
		jdbc.sql("UPDATE webhook_evento SET estado = 'tratado', corpo = NULL WHERE numero_id = ? AND wa_msg_id = ? AND estado = 'recebido'")
				.param(numeroId).param(waMsgId).update();
	}

	/**
	 * A última tentativa falhou: o evento não é mais tomado. O corpo fica (até o expurgo de 7 dias) para quem precisar entender a falha; nunca vai
	 * para o log.
	 */
	public void marcarFalha(long numeroId, String waMsgId) {
		jdbc.sql("UPDATE webhook_evento SET estado = 'falhou' WHERE numero_id = ? AND wa_msg_id = ? AND estado = 'recebido'")
				.param(numeroId).param(waMsgId).update();
	}

	/**
	 * Num reprocesso do PESSOAL (D17): a conversa já tem uma resposta enviada depois de o evento chegar? A garantia 8 grava {@code mensagem_enviada}
	 * antes de soltar o lock, então qualquer resposta que saiu está lá.
	 */
	public boolean respostaJaEnviada(long numeroId, String waMsgId, long conversaId) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM mensagem_enviada m JOIN webhook_evento e ON e.numero_id = ? AND e.wa_msg_id = ? "
				+ "WHERE m.conversa_id = ? AND m.enviada_em >= e.recebido_em)")
				.param(numeroId).param(waMsgId).param(conversaId).query(Boolean.class).single();
	}

	public boolean foiEnviadaPeloBot(long numeroId, String waMsgId) {
		return jdbc.sql("SELECT count(*) FROM mensagem_enviada WHERE numero_id = ? AND wa_msg_id = ?")
				.param(numeroId).param(waMsgId).query(Long.class).single() > 0;
	}

	/** O key.id é o mesmo em todos os aparelhos: se algum número do bot enviou, é o bot falando consigo mesmo. */
	public boolean enviadaPorAlgumNumero(String waMsgId) {
		return jdbc.sql("SELECT count(*) FROM mensagem_enviada WHERE wa_msg_id = ? LIMIT 1").param(waMsgId)
				.query(Long.class).single() > 0;
	}

	/** O id da conversa do número com o jid (garantia 3: nunca só pelo jid). */
	public Optional<Long> conversaPorJid(long numeroId, String jid) {
		return jdbc.sql("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?").param(numeroId).param(jid)
				.query(Long.class).optional();
	}

	/** Se o número tem destino padrão, a pendente já nasce com ele (autorizar basta). */
	public void registrarPendente(long numeroId, String jid, String tipoJid, String apelido) {
		String momento = agora();
		jdbc.sql("INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, "
				+ "autorizada, criada_em, ultima_mensagem_em) "
				+ "SELECT ?, ?, ?, ?, n.destino_padrao_tipo, n.destino_padrao_id, n.destino_padrao_modulo, FALSE, ?, ? "
				+ "FROM numero n WHERE n.id = ? ON CONFLICT(numero_id, jid) DO NOTHING")
				.param(numeroId).param(jid).param(apelido).param(tipoJid).param(momento).param(momento).param(numeroId)
				.update();
	}

	/** Telefone e LID de todos os números cadastrados, ativos ou não, na forma de Jids.identidade. */
	public Set<String> idsDeTodosOsNumeros() {
		Set<String> ids = new HashSet<>();
		jdbc.sql("SELECT telefone, bot_lid FROM numero").query((rs, i) -> new String[]{rs.getString(1), rs.getString(2)})
				.list()
				.forEach(n -> {
					String telefone = Telefones.soDigitos(n[0]);
					String doTelefone = telefone.isEmpty() ? null : Jids.identidade(telefone + "@s.whatsapp.net");
					String doLid = Jids.identidade(Lids.normalizarLid(n[1]));
					if (doTelefone != null) {
						ids.add(doTelefone);
					}
					if (doLid != null) {
						ids.add(doLid);
					}
				});
		return ids;
	}
}
