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

	/** O teste de cada cliente aprovado, pelo id do cliente. Só roda sem contexto ligado (tarefa de fundo, linha de comando). */
	public Map<Long, Teste> dosClientes() {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			var testes = new LinkedHashMap<Long, Teste>();
			jdbc.sql("""
					SELECT a.cliente_id, a.aprovado_em,
					       (SELECT s.teste_ate FROM equipe.assinatura s WHERE s.cliente_id = a.cliente_id AND s.estado <> 'cancelada') AS teste_ate
					  FROM equipe.ativacao a
					 WHERE a.aprovado_em IS NOT NULL
					 ORDER BY a.cliente_id""").query((rs, i) -> Map.entry(rs.getLong("cliente_id"), teste(rs.getObject("aprovado_em", OffsetDateTime.class),
					rs.getObject("teste_ate", OffsetDateTime.class)))).list().forEach(e -> testes.put(e.getKey(), e.getValue()));
			return testes;
		});
	}

	private Teste teste(OffsetDateTime aprovado, @Nullable OffsetDateTime fim) {
		return new Teste(aprovado.atZoneSameInstant(relogio.getZone()).toLocalDate(),
				fim == null ? null : fim.atZoneSameInstant(relogio.getZone()).toLocalDate());
	}
}
