package br.com.confirmia.assistente.atendimento.memoria;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ContatosIgnorados;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O SQL da memória do contato (spec M). Tudo roda no cliente do contexto (o RLS filtra) e por {@code conversa_id} ou {@code numero_id}: nenhuma consulta olha só o jid
 * (garantia 2). As datas entram como a hora local da instalação em texto ({@code uuuu-MM-dd'T'HH:mm:ss}), como no resto do atendimento.
 */
@Component
@NoPerfilAtendimento
class RepositorioDaMemoria {

	/** Um fato guardado. */
	record Fato(long id, String texto, String origem, String criadoEm, String atualizadoEm) {
	}

	/** O "sobre a pessoa", o resumo e até onde a extração já leu. */
	record Contato(@Nullable String nomePreferido, String sobre, String resumo, long extraidoAteMensagemId, String atualizadoEm) {
	}

	/** Uma conversa pronta para a extração. */
	record Candidata(long conversaId, long numeroId, @Nullable String apelido, String criadaEm) {
	}

	/** Uma mensagem do trecho que a extração lê. */
	record Mensagem(long id, String papel, @Nullable String conteudo) {
	}

	private final JdbcClient jdbc;
	private final ContatosIgnorados ignorados;

	RepositorioDaMemoria(JdbcClient jdbc, ContatosIgnorados ignorados) {
		this.ignorados = ignorados;
		this.jdbc = jdbc;
	}

	// --- por número ---

	boolean lembrar(long numeroId) {
		return jdbc.sql("SELECT lembrar FROM memoria_numero WHERE numero_id = ?").param(numeroId).query(Boolean.class).optional().orElse(false);
	}

	void definirLembrar(long numeroId, boolean lembrar, String agora) {
		jdbc.sql("INSERT INTO memoria_numero (numero_id, lembrar, atualizado_em) VALUES (?, ?, ?) "
				+ "ON CONFLICT(tenant_id, numero_id) DO UPDATE SET lembrar = EXCLUDED.lembrar, atualizado_em = EXCLUDED.atualizado_em")
				.params(numeroId, lembrar, agora).update();
	}

	// --- por conversa ---

	List<Fato> fatos(long conversaId) {
		return jdbc.sql("SELECT id, texto, origem, criado_em, atualizado_em FROM memoria_fato WHERE conversa_id = ? ORDER BY id").param(conversaId)
				.query((rs, i) -> new Fato(rs.getLong("id"), rs.getString("texto"), rs.getString("origem"), rs.getString("criado_em"),
						rs.getString("atualizado_em")))
				.list();
	}

	long contarFatos(long conversaId) {
		return jdbc.sql("SELECT count(*) FROM memoria_fato WHERE conversa_id = ?").param(conversaId).query(Long.class).single();
	}

	long adicionarFato(long conversaId, String texto, String origem, String agora) {
		return jdbc.sql("INSERT INTO memoria_fato (conversa_id, texto, origem, criado_em, atualizado_em) VALUES (?, ?, ?, ?, ?) RETURNING id")
				.params(conversaId, texto, origem, agora, agora).query(Long.class).single();
	}

	boolean atualizarFato(long conversaId, long fatoId, String texto, String agora) {
		return jdbc.sql("UPDATE memoria_fato SET texto = ?, atualizado_em = ? WHERE conversa_id = ? AND id = ?").params(texto, agora, conversaId, fatoId)
				.update() > 0;
	}

	boolean apagarFato(long conversaId, long fatoId) {
		return jdbc.sql("DELETE FROM memoria_fato WHERE conversa_id = ? AND id = ?").params(conversaId, fatoId).update() > 0;
	}

	/** Apaga o fato automático mais antigo (para abrir vaga a um novo); false se só há manuais. */
	boolean apagarOMaisAntigoAutomatico(long conversaId) {
		return jdbc.sql("DELETE FROM memoria_fato WHERE conversa_id = ? AND id = (SELECT min(id) FROM memoria_fato WHERE conversa_id = ? AND origem = 'auto')")
				.params(conversaId, conversaId).update() > 0;
	}

	@Nullable
	Contato contato(long conversaId) {
		return jdbc.sql("SELECT nome_preferido, sobre, resumo, extraido_ate_mensagem_id, atualizado_em FROM memoria_contato WHERE conversa_id = ?")
				.param(conversaId)
				.query((rs, i) -> new Contato(rs.getString("nome_preferido"), rs.getString("sobre"), rs.getString("resumo"),
						rs.getLong("extraido_ate_mensagem_id"), rs.getString("atualizado_em")))
				.optional().orElse(null);
	}

	long extraidoAte(long conversaId) {
		Contato c = contato(conversaId);
		return c == null ? 0 : c.extraidoAteMensagemId();
	}

	/** Grava o "sobre", o resumo e o marcador da última mensagem lida (só avança). */
	void salvarContato(long conversaId, @Nullable String nome, String sobre, String resumo, long extraidoAte, String agora) {
		jdbc.sql("INSERT INTO memoria_contato (conversa_id, nome_preferido, sobre, resumo, extraido_ate_mensagem_id, atualizado_em) VALUES (?, ?, ?, ?, ?, ?) "
				+ "ON CONFLICT(tenant_id, conversa_id) DO UPDATE SET nome_preferido = EXCLUDED.nome_preferido, sobre = EXCLUDED.sobre, resumo = EXCLUDED.resumo, "
				+ "extraido_ate_mensagem_id = greatest(memoria_contato.extraido_ate_mensagem_id, EXCLUDED.extraido_ate_mensagem_id), "
				+ "atualizado_em = EXCLUDED.atualizado_em").params(java.util.Arrays.<Object>asList(conversaId, nome, sobre, resumo, extraidoAte, agora))
				.update();
	}

