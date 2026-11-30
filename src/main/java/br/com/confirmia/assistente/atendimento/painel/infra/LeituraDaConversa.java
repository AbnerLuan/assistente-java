package br.com.confirmia.assistente.atendimento.painel.infra;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * A marca de "não lida" por pessoa (spec U5 lote 6, U17, D1 a D5): até que mensagem de cada conversa cada usuário do cliente já leu ({@code conversa_leitura}). A conversa é "não lida"
 * para a pessoa quando há mensagem do contato ({@code papel = 'user'}) com id maior que a marca dela (sem linha, nada lido). Toda consulta anda por {@code conversa_id} e
 * {@code usuario_id}, sob o RLS do cliente; a equipe não tem usuário no cliente e por isso nunca passa por aqui com um id (o chamador entrega {@code null}).
 */
@Component
@NoPerfilAtendimento
public class LeituraDaConversa {

	private final JdbcClient jdbc;
	private final Clock relogio;

	public LeituraDaConversa(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** Dentre as conversas dadas, as que têm mensagem do contato depois do que o usuário já leu. Sem usuário (equipe, dono do painel), nenhuma. */
	public Set<Long> naoLidas(@Nullable Long usuarioId, List<Long> conversas) {
		if (usuarioId == null || conversas.isEmpty()) {
			return Set.of();
		}
		var marcadores = String.join(", ", conversas.stream().map(c -> "?").toList());
		var comando = jdbc.sql("SELECT c.id FROM conversa c WHERE c.id IN (" + marcadores
				+ ") AND EXISTS (SELECT 1 FROM mensagem m WHERE m.conversa_id = c.id AND m.papel = 'user' "
				+ "AND m.id > coalesce((SELECT l.lida_ate_mensagem_id FROM conversa_leitura l WHERE l.conversa_id = c.id AND l.usuario_id = ?), 0))");
		// a ordem dos parâmetros é a do texto: primeiro as conversas, depois o usuário
		for (Long conversa : conversas) {
			comando = comando.param(conversa);
		}
		comando = comando.param(usuarioId);
		return new HashSet<>(comando.query(Long.class).list());
	}

	/** Marca a conversa como lida até a mensagem dada (a última que o detalhe mostrou), sem nunca recuar a marca. Sem usuário, não faz nada. */
	public void marcarLida(@Nullable Long usuarioId, long conversaId, long ateMensagemId) {
		if (usuarioId == null) {
			return;
		}
		jdbc.sql("INSERT INTO conversa_leitura (conversa_id, usuario_id, lida_ate_mensagem_id, lida_em) VALUES (?, ?, ?, CAST(? AS timestamptz)) "
				+ "ON CONFLICT(tenant_id, conversa_id, usuario_id) DO UPDATE SET "
				+ "lida_ate_mensagem_id = greatest(conversa_leitura.lida_ate_mensagem_id, EXCLUDED.lida_ate_mensagem_id), lida_em = EXCLUDED.lida_em")
				.params(conversaId, usuarioId, ateMensagemId,
						LocalDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
				.update();
	}
}
