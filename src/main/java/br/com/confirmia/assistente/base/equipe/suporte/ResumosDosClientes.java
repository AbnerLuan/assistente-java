package br.com.confirmia.assistente.base.equipe.suporte;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * A fotografia dos clientes (spec Suporte, S1, D2 e D3): {@code equipe.resumo_do_cliente}, toda leitura e escrita na camada da equipe. A tarefa que mede cada cliente (dentro
 * do contexto dele) entrega as {@link ResumoDoCliente.Medidas} e aqui elas são gravadas junto com o que só a camada sabe: a situação, o estado da assinatura e o início do
 * teste. Nada fica em memória e nada vai para log.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.suporte.ativo", havingValue = "true")
public class ResumosDosClientes {

	/** Um cliente da lista da equipe com a fotografia dele, se já houve uma. */
	public record ClienteNaLista(long id, String nome, String situacao, @Nullable ResumoDoCliente resumo) {
	}

	/** O que a assinatura diz do cliente para a fotografia: o estado e o dia em que ela nasceu (o início do teste). */
	private record AssinaturaLida(String estado, String criadaEm) {
	}

	private static final String COLUNAS = "r.cliente_id, r.situacao, r.assinatura, r.numeros_total, r.numeros_conectados, r.numero_pior_status, r.numero_pior_status_em, "
			+ "r.ultima_recebida_em, r.falhas_24h, r.esperando_agora, r.custo_ia_mes_usd, r.limite_custo_ia_usd, r.custo_ia_percentual, r.inicio_do_teste, "
			+ "r.minutos_de_suporte_mes, r.calculado_em, (extract(epoch from r.calculado_em))::bigint AS calculado_s, r.erro_em, r.avisos_mes";

	private final JdbcClient jdbc;
	private final Clock relogio;

	ResumosDosClientes(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	private static @Nullable Integer inteiro(ResultSet rs, String coluna) throws SQLException {
		int valor = rs.getInt(coluna);
		return rs.wasNull() ? null : valor;
	}

	private static @Nullable ResumoDoCliente resumo(ResultSet rs) throws SQLException {
		String calculadoEm = rs.getString("calculado_em");
		if (calculadoEm == null) {
			return null;
		}
		return new ResumoDoCliente(rs.getLong("cliente_id"), rs.getString("situacao"), rs.getString("assinatura"), inteiro(rs, "numeros_total"),
				inteiro(rs, "numeros_conectados"), rs.getString("numero_pior_status"), rs.getString("numero_pior_status_em"),
				rs.getString("ultima_recebida_em"),
				inteiro(rs, "falhas_24h"), inteiro(rs, "esperando_agora"), rs.getBigDecimal("custo_ia_mes_usd"), rs.getBigDecimal("limite_custo_ia_usd"),
				inteiro(rs, "custo_ia_percentual"), rs.getString("inicio_do_teste"), rs.getInt("minutos_de_suporte_mes"), calculadoEm,
				rs.getLong("calculado_s"),
				rs.getString("erro_em"), rs.getString("avisos_mes"));
	}

	/**
	 * Todos os clientes, de qualquer situação, por {@code id}, cada um com a fotografia (ou sem, se a primeira ainda não rodou), filtrados pela situação se ela vier. A
	 * situação é a de agora ({@code equipe.clientes()}), não a da fotografia.
	 */
	public List<ClienteNaLista> listar(@Nullable String situacao) {
		RowMapper<ClienteNaLista> mapa = (rs, i) -> new ClienteNaLista(rs.getLong("id"), rs.getString("nome"), rs.getString("situacao"), resumo(rs));
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("SELECT c.id, c.nome, c.situacao, " + COLUNAS
				+ " FROM equipe.clientes() c LEFT JOIN equipe.resumo_do_cliente r ON r.cliente_id = c.id WHERE (?::text IS NULL OR c.situacao = ?) ORDER BY c.id")
				.param(situacao).param(situacao).query(mapa).list());
	}

