package br.com.confirmia.assistente.base.equipe.suporte;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O registro de atendimento do suporte (spec Suporte, S2, D6 e D7): {@code equipe.atendimento_de_suporte}, só na camada da equipe e só {@code INSERT} e {@code SELECT} (o
 * registro não se edita; um erro se corrige com outro). O resumo é texto livre e pode ter dado de saúde por descuido: nunca vai para log, e quem chama também não o loga.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.suporte.ativo", havingValue = "true")
public class AtendimentosDeSuporte {

	/** O que o POST devolve: o registro sem o resumo. */
	public record Registrado(long id, String em, String canal, int minutos) {
	}

	/** Um atendimento na ficha; {@code membro} é o nome de quem atendeu. */
	public record Atendimento(long id, String em, String canal, int minutos, String resumo, String membro) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;

	AtendimentosDeSuporte(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** Grava o atendimento. Vazio se o cliente não existe. */
	public Optional<Registrado> registrar(long clienteId, long membroId, OffsetDateTime em, String canal, int minutos, String resumo) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			if (jdbc.sql("SELECT situacao_do_cliente(?)").param(clienteId).query(String.class).optional().isEmpty()) {
				return Optional.<Registrado>empty();
			}
			return Optional.of(jdbc.sql("INSERT INTO equipe.atendimento_de_suporte (cliente_id, membro_id, em, canal, minutos, resumo, criado_em) "
					+ "VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id, em, canal, minutos")
					.params(clienteId, membroId, em, canal, minutos, resumo, OffsetDateTime.now(relogio))
					.query((rs, i) -> new Registrado(rs.getLong("id"), rs.getString("em"), rs.getString("canal"), rs.getInt("minutos"))).single());
		});
	}

	/** Os últimos atendimentos do cliente, o mais recente primeiro. */
	public List<Atendimento> ultimos(long clienteId, int limite) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc
				.sql("SELECT a.id, a.em, a.canal, a.minutos, a.resumo, m.nome AS membro FROM equipe.atendimento_de_suporte a "
						+ "JOIN equipe.membro m ON m.id = a.membro_id WHERE a.cliente_id = ? ORDER BY a.em DESC, a.id DESC LIMIT ?")
				.params(clienteId, limite)
				.query((rs, i) -> new Atendimento(rs.getLong("id"), rs.getString("em"), rs.getString("canal"), rs.getInt("minutos"), rs.getString("resumo"),
						rs.getString("membro")))
				.list());
	}

	/** A soma dos minutos de suporte do cliente no mês de agora (no fuso da instalação). */
	public int minutosDoMes(long clienteId) {
		JanelaDoMes mes = JanelaDoMes.de(relogio);
		return ContextoDoCliente.naCamadaDaEquipe(
				() -> jdbc.sql("SELECT coalesce(sum(minutos), 0) FROM equipe.atendimento_de_suporte WHERE cliente_id = ? AND em >= ? AND em < ?")
						.params(clienteId, mes.inicio(), mes.fim()).query(Integer.class).single());
	}
}
