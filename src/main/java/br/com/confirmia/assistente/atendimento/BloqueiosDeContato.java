package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.util.List;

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

	/** Bloqueia (ou atualiza o motivo). A conversa do contato no número, se existir, vai para 'silenciada'. */
	public Bloqueio bloquear(long numeroId, String jid, String motivo) {
		estado.emTransacao(() -> {
			jdbc.sql("INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (?, ?, ?, ?) "
					+ "ON CONFLICT(numero_id, jid) DO UPDATE SET motivo = excluded.motivo")
					.params(numeroId, jid, motivo, Tempo.agora(relogio)).update();
			ConversaDoModulo conversa = conversaDoAtendimento(numeroId, jid);
			if (conversa != null) {
				estado.garantirLinha(conversa);
				EstadoDaConversa.LinhaDeEstado atual = estado.linha(conversa.id());
				if (!"silenciada".equals(atual.estado())) {
					estado.trocarEstado(conversa.id(), atual.estado(), "silenciada", "bloqueado", "bloqueio", null);
				}
			}
		});
		return jdbc.sql("SELECT numero_id, jid, motivo, criado_em FROM bloqueio_contato WHERE numero_id = ? AND jid = ?")
				.params(numeroId, jid)
				.query((rs, i) -> new Bloqueio(rs.getLong("numero_id"), rs.getString("jid"), rs.getString("motivo"),
						rs.getString("criado_em")))
				.single();
	}

	/**
	 * Tira o bloqueio. A conversa silenciada vai para 'humano', nunca direto para 'ia': quem decide devolver à IA é o atendente.
	 * False se não havia bloqueio.
	 */
	public boolean desbloquear(long numeroId, String jid) {
		return estado.emTransacao(() -> {
			int apagados = jdbc.sql("DELETE FROM bloqueio_contato WHERE numero_id = ? AND jid = ?").params(numeroId, jid)
					.update();
			if (apagados == 0) {
				return false;
			}
			ConversaDoModulo conversa = conversaDoAtendimento(numeroId, jid);
			EstadoDaConversa.LinhaDeEstado atual = conversa == null ? null : estado.linha(conversa.id());
			if (atual != null && "silenciada".equals(atual.estado())) {
				estado.trocarEstado(conversa.id(), "silenciada", "humano", "desbloqueado", "bloqueio", null);
			}
			return true;
		});
	}
}
