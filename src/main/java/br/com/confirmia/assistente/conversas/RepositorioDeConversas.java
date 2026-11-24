package br.com.confirmia.assistente.conversas;

import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.numeros.banco.Destino;

/**
 * A conversa e o que o painel edita nela: leitura, upsert do cadastro, destino, limpar contexto, resumo, fatos, perfil e a página de
 * mensagens. A janela, a busca e a extração do cérebro estão em {@link RepositorioDoHistorico} e os lembretes em
 * {@link RepositorioDeLembretes}. Toda leitura e escrita de mensagem, fato, perfil e resumo filtra por {@code conversa_id}, nunca só
 * por jid.
 */
@Component
public class RepositorioDeConversas {

	/** O cadastro decide 201 ou 200 e faz o upsert num passo só: dois POST do mesmo jid dão um 201 e um 200 (D10). */
	private static final ReentrantLock CADASTRO = new ReentrantLock();

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final TransactionTemplate transacao;
	private final ObjectProvider<GanchoDoCadastro> ganchoDoCadastro;

	RepositorioDeConversas(JdbcClient jdbc, Clock relogio, TransactionTemplate transacao,
			ObjectProvider<GanchoDoCadastro> ganchoDoCadastro) {
		this.ganchoDoCadastro = ganchoDoCadastro;
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.transacao = transacao;
	}

	/** db.transacao(): comandos agrupados; com o pool de uma conexão, nenhuma outra thread lê ou grava no meio. */
	public <T> T emTransacao(java.util.function.Supplier<T> acao) {
		return transacao.execute(status -> acao.get());
	}

	public void emTransacao(Runnable acao) {
		transacao.executeWithoutResult(status -> acao.run());
	}

	/** db.agora(): hora local, sem fuso, em segundos. */
	private String agora() {
		return AgoraDoBanco.agora(relogio);
	}

	private static Map<String, Object> linha(ResultSet rs, int n) throws SQLException {
		ResultSetMetaData colunas = rs.getMetaData();
		var saida = new LinkedHashMap<String, Object>();
		for (int i = 1; i <= colunas.getColumnCount(); i++) {
			saida.put(colunas.getColumnLabel(i), rs.getObject(i));
		}
		return saida;
	}

	// --- conversa ---

	public Optional<Map<String, Object>> obter(long id) {
		return jdbc.sql("SELECT * FROM conversa WHERE id = ?").param(id).query(RepositorioDeConversas::linha).optional();
	}

	/** db.numero_principal: o id do número principal, se houver. */
	Optional<Long> numeroPrincipal() {
		return jdbc.sql("SELECT id FROM numero WHERE principal = 1").query(Long.class).optional();
	}

	boolean numeroExiste(long id) {
		return jdbc.sql("SELECT count(*) FROM numero WHERE id = ?").param(id).query(Long.class).single() > 0;
	}

	record Cadastro(long id, boolean existia) {
	}

	/**
	 * Cadastra e autoriza um jid num número; se já existe (ex.: pendente), atualiza. Mantém criada_em, tipo_jid e o apelido antigo se o
	 * novo é null. Atômico (spec 18b, D11): numa transação com o lock de escrita desde o primeiro comando (o BEGIN IMMEDIATE do
	 * db.transacao), e o 201 ou 200 vem do próprio upsert: um webhook do mesmo jid que grave a conversa antes dele dá 200.
	 */
	Cadastro cadastrar(long numeroId, String jid, String apelido, Destino destino, boolean autorizada, boolean responderSempre) {
		CADASTRO.lock();
		try {
			return emTransacao(() -> {
				// Um DELETE que não apaga nada já pede o lock de escrita (o BEGIN do JDBC é deferido): ninguém grava entre aqui e o upsert
				jdbc.sql("DELETE FROM conversa WHERE 0").update();
				ganchoDoCadastro.ifAvailable(gancho -> gancho.aposALeitura(numeroId, jid));
				int nova = jdbc.sql("INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, "
						+ "autorizada, responder_sempre, criada_em) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT(numero_id, jid) DO NOTHING")
						.params(numeroId, jid, apelido, jid.endsWith("@g.us") ? "grupo" : "individual", destino.tipo(), destino.id(),
								destino.modulo(), autorizada ? 1 : 0, responderSempre ? 1 : 0, agora())
						.update();
				if (nova == 0) {
					jdbc.sql("UPDATE conversa SET apelido = coalesce(?, apelido), destino_tipo = ?, destino_id = ?, destino_modulo = ?, "
							+ "autorizada = ?, responder_sempre = ? WHERE numero_id = ? AND jid = ?")
							.params(apelido, destino.tipo(), destino.id(), destino.modulo(), autorizada ? 1 : 0, responderSempre ? 1 : 0, numeroId,
									jid)
							.update();
				}
				return new Cadastro(idPorJid(numeroId, jid).orElseThrow(), nova == 0);
			});
		}
		finally {
			CADASTRO.unlock();
		}
	}

