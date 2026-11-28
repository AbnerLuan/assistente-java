package br.com.confirmia.assistente.base.equipe;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;

/**
 * O início do teste de cada cliente (spec R, D5 e D6), lido na camada da equipe ({@link ContextoDoCliente#naCamadaDaEquipe}): o dia em que a equipe aprovou o cliente
 * ({@code equipe.ativacao.aprovado_em}), no fuso da instalação, e o fim do teste da assinatura viva ({@code equipe.assinatura.teste_ate}), se houver. Só datas: a tarefa
 * sai da camada com elas e trabalha em cada cliente no contexto dele. Cliente sem aprovação (o da instalação, os pendentes e os recusados) não aparece.
 */
@Component
public class InicioDoTeste {

	/** O teste de um cliente: o dia 1 e, se a assinatura o tem, o último dia ({@code null} quando não há data do fim). */
	public record Teste(LocalDate inicio, @Nullable LocalDate fimDaAssinatura) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;

	InicioDoTeste(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/**
	 * O teste de cada cliente, pelo id do cliente. O início é o dia em que a assinatura nasceu ({@code criado_em}), em qualquer estado, com a viva na frente; sem
	 * assinatura, o dia em que a equipe aprovou o cliente ({@code equipe.ativacao.aprovado_em}); sem nenhum dos dois, o cliente não aparece. Só roda sem contexto
	 * ligado (tarefa de fundo, linha de comando).
	 */
	public Map<Long, Teste> dosClientes() {
		return ler(null);
	}

	private Map<Long, Teste> ler(@Nullable Long cliente) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			var testes = new LinkedHashMap<Long, Teste>();
			jdbc.sql(
					"SELECT cliente_id, aprovado_em FROM equipe.ativacao WHERE aprovado_em IS NOT NULL AND (?::bigint IS NULL OR cliente_id = ?) ORDER BY cliente_id")
					.params(java.util.Arrays.asList(cliente, cliente))
					.query((rs, i) -> Map.entry(rs.getLong("cliente_id"), rs.getObject("aprovado_em", OffsetDateTime.class))).list()
					.forEach(e -> testes.put(e.getKey(), teste(e.getValue(), null)));
			jdbc.sql(
					"SELECT DISTINCT ON (cliente_id) cliente_id, criado_em, teste_ate, estado FROM equipe.assinatura WHERE (?::bigint IS NULL OR cliente_id = ?) "
							+ "ORDER BY cliente_id, (estado <> 'cancelada') DESC, id DESC")
					.params(java.util.Arrays.asList(cliente, cliente))
					.query((rs, i) -> Map.entry(rs.getLong("cliente_id"),
							teste(rs.getObject("criado_em", OffsetDateTime.class),
									// A assinatura só cancelada não tem mais teste em andamento: o fim é o do teste padrão (início + 29), não o teste_ate dela (spec J, D1)
									"cancelada".equals(rs.getString("estado")) ? null : rs.getObject("teste_ate", OffsetDateTime.class))))
					.list().forEach(e -> testes.put(e.getKey(), e.getValue()));
			return testes;
		});
	}

	/** O início do teste de um cliente (a mesma regra de {@link #dosClientes}), ou nulo; pode rodar dentro da camada da equipe já aberta. */
	public @Nullable LocalDate inicioDe(long clienteId) {
		Teste teste = ler(clienteId).get(clienteId);
		return teste == null ? null : teste.inicio();
	}

	private Teste teste(OffsetDateTime inicio, @Nullable OffsetDateTime fim) {
		return new Teste(inicio.atZoneSameInstant(relogio.getZone()).toLocalDate(),
				fim == null ? null : fim.atZoneSameInstant(relogio.getZone()).toLocalDate());
	}
}
