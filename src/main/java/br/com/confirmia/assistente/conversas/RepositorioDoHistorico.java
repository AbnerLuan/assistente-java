package br.com.confirmia.assistente.conversas;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.base.banco.SqlPortavel;

/**
 * As mensagens que o cérebro dos agentes lê e grava: janela, busca, extração de fatos e o corte depois do resumo. Tudo preso ao
 * {@code conversa_id}, nunca só ao jid.
 */
@Component
public class RepositorioDoHistorico {

	/** Do SELECT * de mensagem: o que o cérebro (janela, busca, extração e resumo) lê de cada uma. */
	public record Mensagem(long id, long conversaId, String papel, String autorJid, String autorNome, String conteudo,
			String criadoEm) {
	}

	private static final RowMapper<Mensagem> MENSAGEM = (rs, i) -> new Mensagem(rs.getLong("id"), rs.getLong("conversa_id"),
			rs.getString("papel"), rs.getString("autor_jid"), rs.getString("autor_nome"), rs.getString("conteudo"),
			rs.getString("criado_em"));
	/** Maior INTEGER do SQLite: "antes de" sem limite. */
	public static final long MAIOR_ID = Long.MAX_VALUE;
	/** A janela: depois do último LIMPAR e do último corte do resumo. */
	private static final String DEPOIS_DO_CORTE = "id > (SELECT CASE WHEN contexto_desde_id >= janela_desde_id THEN contexto_desde_id ELSE janela_desde_id END "
			+ "FROM conversa WHERE id = ?)";

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final TransactionTemplate transacao;

	RepositorioDoHistorico(JdbcClient jdbc, Clock relogio, TransactionTemplate transacao) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.transacao = transacao;
	}

	/** db.gravar_mensagem: o jid vem da conversa (a mensagem de conversa apagada falha em vez de ficar sem dono). */
	public long gravarMensagem(long conversaId, String papel, String conteudo, String autorJid, String autorNome) {
		return jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, autor_jid, autor_nome, conteudo, criado_em) "
				+ "VALUES (?, (SELECT jid FROM conversa WHERE id = ?), ?, ?, ?, ?, ?) RETURNING id")
				.params(conversaId, conversaId, papel, autorJid, autorNome, conteudo, AgoraDoBanco.agora(relogio)).query(Long.class).single();
	}

	/** db.janela: mensagens da janela atual, em ordem e começando por user. {@code teto} negativo: sem teto (consulta sem LIMIT). */
	public List<Mensagem> janela(long conversaId, int teto) {
		String sql = "SELECT * FROM mensagem WHERE conversa_id = ? AND " + DEPOIS_DO_CORTE + " ORDER BY id DESC";
		var consulta = teto < 0 ? jdbc.sql(sql).params(conversaId, conversaId) : jdbc.sql(sql + " LIMIT ?").params(conversaId, conversaId, teto);
		var linhas = new ArrayList<>(consulta.query(MENSAGEM).list());
		java.util.Collections.reverse(linhas);
		while (!linhas.isEmpty() && !"user".equals(linhas.getFirst().papel())) {
			linhas.removeFirst();
		}
		return linhas;
	}

	public long tamanhoDaJanela(long conversaId) {
		return jdbc.sql("SELECT count(*) FROM mensagem WHERE conversa_id = ? AND " + DEPOIS_DO_CORTE)
				.params(conversaId, conversaId).query(Long.class).single();
	}

	/** db.mensagem_continua: a mensagem lida antes de uma chamada demorada ainda está no banco, igual. */
	public boolean mensagemContinua(long conversaId, long mensagemId, String conteudo) {
		return jdbc.sql("SELECT 1 FROM mensagem WHERE id = ? AND conversa_id = ? AND conteudo = ?")
				.params(mensagemId, conversaId, conteudo).query(Integer.class).optional().isPresent();
	}

	/** db.buscar_mensagens: depois do último LIMPAR e antes de {@code antesDe}, com todos os termos, as mais novas primeiro. */
	public List<Mensagem> buscarMensagens(long conversaId, List<String> termos, long antesDe, int limite) {
		// O PostgreSQL não guarda NUL em texto: um termo com NUL não casa com nada (e o parâmetro com NUL daria erro)
		if (termos.stream().anyMatch(t -> t.indexOf('\0') >= 0)) {
			return List.of();
		}
		var sql = new StringBuilder("SELECT * FROM mensagem WHERE conversa_id = ? "
				+ "AND id > (SELECT contexto_desde_id FROM conversa WHERE id = ?) AND id < ?");
		termos.forEach(t -> sql.append(" AND " + SqlPortavel.semAcento("conteudo") + " LIKE " + SqlPortavel.contemSemAcento("?") + " ESCAPE '\\'"));
		sql.append(" ORDER BY id DESC LIMIT ?");
		var consulta = jdbc.sql(sql.toString()).param(conversaId).param(conversaId).param(antesDe);
		for (String termo : termos) {
			consulta = consulta.param(termo);
		}
		return consulta.param(limite).query(MENSAGEM).list();
	}

	/**
	 * db.separar_para_extracao: se já entraram {@code minimo} mensagens desde a última extração, marca como extraídas e devolve
	 * as últimas {@code maximo} delas; senão, lista vazia.
	 */
	public List<Mensagem> separarParaExtracao(long conversaId, int minimo, int maximo) {
		return transacao.execute(status -> {
			var linhas = jdbc.sql("SELECT * FROM mensagem WHERE conversa_id = ? "
					+ "AND id > (SELECT extraido_ate_id FROM conversa WHERE id = ?) ORDER BY id")
					.params(conversaId, conversaId).query(MENSAGEM).list();
			if (linhas.size() < minimo) {
				return List.<Mensagem>of();
			}
			jdbc.sql("UPDATE conversa SET extraido_ate_id = ? WHERE id = ?").params(linhas.getLast().id(), conversaId).update();
			return linhas.subList(Math.max(0, linhas.size() - maximo), linhas.size());
		});
	}

	/** O corte da janela depois do resumo: a próxima janela começa depois desta mensagem. */
	public void avancarJanela(long conversaId, long ultimoQueSai) {
		jdbc.sql("UPDATE conversa SET janela_desde_id = ? WHERE id = ?").params(ultimoQueSai, conversaId).update();
	}
}