	private Optional<Long> idPorJid(long numeroId, String jid) {
		return jdbc.sql("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?").params(numeroId, jid).query(Long.class)
				.optional();
	}

	/** Muda só as colunas dadas; os nomes vêm do código, nunca do usuário. */
	void atualizar(long id, Map<String, Object> campos) {
		if (campos.isEmpty()) {
			return;
		}
		var atribuicoes = new ArrayList<String>();
		campos.keySet().forEach(nome -> atribuicoes.add(nome + " = ?"));
		var sql = jdbc.sql("UPDATE conversa SET " + String.join(", ", atribuicoes) + " WHERE id = ?");
		for (Object valor : campos.values()) {
			sql = sql.param(valor);
		}
		sql.param(id).update();
	}

	void mudarDestino(long id, Destino destino) {
		jdbc.sql("UPDATE conversa SET destino_tipo = ?, destino_id = ?, destino_modulo = ? WHERE id = ?")
				.params(destino.tipo(), destino.id(), destino.modulo(), id).update();
	}

	/** O que a cascata do schema leva (mensagens, fatos, perfil, lembretes, atendimento_*) sai junto; o uso fica. */
	void excluir(long id) {
		jdbc.sql("DELETE FROM conversa WHERE id = ?").param(id).update();
	}

	/** LIMPAR: o agente recomeça do zero, sem resumo, mas as mensagens continuam no banco. */
	public void limparContexto(long id) {
		jdbc.sql("UPDATE conversa SET contexto_desde_id = (SELECT coalesce(max(id), 0) FROM mensagem WHERE conversa_id = ?), "
				+ "janela_desde_id = 0, resumo = NULL, resumo_atualizado_em = NULL, resumo_versao = resumo_versao + 1 "
				+ "WHERE id = ?").params(id, id).update();
	}

	public void gravarResumo(long id, String resumo) {
		jdbc.sql("UPDATE conversa SET resumo = ?, resumo_atualizado_em = ?, resumo_versao = resumo_versao + 1 WHERE id = ?")
				.params(resumo, resumo != null ? agora() : null, id).update();
	}

	// --- mensagens ---

	List<Map<String, Object>> mensagens(long conversaId, long antesDe, int limite) {
		return jdbc.sql("SELECT * FROM mensagem WHERE conversa_id = ? AND id < ? ORDER BY id DESC LIMIT ?")
				.params(conversaId, antesDe, limite).query(RepositorioDeConversas::linha).list();
	}

	// --- fatos e perfil ---

	public List<Map<String, Object>> fatos(long conversaId) {
		return jdbc.sql("SELECT * FROM fato WHERE conversa_id = ? ORDER BY id").param(conversaId)
				.query(RepositorioDeConversas::linha).list();
	}

	public Map<String, Object> adicionarFato(long conversaId, String texto) {
		return adicionarFato(conversaId, texto, "manual");
	}

	/** db.adicionar_fato: {@code origem} é 'manual' (ANOTAR e painel) ou 'auto' (a extração do Haiku). */
	public Map<String, Object> adicionarFato(long conversaId, String texto, String origem) {
		long id = jdbc.sql("INSERT INTO fato (conversa_id, jid, texto, origem, criado_em) "
				+ "VALUES (?, (SELECT jid FROM conversa WHERE id = ?), ?, ?, ?) RETURNING id")
				.params(conversaId, conversaId, texto, origem, agora()).query(Long.class).single();
		return jdbc.sql("SELECT * FROM fato WHERE id = ?").param(id).query(RepositorioDeConversas::linha).single();
	}

	/** Exige conversa_id e id juntos: fato de outra conversa não sai. */
	public boolean apagarFato(long conversaId, long id) {
		return jdbc.sql("DELETE FROM fato WHERE conversa_id = ? AND id = ?").params(conversaId, id).update() > 0;
	}

	public Optional<Map<String, Object>> perfil(long conversaId) {
		return jdbc.sql("SELECT * FROM perfil WHERE conversa_id = ?").param(conversaId).query(RepositorioDeConversas::linha)
				.optional();
	}

	Map<String, Object> gravarPerfil(long conversaId, String conteudoMd) {
		jdbc.sql("INSERT INTO perfil (conversa_id, jid, conteudo_md, atualizado_em) "
				+ "VALUES (?, (SELECT jid FROM conversa WHERE id = ?), ?, ?) ON CONFLICT(conversa_id) DO UPDATE SET "
				+ "conteudo_md = excluded.conteudo_md, atualizado_em = excluded.atualizado_em")
				.params(conversaId, conversaId, conteudoMd, agora()).update();
		return perfil(conversaId).orElseThrow();
	}
}
