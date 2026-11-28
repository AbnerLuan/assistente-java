package br.com.confirmia.assistente.atendimento.relatorios.infra;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * {@code relatorio_emitido} (spec R, D3): só lê e insere (a aplicação não tem UPDATE nem DELETE na tabela). Sob o RLS do cliente do contexto: nenhuma consulta filtra pelo cliente
 * à mão. O conteúdo vai e volta como texto JSON; quem o monta é o {@code CalculoDoRelatorio}.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.relatorios.ativo", havingValue = "true")
public class RepositorioDeRelatorios {

	/** A linha da lista: sem o conteúdo. */
	public record Resumo(long id, String tipo, LocalDate desde, LocalDate ate, OffsetDateTime emitidoEm) {
	}

	/** O relatório inteiro, com o conteúdo em JSON. */
	public record Emitido(long id, String tipo, LocalDate desde, LocalDate ate, OffsetDateTime emitidoEm, String emitidoPor, int versaoDoCalculo,
			String conteudoJson) {
	}

	private static final RowMapper<Resumo> RESUMO = (rs, i) -> new Resumo(rs.getLong("id"), rs.getString("tipo"), rs.getObject("desde", LocalDate.class),
			rs.getObject("ate", LocalDate.class), rs.getObject("emitido_em", OffsetDateTime.class));
	private static final RowMapper<Emitido> EMITIDO = (rs, i) -> new Emitido(rs.getLong("id"), rs.getString("tipo"), rs.getObject("desde", LocalDate.class),
			rs.getObject("ate", LocalDate.class), rs.getObject("emitido_em", OffsetDateTime.class), rs.getString("emitido_por"), rs.getInt("versao_do_calculo"),
			rs.getString("conteudo"));

	private final JdbcClient jdbc;

	RepositorioDeRelatorios(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Grava o relatório; vazio se um marco ou um mensal igual já existe (os índices únicos parciais da V21: idempotente, sem erro e sem duplicar), mesmo com duas
	 * instâncias emitindo ao mesmo tempo.
	 */
	public Optional<Long> inserir(String tipo, LocalDate desde, LocalDate ate, String conteudoJson, int versaoDoCalculo, OffsetDateTime emitidoEm,
			String emitidoPor) {
		return jdbc.sql("""
				INSERT INTO relatorio_emitido (tipo, desde, ate, conteudo, versao_do_calculo, emitido_em, emitido_por)
				VALUES (?, ?, ?, ?::jsonb, ?, ?, ?)
				ON CONFLICT DO NOTHING
				RETURNING id""").params(tipo, desde, ate, conteudoJson, versaoDoCalculo, emitidoEm, emitidoPor).query(Long.class).optional();
	}

	/** Do mais novo para o mais velho. */
	public List<Resumo> listar() {
		return jdbc.sql("SELECT id, tipo, desde, ate, emitido_em FROM relatorio_emitido ORDER BY emitido_em DESC, id DESC").query(RESUMO).list();
	}

	public Optional<Emitido> porId(long id) {
		return jdbc
				.sql("SELECT id, tipo, desde, ate, emitido_em, emitido_por, versao_do_calculo, conteudo::text AS conteudo FROM relatorio_emitido WHERE id = ?")
				.param(id).query(EMITIDO).optional();
	}

	/** Os marcos do teste que já foram emitidos para o cliente do contexto. */
	public Set<String> marcosEmitidos() {
		return Set.copyOf(jdbc.sql("SELECT tipo FROM relatorio_emitido WHERE tipo IN ('teste_d3', 'teste_d10', 'teste_d20')").query(String.class).list());
	}

	/** O mensal que começa neste dia já foi emitido? */
	public boolean mensalEmitido(LocalDate desde) {
		return jdbc.sql("SELECT count(*) FROM relatorio_emitido WHERE tipo = 'mensal' AND desde = ?").param(desde).query(Long.class).single() > 0;
	}
}
