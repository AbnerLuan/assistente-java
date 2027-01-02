package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * As propostas e os envios de recado (spec AGD, DAGD.8 a DAGD.12): {@code agenda_recado} e {@code agenda_recado_item}. O texto só existe com o recado {@code aberta} ou {@code enviando}; toda saída
 * desses estados o apaga. O item guarda ids e estado, nunca nome nem telefone.
 */
@Component
@NoPerfilAtendimento
class RepositorioDeRecados {

	/** Um compromisso que entra no recado, com o horário que ele tinha na proposta. */
	record ItemNovo(long compromissoId, long conversaId, Instant inicio) {
	}

	record Recado(long id, long numeroId, String canalJid, String tipo, @Nullable String texto, @Nullable String propostaWaMsgId, @Nullable String pedidaPor,
			Instant expiraEm) {
	}

	record Item(long id, long compromissoId, long conversaId, Instant inicio, String estado, @Nullable String motivo) {
	}

	private static final String COLUNAS = "SELECT id, numero_id, canal_jid, tipo, texto, proposta_wa_msg_id, pedida_por, expira_em FROM agenda_recado ";

	private final JdbcClient jdbc;
	private final TransactionTemplate transacao;

	RepositorioDeRecados(JdbcClient jdbc, TransactionTemplate transacao) {
		this.jdbc = jdbc;
		this.transacao = transacao;
	}

	private static OffsetDateTime ts(Instant i) {
		return OffsetDateTime.ofInstant(i, ZoneOffset.UTC);
	}

	private List<Recado> recados(String onde, Object... parametros) {
		return jdbc.sql(COLUNAS + onde).params(parametros)
				.query((rs, i) -> new Recado(rs.getLong("id"), rs.getLong("numero_id"), rs.getString("canal_jid"), rs.getString("tipo"), rs.getString("texto"),
						rs.getString("proposta_wa_msg_id"), rs.getString("pedida_por"), rs.getObject("expira_em", OffsetDateTime.class).toInstant()))
				.list();
	}

	/** Grava a proposta já mostrada no canal, descartando a que estivesse aberta. */
	void gravar(long numeroId, String canalJid, String tipo, String texto, List<ItemNovo> itens, @Nullable String waMsgId, @Nullable String pedidaPor,
			Instant agora, Instant expiraEm) {
		transacao.executeWithoutResult(s -> {
			descartar(numeroId, canalJid, agora);
			long id = jdbc.sql("INSERT INTO agenda_recado (numero_id, canal_jid, tipo, texto, proposta_wa_msg_id, pedida_por, criado_em, expira_em) "
					+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id")
					.params(java.util.Arrays.asList(numeroId, canalJid, tipo, texto, waMsgId, pedidaPor, ts(agora), ts(expiraEm))).query(Long.class).single();
			for (ItemNovo item : itens) {
				jdbc.sql("INSERT INTO agenda_recado_item (recado_id, compromisso_id, conversa_id, inicio) VALUES (?, ?, ?, ?)")
						.params(id, item.compromissoId(), item.conversaId(), ts(item.inicio())).update();
			}
		});
	}

	/** A proposta aberta e ainda válida do canal. */
	Optional<Recado> aberta(long numeroId, String canalJid, Instant agora) {
		return recados("WHERE numero_id = ? AND canal_jid = ? AND estado = 'aberta' AND expira_em > ? ORDER BY id DESC LIMIT 1", numeroId, canalJid, ts(agora))
				.stream().findFirst();
	}

	/** Descarta a proposta aberta do canal (recusada ou substituída). */
	void descartar(long numeroId, String canalJid, Instant agora) {
		jdbc.sql(
				"UPDATE agenda_recado SET estado = 'cancelada', texto = NULL, pedida_por = NULL, concluido_em = ? WHERE numero_id = ? AND canal_jid = ? AND estado = 'aberta'")
				.params(ts(agora), numeroId, canalJid).update();
	}

	void vencer(Instant agora) {
		jdbc.sql("UPDATE agenda_recado SET estado = 'vencida', texto = NULL, pedida_por = NULL, concluido_em = ? WHERE estado = 'aberta' AND expira_em <= ?")
				.params(ts(agora), ts(agora)).update();
	}

	/** Passa a proposta para o envio: verdadeiro só para quem passou. */
	boolean iniciarEnvio(long id) {
		return jdbc.sql("UPDATE agenda_recado SET estado = 'enviando', pedida_por = NULL WHERE id = ? AND estado = 'aberta'").param(id).update() > 0;
	}

	List<Recado> enviando() {
		return recados("WHERE estado = 'enviando' ORDER BY id");
	}

	List<Item> itens(long recadoId) {
		return jdbc.sql("SELECT id, compromisso_id, conversa_id, inicio, estado, motivo FROM agenda_recado_item WHERE recado_id = ? ORDER BY inicio, id")
				.param(recadoId)
				.query((rs, i) -> new Item(rs.getLong("id"), rs.getLong("compromisso_id"), rs.getLong("conversa_id"),
						rs.getObject("inicio", OffsetDateTime.class).toInstant(), rs.getString("estado"), rs.getString("motivo")))
				.list();
	}

	/** Reserva o destinatário antes do envio (no máximo uma vez): verdadeiro só para quem reservou. */
	boolean reservar(long recadoId, long conversaId, Instant agora) {
		return jdbc.sql("UPDATE agenda_recado_item SET estado = 'enviando', reservada_em = ? WHERE recado_id = ? AND conversa_id = ? AND estado = 'pendente'")
				.params(ts(agora), recadoId, conversaId).update() > 0;
	}

	/** O desfecho do destinatário (todos os compromissos dele no recado). */
	void concluirPessoa(long recadoId, long conversaId, String estado, @Nullable String motivo) {
		jdbc.sql("UPDATE agenda_recado_item SET estado = ?, motivo = ? WHERE recado_id = ? AND conversa_id = ? AND estado IN ('pendente', 'enviando')")
				.params(java.util.Arrays.asList(estado, motivo, recadoId, conversaId)).update();
	}

	/** Depois de uma queda: o que estava saindo é incerto e o que não foi reservado não sai mais. */
	void interromper(long recadoId) {
		jdbc.sql("UPDATE agenda_recado_item SET estado = 'incerta' WHERE recado_id = ? AND estado = 'enviando'").param(recadoId).update();
		jdbc.sql("UPDATE agenda_recado_item SET estado = 'pulada', motivo = 'interrompido' WHERE recado_id = ? AND estado = 'pendente'").param(recadoId)
				.update();
	}

	/** Encerra o envio, apaga o texto e reserva o relatório: verdadeiro só para quem deve mandá-lo. */
	boolean concluir(long id, Instant agora) {
		return jdbc.sql(
				"UPDATE agenda_recado SET estado = 'concluida', texto = NULL, relatorio = 'enviando', concluido_em = ? WHERE id = ? AND estado = 'enviando'")
				.params(ts(agora), id).update() > 0;
	}

	void relatorioEnviado(long id) {
		jdbc.sql("UPDATE agenda_recado SET relatorio = 'enviada' WHERE id = ?").param(id).update();
	}
}