	/** Só o marcador (a extração leu e não havia nada a guardar). */
	void avancarMarcador(long conversaId, long extraidoAte, String agora) {
		jdbc.sql("INSERT INTO memoria_contato (conversa_id, extraido_ate_mensagem_id, atualizado_em) VALUES (?, ?, ?) "
				+ "ON CONFLICT(tenant_id, conversa_id) DO UPDATE SET extraido_ate_mensagem_id = greatest(memoria_contato.extraido_ate_mensagem_id, EXCLUDED.extraido_ate_mensagem_id)")
				.params(conversaId, extraidoAte, agora).update();
	}

	/**
	 * Apaga tudo o que a memória tem da conversa: os fatos, o "sobre" e o resumo. Fica só o marcador da última mensagem lida (um número, nenhum dado da pessoa), para a
	 * extração não reler o histórico e recriar o que foi apagado.
	 */
	void apagarTudo(long conversaId, long ultimaMensagemId, String agora) {
		jdbc.sql("DELETE FROM memoria_fato WHERE conversa_id = ?").param(conversaId).update();
		jdbc.sql("INSERT INTO memoria_contato (conversa_id, sobre, resumo, extraido_ate_mensagem_id, atualizado_em) VALUES (?, '', '', ?, ?) "
				+ "ON CONFLICT(tenant_id, conversa_id) DO UPDATE SET nome_preferido = NULL, sobre = '', resumo = '', "
				+ "extraido_ate_mensagem_id = greatest(memoria_contato.extraido_ate_mensagem_id, EXCLUDED.extraido_ate_mensagem_id), atualizado_em = EXCLUDED.atualizado_em")
				.params(conversaId, ultimaMensagemId, agora).update();
	}

	/** O nome que o contato usa no WhatsApp (o da última mensagem dele que o traz), ou nulo. */
	@Nullable
	String nomeNoWhatsapp(long conversaId) {
		return jdbc.sql("SELECT autor_nome FROM mensagem WHERE conversa_id = ? AND papel = 'user' AND coalesce(autor_nome, '') <> '' ORDER BY id DESC LIMIT 1")
				.param(conversaId).query(String.class).optional().orElse(null);
	}

	long ultimaMensagemId(long conversaId) {
		return jdbc.sql("SELECT coalesce(max(id), 0) FROM mensagem WHERE conversa_id = ?").param(conversaId).query(Long.class).single();
	}

	// --- extração ---

	/**
	 * As conversas do atendimento de número com a memória ligada, de contato que a IA responde, com a última mensagem em {@code limiteDoSilencio} ou antes e com mensagem do
	 * contato depois do marcador da extração. As mais antigas primeiro.
	 */
	List<Candidata> candidatas(String limiteDoSilencio, int maximo) {
		return jdbc.sql("SELECT c.id, c.numero_id, c.apelido, c.criada_em FROM conversa c JOIN atendimento_conversa a ON a.conversa_id = c.id "
				+ "JOIN memoria_numero mn ON mn.numero_id = c.numero_id AND mn.lembrar WHERE c.tipo_jid = 'individual' AND c.ultima_mensagem_em <= ? AND "
				+ ContatosIgnorados.semIgnorados("c") + " AND " + ignorados.semRestritos("c")
				+ " AND EXISTS (SELECT 1 FROM mensagem m WHERE m.conversa_id = c.id AND m.papel = 'user' AND m.id > "
				+ "coalesce((SELECT k.extraido_ate_mensagem_id FROM memoria_contato k WHERE k.conversa_id = c.id), 0)) ORDER BY c.ultima_mensagem_em, c.id LIMIT ?")
				.params(limiteDoSilencio, maximo)
				.query((rs, i) -> new Candidata(rs.getLong("id"), rs.getLong("numero_id"), rs.getString("apelido"), rs.getString("criada_em"))).list();
	}

	/** As últimas {@code maximo} mensagens depois de {@code depoisDe}, da mais antiga para a mais nova. */
	List<Mensagem> mensagensDepois(long conversaId, long depoisDe, int maximo) {
		var lista = new ArrayList<>(jdbc.sql("SELECT id, papel, conteudo FROM mensagem WHERE conversa_id = ? AND id > ? ORDER BY id DESC LIMIT ?")
				.params(conversaId, depoisDe, maximo).query((rs, i) -> new Mensagem(rs.getLong("id"), rs.getString("papel"), rs.getString("conteudo"))).list());
		Collections.reverse(lista);
		return lista;
	}

	/** A conversa continua a mesma (mesmo id e a mesma criação)? Recriada depois de apagada, ela teria outro id. */
	boolean conversaContinua(long conversaId, String criadaEm) {
		return jdbc.sql("SELECT criada_em FROM conversa WHERE id = ?").param(conversaId).query(String.class).optional().map(criadaEm::equals).orElse(false);
	}

	/** O jid só vai para a linha de custo ({@code uso}); nada se lê nem se grava por ele. */
	@Nullable
	String jidDaConversa(long conversaId) {
		return jdbc.sql("SELECT jid FROM conversa WHERE id = ?").param(conversaId).query(String.class).optional().orElse(null);
	}

	@Nullable
	Long numeroDaConversa(long conversaId) {
		return jdbc.sql("SELECT numero_id FROM conversa WHERE id = ?").param(conversaId).query(Long.class).optional().orElse(null);
	}
}
