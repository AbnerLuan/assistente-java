package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Os bloqueios de contato por número (estado.py:331-438): quem pediu para não ser atendido pela IA. O bloqueio silencia a
 * conversa do contato no número e o desbloqueio a leva para 'humano', nunca direto para 'ia'. Tudo por {@code numero_id}.
 */
@Component
@NoPerfilAtendimento
public class BloqueiosDeContato {

	/** Uma linha de {@code bloqueio_contato}. */
	public record Bloqueio(long numeroId, String jid, String motivo, String criadoEm) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final EstadoDaConversa estado;
	private final ContatosIgnorados ignorados;

	BloqueiosDeContato(JdbcClient jdbc, Clock relogio, EstadoDaConversa estado, ContatosIgnorados ignorados) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.estado = estado;
		this.ignorados = ignorados;
	}

	/** O contato está na lista "a IA não responde" deste número (spec G, G3)? Quem escreve ao contato por conta própria (envio em massa) o pula. */
	public boolean ignorado(long numeroId, String jid) {
		return ignorados.ignorado(numeroId, jid);
	}

	public boolean bloqueado(long numeroId, String jid) {
		return estado.bloqueado(numeroId, jid);
	}

	public List<Bloqueio> listarBloqueios(long numeroId) {
		return jdbc.sql("SELECT numero_id, jid, motivo, criado_em FROM bloqueio_contato WHERE numero_id = ? "
				+ "ORDER BY criado_em DESC, jid").param(numeroId)
				.query((rs, i) -> new Bloqueio(rs.getLong("numero_id"), rs.getString("jid"), rs.getString("motivo"),
						rs.getString("criado_em")))
				.list();
	}

	/** A conversa do contato no número, só se for do módulo atendimento (outro destino não é desta spec). */
	public ConversaDoModulo conversaDoAtendimento(long numeroId, String jid) {
		ConversaDoModulo conversa = estado.conversaPorJid(numeroId, jid);
		if (conversa == null || !"MODULO".equals(conversa.destinoTipo()) || !EstadoDaConversa.NOME.equals(conversa.destinoModulo())) {
			return null;
		}
		return conversa;
	}

	/**
	 * As conversas do módulo atendimento do contato no número, pela mesma chave da lista "Não é cliente" ({@link ContatosIgnorados#chaveSql}): o jid do
	 * webhook costuma vir sem o nono dígito e o bloqueio pode ter sido feito com ele (spec O, O3).
	 */
	private List<ConversaDoModulo> conversasDoContato(long numeroId, String jid) {
		List<String> jids = jdbc.sql("SELECT jid FROM conversa WHERE numero_id = ? AND " + ContatosIgnorados.chaveSql("jid") + " = "
				+ ContatosIgnorados.chaveSql("?::text") + " ORDER BY id").params(numeroId, jid).query(String.class).list();
		return jids.stream().map(forma -> conversaDoAtendimento(numeroId, forma)).filter(java.util.Objects::nonNull).toList();
	}

	/** A linha de bloqueio do contato (a forma do jid que está guardada), por qualquer forma equivalente do jid; null se não há. */
	private @Nullable String jidGuardado(long numeroId, String jid) {
		return jdbc.sql("SELECT jid FROM bloqueio_contato WHERE numero_id = ? AND " + ContatosIgnorados.chaveSql("jid") + " = "
				+ ContatosIgnorados.chaveSql("?::text") + " ORDER BY criado_em LIMIT 1").params(numeroId, jid).query(String.class).optional().orElse(null);
	}

	/**
	 * Bloqueia (ou atualiza o motivo). Com ou sem o nono dígito é o mesmo contato: se já há bloqueio na outra forma, o motivo dele é o atualizado. As conversas do contato
	 * no número vão para 'silenciada'.
	 */
	public Bloqueio bloquear(long numeroId, String jid, String motivo) {
		String guardado = estado.emTransacao(() -> {
			String existente = jidGuardado(numeroId, jid);
			String chave = existente != null ? existente : jid;
			if (existente != null) {
				jdbc.sql("UPDATE bloqueio_contato SET motivo = ? WHERE numero_id = ? AND jid = ?").params(motivo, numeroId, existente).update();
			}
			else {
				jdbc.sql("INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (?, ?, ?, ?) "
						+ "ON CONFLICT(numero_id, jid) DO UPDATE SET motivo = excluded.motivo")
						.params(numeroId, jid, motivo, Tempo.agora(relogio)).update();
			}
			for (ConversaDoModulo conversa : conversasDoContato(numeroId, jid)) {
				estado.garantirLinha(conversa);
				EstadoDaConversa.LinhaDeEstado atual = estado.linha(conversa.id());
				if (!"silenciada".equals(atual.estado())) {
					estado.trocarEstado(conversa.id(), atual.estado(), "silenciada", "bloqueado", "bloqueio", null);
				}
			}
			return chave;
		});
		return jdbc.sql("SELECT numero_id, jid, motivo, criado_em FROM bloqueio_contato WHERE numero_id = ? AND jid = ?")
				.params(numeroId, guardado)
				.query((rs, i) -> new Bloqueio(rs.getLong("numero_id"), rs.getString("jid"), rs.getString("motivo"),
						rs.getString("criado_em")))
				.single();
	}

	/**
	 * Tira o bloqueio (pela forma do jid guardada ou a equivalente, com ou sem o nono dígito). As conversas silenciadas vão para 'humano', nunca direto para 'ia':
	 * quem decide devolver à IA é o atendente. False se não havia bloqueio.
	 */
	public boolean desbloquear(long numeroId, String jid) {
		return estado.emTransacao(() -> {
			int apagados = jdbc.sql("DELETE FROM bloqueio_contato WHERE numero_id = ? AND " + ContatosIgnorados.chaveSql("jid") + " = "
					+ ContatosIgnorados.chaveSql("?::text")).params(numeroId, jid).update();
			if (apagados == 0) {
				return false;
			}
			for (ConversaDoModulo conversa : conversasDoContato(numeroId, jid)) {
				EstadoDaConversa.LinhaDeEstado atual = estado.linha(conversa.id());
				if (atual != null && "silenciada".equals(atual.estado())) {
					estado.trocarEstado(conversa.id(), "silenciada", "humano", "desbloqueado", "bloqueio", null);
				}
			}
			return true;
		});
	}
}
