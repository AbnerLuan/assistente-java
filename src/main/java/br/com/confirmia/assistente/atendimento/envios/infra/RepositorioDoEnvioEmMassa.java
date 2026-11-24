package br.com.confirmia.assistente.atendimento.envios.infra;

import java.time.Clock;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ConversaDoModulo;
import br.com.confirmia.assistente.atendimento.envios.ItemDoEnvio;
import br.com.confirmia.assistente.atendimento.envios.LoteDoEnvio;
import br.com.confirmia.assistente.atendimento.envios.TempoDoEnvio;
import br.com.confirmia.assistente.atendimento.envios.TrabalhadorDoEnvioEmMassa;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O SQL do trabalhador do envio em massa: o lote, o item e a conversa do par (número, jid). Um método por consulta, sem regra: quem
 * decide é o {@link TrabalhadorDoEnvioEmMassa}, que também abre cada transação (o {@code JdbcClient} participa da transação da
 * thread). Toda transição guarda o estado de origem no {@code WHERE}: nunca volta nem repete.
 */
@Component
@NoPerfilAtendimento
public class RepositorioDoEnvioEmMassa {

	/** Um item {@code enviando} que o processo deixou para trás. */
	public record Vencido(long itemId, long loteId) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;

	public RepositorioDoEnvioEmMassa(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	private String agora() {
		return TempoDoEnvio.agora(relogio);
	}

	private static LoteDoEnvio doLote(java.sql.ResultSet rs, int linha) throws java.sql.SQLException {
		return new LoteDoEnvio(rs.getLong("id"), rs.getLong("numero_id"), rs.getString("texto"), rs.getInt("intervalo_min_s"),
				rs.getInt("intervalo_max_s"), rs.getString("janela_inicio"), rs.getString("janela_fim"), rs.getString("estado"),
				rs.getString("proximo_envio_em"), rs.getLong("falhas_seguidas"));
	}

	private static ItemDoEnvio doItem(java.sql.ResultSet rs, int linha) throws java.sql.SQLException {
		return new ItemDoEnvio(rs.getLong("id"), rs.getLong("lote_id"), rs.getString("telefone"));
	}

	// --- lote ---

	@Nullable
	public LoteDoEnvio lote(long loteId) {
		return jdbc.sql("SELECT * FROM atendimento_envio_lote WHERE id = ?").param(loteId).query(RepositorioDoEnvioEmMassa::doLote)
				.optional().orElse(null);
	}

	public void pausar(long loteId, String motivo) {
		jdbc.sql("UPDATE atendimento_envio_lote SET estado = 'pausado', pausa_motivo = ?, atualizado_em = ? "
				+ "WHERE id = ? AND estado = 'em_andamento'").params(motivo, agora(), loteId).update();
	}

	public void agendar(long loteId, String quando) {
		jdbc.sql("UPDATE atendimento_envio_lote SET proximo_envio_em = ?, atualizado_em = ? WHERE id = ? AND estado = 'em_andamento'")
				.params(quando, agora(), loteId).update();
	}

	public void somarFalhaSeguida(long loteId) {
		jdbc.sql("UPDATE atendimento_envio_lote SET falhas_seguidas = falhas_seguidas + 1 WHERE id = ?").param(loteId).update();
	}

	public void zerarFalhasSeguidas(long loteId) {
		jdbc.sql("UPDATE atendimento_envio_lote SET falhas_seguidas = 0 WHERE id = ?").param(loteId).update();
	}

	public void concluirSeAcabou(long loteId) {
		String momento = agora();
		jdbc.sql("UPDATE atendimento_envio_lote SET estado = 'concluido', encerrado_em = ?, proximo_envio_em = NULL, atualizado_em = ? "
				+ "WHERE id = ? AND estado = 'em_andamento' AND NOT EXISTS (SELECT 1 FROM atendimento_envio_item WHERE lote_id = ? "
				+ "AND estado IN ('pendente','enviando'))").params(momento, momento, loteId, loteId).update();
	}

	public void pausarDesconectados() {
		jdbc.sql("UPDATE atendimento_envio_lote SET estado = 'pausado', pausa_motivo = 'numero_desconectado', "
				+ "atualizado_em = ? WHERE estado = 'em_andamento' AND numero_id IN "
				+ "(SELECT id FROM numero WHERE NOT ativo OR status = 'desconectado')").param(agora()).update();
	}

	/** Compare-and-set em {@code proximo_envio_em}: de dois trabalhadores, só um fica com o lote. */
	public boolean tomar(long loteId, String proximoEnvioEmLido, String tomadoAte) {
		return jdbc.sql("UPDATE atendimento_envio_lote SET proximo_envio_em = ?, atualizado_em = ? "
				+ "WHERE id = ? AND estado = 'em_andamento' AND proximo_envio_em = ?")
				.params(tomadoAte, agora(), loteId, proximoEnvioEmLido).update() > 0;
	}

	/** Adia o lote para {@code quando} se ninguém o mexeu desde a leitura ({@code proximo_envio_em} igual ao lido). */
	public void adiar(long loteId, String quando, String proximoEnvioEmLido) {
		jdbc.sql("UPDATE atendimento_envio_lote SET proximo_envio_em = ?, atualizado_em = ? "
				+ "WHERE id = ? AND estado = 'em_andamento' AND proximo_envio_em = ?").params(quando, agora(), loteId, proximoEnvioEmLido)
				.update();
	}

	/** Os lotes em andamento cujo momento chegou e que não têm item enviando, na ordem de vencimento. */
	public List<LoteDoEnvio> candidatos(String momento) {
		return jdbc.sql("SELECT * FROM atendimento_envio_lote l WHERE estado = 'em_andamento' AND proximo_envio_em <= ? "
				+ "AND NOT EXISTS (SELECT 1 FROM atendimento_envio_item i WHERE i.lote_id = l.id AND i.estado = 'enviando') "
				+ "ORDER BY proximo_envio_em, id").param(momento).query(RepositorioDoEnvioEmMassa::doLote).list();
	}

	// --- item ---

	/** Transição do item guardada pelo estado de origem: nunca volta nem repete. */
	public int fimDoItem(long itemId, String novo, String motivo, String de, boolean enviado) {
		String momento = agora();
		return jdbc.sql("UPDATE atendimento_envio_item SET estado = ?, motivo = ?, atualizado_em = ?, "
				+ "enviado_em = CASE WHEN ? THEN ? ELSE enviado_em END WHERE id = ? AND estado = ?")
				.params(novo, motivo, momento, enviado, momento, itemId, de).update();
	}

	public List<Vencido> vencidos(String limite) {
		return jdbc.sql("SELECT id, lote_id FROM atendimento_envio_item WHERE estado = 'enviando' AND reservado_em < ?")
				.param(limite).query((rs, i) -> new Vencido(rs.getLong("id"), rs.getLong("lote_id"))).list();
	}

	public boolean temPendente(long loteId) {
		return !jdbc.sql("SELECT 1 FROM atendimento_envio_item WHERE lote_id = ? AND estado = 'pendente' LIMIT 1").param(loteId)
				.query().listOfRows().isEmpty();
	}

	@Nullable
	public ItemDoEnvio proximoPendente(long loteId) {
		return jdbc.sql("SELECT * FROM atendimento_envio_item WHERE lote_id = ? AND estado = 'pendente' ORDER BY ordem LIMIT 1")
				.param(loteId).query(RepositorioDoEnvioEmMassa::doItem).optional().orElse(null);
	}

	@Nullable
	public Long itemEnviando(long loteId) {
		return jdbc.sql("SELECT id FROM atendimento_envio_item WHERE lote_id = ? AND estado = 'enviando'").param(loteId)
				.query(Long.class).optional().orElse(null);
	}

	public void ligarAConversa(long itemId, String jid, long conversaId) {
		jdbc.sql("UPDATE atendimento_envio_item SET jid = ?, conversa_id = ?, atualizado_em = ? WHERE id = ? AND estado = 'pendente'")
				.params(jid, conversaId, agora(), itemId).update();
	}

	/** Reserva o item para o envio ({@code pendente -> enviando}) se o lote ainda está em andamento; devolve quantas linhas mudaram. */
	public int reservar(long itemId, long loteId) {
		return jdbc.sql("UPDATE atendimento_envio_item SET estado = 'enviando', reservado_em = ?, tentativas = tentativas + 1, "
				+ "atualizado_em = ? WHERE id = ? AND estado = 'pendente' AND EXISTS "
				+ "(SELECT 1 FROM atendimento_envio_lote WHERE id = ? AND estado = 'em_andamento')")
				.params(agora(), agora(), itemId, loteId).update();
	}

	/** O envio saiu e o histórico foi gravado: o item fica {@code enviado} com a mensagem. */
	public void gravarEnviado(long itemId, Long mensagemId, String waMsgId) {
		jdbc.sql("UPDATE atendimento_envio_item SET estado = 'enviado', motivo = NULL, mensagem_id = ?, wa_msg_id = ?, "
				+ "enviado_em = ?, atualizado_em = ? WHERE id = ? AND estado = 'enviando'")
				.params(mensagemId, waMsgId, agora(), agora(), itemId).update();
	}

	public void completarWaMsgId(long itemId, String waMsgId) {
		jdbc.sql("UPDATE atendimento_envio_item SET wa_msg_id = coalesce(wa_msg_id, ?) WHERE id = ?").params(waMsgId, itemId).update();
	}

	public long tentativas(long itemId) {
		return jdbc.sql("SELECT tentativas FROM atendimento_envio_item WHERE id = ?").param(itemId).query(Long.class).single();
	}

	// --- conversa ---

	@Nullable
	public ConversaDoModulo conversaDoPar(long numeroId, String jid) {
		return jdbc.sql("SELECT id, numero_id, jid, apelido, autorizada, destino_tipo, destino_modulo FROM conversa "
				+ "WHERE numero_id = ? AND jid = ?").params(numeroId, jid)
				.query((rs, i) -> new ConversaDoModulo(rs.getLong("id"), rs.getLong("numero_id"), rs.getString("jid"),
						rs.getString("apelido"), rs.getBoolean("autorizada"), rs.getString("destino_tipo"),
						rs.getString("destino_modulo")))
				.optional().orElse(null);
	}
}