	/** Um cliente com a fotografia dele (a ficha, S2); vazio se o cliente não existe. */
	public Optional<ClienteNaLista> doCliente(long clienteId) {
		RowMapper<ClienteNaLista> mapa = (rs, i) -> new ClienteNaLista(rs.getLong("id"), rs.getString("nome"), rs.getString("situacao"), resumo(rs));
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("SELECT c.id, c.nome, c.situacao, " + COLUNAS
				+ " FROM equipe.clientes() c LEFT JOIN equipe.resumo_do_cliente r ON r.cliente_id = c.id WHERE c.id = ?").param(clienteId).query(mapa)
				.optional());
	}

	/** Grava (upsert) a fotografia do cliente com as medidas dele e limpa o {@code erro_em}: a que deu certo vale mais que a falha anterior. */
	public void gravar(long clienteId, ResumoDoCliente.Medidas medidas) {
		ContextoDoCliente.naCamadaDaEquipe(() -> {
			AssinaturaLida assinatura = jdbc.sql("SELECT estado, criado_em FROM equipe.assinatura WHERE cliente_id = ? "
					+ "ORDER BY (estado <> 'cancelada') DESC, id DESC LIMIT 1").param(clienteId)
					.query((rs, i) -> new AssinaturaLida(rs.getString("estado"), rs.getString("criado_em"))).optional().orElse(null);
			LocalDate inicio = inicioDoTeste(clienteId, assinatura);
			JanelaDoMes mes = JanelaDoMes.de(relogio);
			jdbc.sql("INSERT INTO equipe.resumo_do_cliente (cliente_id, situacao, assinatura, numeros_total, numeros_conectados, numero_pior_status, "
					+ "numero_pior_status_em, ultima_recebida_em, falhas_24h, esperando_agora, custo_ia_mes_usd, limite_custo_ia_usd, custo_ia_percentual, "
					+ "inicio_do_teste, avisos_mes, minutos_de_suporte_mes, calculado_em, erro_em) VALUES (?, situacao_do_cliente(?), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, "
					+ "coalesce((SELECT sum(minutos) FROM equipe.atendimento_de_suporte WHERE cliente_id = ? AND em >= ? AND em < ?), 0), ?, NULL) "
					+ "ON CONFLICT (cliente_id) DO UPDATE SET situacao = EXCLUDED.situacao, assinatura = EXCLUDED.assinatura, "
					+ "numeros_total = EXCLUDED.numeros_total, numeros_conectados = EXCLUDED.numeros_conectados, "
					+ "numero_pior_status = EXCLUDED.numero_pior_status, numero_pior_status_em = EXCLUDED.numero_pior_status_em, "
					+ "ultima_recebida_em = EXCLUDED.ultima_recebida_em, falhas_24h = EXCLUDED.falhas_24h, esperando_agora = EXCLUDED.esperando_agora, "
					+ "custo_ia_mes_usd = EXCLUDED.custo_ia_mes_usd, limite_custo_ia_usd = EXCLUDED.limite_custo_ia_usd, "
					+ "custo_ia_percentual = EXCLUDED.custo_ia_percentual, inicio_do_teste = EXCLUDED.inicio_do_teste, avisos_mes = EXCLUDED.avisos_mes, "
					+ "minutos_de_suporte_mes = EXCLUDED.minutos_de_suporte_mes, calculado_em = EXCLUDED.calculado_em, erro_em = NULL")
					.params(java.util.Arrays.asList(clienteId, clienteId, assinatura == null ? "sem_assinatura" : assinatura.estado(), medidas.numerosTotal(),
							medidas.numerosConectados(), medidas.numeroPiorStatus(), medidas.numeroPiorStatusEm(), medidas.ultimaRecebidaEm(),
							medidas.falhas24h(),
							medidas.esperandoAgora(), medidas.custoIaMesUsd(), medidas.limiteCustoIaUsd(), medidas.custoIaPercentual(),
							inicio == null ? null : inicio.toString(), medidas.avisosMes(), clienteId, mes.inicio(), mes.fim(), agora()))
					.update();
			return null;
		});
	}

	/**
	 * A fotografia do cliente falhou: grava só {@code erro_em} e deixa os números da anterior (D2). Sem fotografia anterior, nasce a linha com a situação e o erro, sem
	 * número nenhum.
	 */
	public void marcarErro(long clienteId) {
		ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("INSERT INTO equipe.resumo_do_cliente (cliente_id, situacao, calculado_em, erro_em) "
				+ "VALUES (?, situacao_do_cliente(?), ?, ?) ON CONFLICT (cliente_id) DO UPDATE SET erro_em = EXCLUDED.erro_em")
				.params(clienteId, clienteId, agora(), agora()).update());
	}

	/**
	 * O dia em que o teste começou (D4): o dia em que a assinatura nasceu, em qualquer estado (o dia do teste segue contando depois que ela sai de {@code teste}: o cofre acompanha
	 * os dias 3, 10, 20 e 45); sem assinatura, o dia em que a equipe aprovou o cliente ({@code equipe.ativacao.aprovado_em}); sem nenhum dos dois, nulo. O texto de hora da borda do banco já vem no fuso da instalação.
	 */
	private @Nullable LocalDate inicioDoTeste(long clienteId, @Nullable AssinaturaLida assinatura) {
		if (assinatura != null) {
			return dia(assinatura.criadaEm());
		}
		Optional<String> aprovado = jdbc.sql("SELECT aprovado_em FROM equipe.ativacao WHERE cliente_id = ?").param(clienteId).query(String.class).optional();
		return aprovado.map(ResumosDosClientes::dia).orElse(null);
	}

	private static @Nullable LocalDate dia(@Nullable String texto) {
		return texto == null || texto.length() < 10 ? null : LocalDate.parse(texto.substring(0, 10));
	}

	private OffsetDateTime agora() {
		return OffsetDateTime.now(relogio);
	}
}
