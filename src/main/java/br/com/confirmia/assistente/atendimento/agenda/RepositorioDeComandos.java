package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.OptionalLong;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O registro dos comandos da equipe no grupo (AG7, DG7.3): {@code agenda_comando}, sem o texto e sem o participante. A inserção é {@code ON CONFLICT DO NOTHING} pela chave {@code (número, wa_msg_id)}: só
 * quem inseriu segue (garantia 6). A resposta é reservada ({@code enviando}) antes do envio e nunca refeita.
 */
@Component
@NoPerfilAtendimento
class RepositorioDeComandos {

	/** Um comando em aberto (sem {@code concluido_em}) para a recuperação da subida. */
	record Aberto(long id, long numeroId, String grupoJid, @Nullable String resposta, Instant criadoEm) {
	}

	private final JdbcClient jdbc;

	RepositorioDeComandos(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	private static OffsetDateTime ts(Instant i) {
		return OffsetDateTime.ofInstant(i, ZoneOffset.UTC);
	}

	/** O id do comando novo; vazio se a mensagem já tinha linha (reprocesso do webhook ou outro número no mesmo grupo). */
	OptionalLong abrir(long numeroId, String grupoJid, String waMsgId, Instant agora) {
		Long id = jdbc.sql("INSERT INTO agenda_comando (numero_id, grupo_jid, wa_msg_id, criado_em) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING RETURNING id")
				.params(numeroId, grupoJid, waMsgId, ts(agora)).query(Long.class).optional().orElse(null);
		return id == null ? OptionalLong.empty() : OptionalLong.of(id);
	}

	/** Os comandos do grupo na última hora (o de agora incluso). */
	long naUltimaHora(long numeroId, String grupoJid, Instant agora) {
		return jdbc.sql("SELECT count(*) FROM agenda_comando WHERE numero_id = ? AND grupo_jid = ? AND criado_em > ?")
				.params(numeroId, grupoJid, ts(agora.minus(Duration.ofHours(1)))).query(Long.class).single();
	}

	/** Algum comando do grupo, na última hora, já recebeu o aviso de limite (resposta reservada)? */
	boolean limiteJaAvisado(long numeroId, String grupoJid, Instant agora) {
		return jdbc.sql(
				"SELECT EXISTS (SELECT 1 FROM agenda_comando WHERE numero_id = ? AND grupo_jid = ? AND criado_em > ? AND desfecho = 'limite' AND resposta IS NOT NULL)")
				.params(numeroId, grupoJid, ts(agora.minus(Duration.ofHours(1)))).query(Boolean.class).single();
	}

	/** A mensagem {@code citadaWaMsgId} é uma pergunta nossa registrada nos últimos 30 minutos neste grupo? */
	boolean perguntaRecente(long numeroId, String grupoJid, String citadaWaMsgId, Instant agora) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM agenda_comando WHERE numero_id = ? AND grupo_jid = ? AND pergunta_wa_msg_id = ? AND criado_em > ?)")
				.params(numeroId, grupoJid, citadaWaMsgId, ts(agora.minus(Duration.ofMinutes(30)))).query(Boolean.class).single();
	}

	/** Reserva a resposta (no máximo uma por comando): verdadeiro só para quem reservou. */
	boolean reservarResposta(long id) {
		return jdbc.sql("UPDATE agenda_comando SET resposta = 'enviando' WHERE id = ? AND resposta IS NULL").param(id).update() > 0;
	}

	/** A resposta saiu; {@code perguntaWaMsgId} é o id dela quando era uma pergunta (a equipe a cita para responder, DG7.5). */
	void respostaEnviada(long id, @Nullable String perguntaWaMsgId) {
		jdbc.sql("UPDATE agenda_comando SET resposta = 'enviada', pergunta_wa_msg_id = ? WHERE id = ?").params(java.util.Arrays.asList(perguntaWaMsgId, id))
				.update();
	}

	void concluir(long id, String desfecho, int voltas, double custoUsd, Instant agora) {
		jdbc.sql("UPDATE agenda_comando SET desfecho = coalesce(desfecho, ?), voltas = ?, custo_usd = ?, concluido_em = coalesce(concluido_em, ?) WHERE id = ?")
				.params(desfecho, voltas, custoUsd, ts(agora), id).update();
	}

	/** Só o desfecho, sem concluir (a recuperação marca e conclui depois). */
	void desfecho(long id, String desfecho) {
		jdbc.sql("UPDATE agenda_comando SET desfecho = coalesce(desfecho, ?) WHERE id = ?").params(desfecho, id).update();
	}

	List<Aberto> abertos(Instant antesDe) {
		return jdbc.sql("SELECT id, numero_id, grupo_jid, resposta, criado_em FROM agenda_comando WHERE concluido_em IS NULL AND criado_em < ? ORDER BY id")
				.param(ts(antesDe)).query((rs, i) -> new Aberto(rs.getLong("id"), rs.getLong("numero_id"), rs.getString("grupo_jid"), rs.getString("resposta"),
						rs.getObject("criado_em", OffsetDateTime.class).toInstant()))
				.list();
	}
}
