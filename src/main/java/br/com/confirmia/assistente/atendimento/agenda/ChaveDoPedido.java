package br.com.confirmia.assistente.atendimento.agenda;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * A chave de idempotência do pedido (AG4, DG4.6), a mesma regra de {@code ProximosPassos.chave}: o {@code wa_msg_id} da última mensagem do contato que o pedido viu; sem ele,
 * {@code mensagem:<id>}; sem mensagem, {@code pedido:<id>}. Uma marcação por mensagem do contato.
 */
@Component
@NoPerfilAtendimento
class ChaveDoPedido {

	private record Linha(long id, @Nullable Long ultima) {
	}

	private final JdbcClient jdbc;

	ChaveDoPedido(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Pelo {@code pedido_id} (o UUID que o provedor recebe). */
	String porPedidoId(String pedidoId) {
		return daLinha(
				jdbc.sql("SELECT id, ultima_msg_cliente_id FROM atendimento_pedido WHERE pedido_id = ?").param(pedidoId).query(this::linha).optional()
						.orElse(null),
				"pedido:" + pedidoId);
	}

	/** Pelo id da linha de {@code atendimento_pedido}. */
	String porId(long pedidoDbId) {
		return daLinha(
				jdbc.sql("SELECT id, ultima_msg_cliente_id FROM atendimento_pedido WHERE id = ?").param(pedidoDbId).query(this::linha).optional().orElse(null),
				"pedido:" + pedidoDbId);
	}

	private Linha linha(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
		long ultima = rs.getLong("ultima_msg_cliente_id");
		return new Linha(rs.getLong("id"), rs.wasNull() ? null : ultima);
	}

	private String daLinha(@Nullable Linha pedido, String padrao) {
		if (pedido == null) {
			return padrao;
		}
		if (pedido.ultima() == null) {
			return "pedido:" + pedido.id();
		}
		String wa = jdbc.sql("SELECT wa_msg_id FROM mensagem WHERE id = ?").param(pedido.ultima()).query(String.class).optional().orElse(null);
		return wa != null && !wa.isEmpty() ? wa : "mensagem:" + pedido.ultima();
	}
}
