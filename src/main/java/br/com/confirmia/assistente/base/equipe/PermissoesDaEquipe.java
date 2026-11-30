package br.com.confirmia.assistente.base.equipe;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;

/**
 * As permissões por membro da equipe (spec I2, CAI2.5): hoje só "pode publicar a IA", desligada por padrão. O histórico é só de inclusão
 * ({@code equipe.membro_permissao}, V38): cada mudança é uma linha com o motivo, quem mudou e quando; o estado de hoje é a última linha do membro, e quem nunca teve
 * linha está desligado. Tudo roda na camada da equipe ({@link ContextoDoCliente#naCamadaDaEquipe}).
 */
@Component
public class PermissoesDaEquipe {

	public static final String PUBLICAR_IA = "publicar_ia";

	/** Um membro ativo da equipe com a permissão de hoje e a última mudança (vazias se nunca mudou). */
	public record Membro(long id, String login, String nome, String papel, boolean publicarIa, @Nullable String motivo, @Nullable String por,
			@Nullable String em) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;

	PermissoesDaEquipe(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** Se o membro tem a permissão de publicar a IA ligada agora. */
	public boolean podePublicarIa(long membroId) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql(
				"SELECT ligada FROM equipe.membro_permissao WHERE membro_id = ? AND permissao = ? ORDER BY id DESC LIMIT 1")
				.params(membroId, PUBLICAR_IA).query(Boolean.class).optional().orElse(false));
	}

	/** Os membros ativos, o dono primeiro, cada um com a permissão de hoje. */
	public List<Membro> membros() {
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql(SELECT + " WHERE m.ativo ORDER BY (m.papel = 'dono') DESC, m.nome, m.id")
				.query((rs, i) -> {
					boolean ligada = rs.getBoolean("ligada");
					return new Membro(rs.getLong("id"), rs.getString("login"), rs.getString("nome"), rs.getString("papel"), ligada, rs.getString("motivo"),
							rs.getString("por_nome"), rs.getString("em"));
				}).list());
	}

	public Optional<Membro> membro(long id) {
		return membros().stream().filter(m -> m.id() == id).findFirst();
	}

	/** Grava a mudança (uma linha nova, com o motivo e o dono que a fez). */
	public void alterar(long membroId, boolean ligada, String motivo, long por) {
		ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql(
				"INSERT INTO equipe.membro_permissao (membro_id, permissao, ligada, motivo, por, em) VALUES (?, ?, ?, ?, ?, ?)")
				.params(membroId, PUBLICAR_IA, ligada, motivo, por, OffsetDateTime.now(relogio)).update());
	}

	private static final String SELECT = "SELECT m.id, m.login, m.nome, m.papel, COALESCE(p.ligada, false) AS ligada, p.motivo, "
			+ "(SELECT q.nome FROM equipe.membro q WHERE q.id = p.por) AS por_nome, "
			+ "to_char(p.em AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') AS em "
			+ "FROM equipe.membro m LEFT JOIN LATERAL (SELECT ligada, motivo, por, em FROM equipe.membro_permissao "
			+ "WHERE membro_id = m.id AND permissao = '" + PUBLICAR_IA + "' ORDER BY id DESC LIMIT 1) p ON true";
}
