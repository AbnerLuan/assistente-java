package br.com.confirmia.assistente.webhook.infra;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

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

	/** True se o evento é novo. Um único INSERT: dois iguais ao mesmo tempo não passam os dois. */
	public boolean registrarEvento(long numeroId, String waMsgId) {
		return jdbc.sql("INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em) VALUES (?, ?, ?) "
				+ "ON CONFLICT(numero_id, wa_msg_id) DO NOTHING")
				.param(numeroId).param(waMsgId).param(agora()).update() > 0;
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
