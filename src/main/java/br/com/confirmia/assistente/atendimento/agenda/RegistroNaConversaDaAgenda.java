package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O que a agenda deixa na conversa (AG4, DG4.17): a linha de {@code proximo_passo} da marcação da IA (chave {@code (conversa, wa_msg_id)}, referência {@code agenda:<compromisso>}) e o evento
 * {@code agenda} da linha do tempo ({@code dados_json} só com ids, o motivo e o horário; nunca texto do contato). Cada operação é idempotente: repetir não duplica.
 */
@Component
@NoPerfilAtendimento
class RegistroNaConversaDaAgenda {

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final TransactionTemplate transacao;

	RegistroNaConversaDaAgenda(JdbcClient jdbc, Clock relogio, TransactionTemplate transacao) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.transacao = transacao;
	}

	private static OffsetDateTime ts(Instant i) {
		return OffsetDateTime.ofInstant(i, ZoneOffset.UTC);
	}

	/** A marcação da IA vira a linha de próximo passo, com chave própria ({@code agenda:<compromisso>}): a linha que o {@code decidir} grava na mesma mensagem do contato (chave {@code wa_msg_id}) coexiste com esta. */
	void gravarMarcacao(long conversaId, long numeroId, String nome, String procedimento, String texto, String situacao, Instant inicio, long compromissoId) {
		OffsetDateTime agora = ts(relogio.instant());
		jdbc.sql(
				"INSERT INTO proximo_passo (conversa_id, numero_id, wa_msg_id, nome, procedimento, preferencia_horario, situacao, inicio, evento_id, criado_em, atualizado_em) "
						+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING")
				.params(conversaId, numeroId, "agenda:" + compromissoId, nome, procedimento, texto, situacao, ts(inicio), "agenda:" + compromissoId, agora,
						agora)
				.update();
	}

	/** Atualiza a linha do compromisso (se há): a situação e, se vier, o horário e o texto dele. */
	void atualizar(long compromissoId, String situacao, @Nullable Instant inicio, @Nullable String texto) {
		OffsetDateTime agora = ts(relogio.instant());
		jdbc.sql(
				"UPDATE proximo_passo SET situacao = ?, inicio = COALESCE(?, inicio), preferencia_horario = COALESCE(?, preferencia_horario), atualizado_em = ? "
						+ "WHERE evento_id = ?")
				.params(java.util.Arrays.asList(situacao, inicio == null ? null : ts(inicio), texto, agora, "agenda:" + compromissoId)).update();
	}

	/** O evento {@code agenda} da linha do tempo, uma vez por evento da agenda. */
	void linhaDoTempo(long conversaId, long eventoId, long compromissoId, String acao, String origem, Instant inicio) {
		transacao.executeWithoutResult(status -> {
			jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended('agenda_efeito:' || app_cliente_atual() || ':' || ?::text, 0))").param(eventoId).query()
					.singleRow();
			boolean ja = jdbc.sql("SELECT count(*) FROM atendimento_evento WHERE conversa_id = ? AND tipo = 'agenda' AND dados_json ->> 'evento_id' = ?")
					.params(conversaId, Long.toString(eventoId)).query(Long.class).single() > 0;
			if (ja) {
				return;
			}
			String dados = "{\"acao\":\"" + acao + "\",\"compromisso_id\":" + compromissoId + ",\"evento_id\":" + eventoId + ",\"inicio\":\"" + inicio + "\"}";
			jdbc.sql("INSERT INTO atendimento_evento (conversa_id, tipo, origem, dados_json, criado_em) VALUES (?, 'agenda', ?, CAST(? AS jsonb), ?)")
					.params(conversaId, origem, dados, ts(relogio.instant())).update();
		});
	}
}
