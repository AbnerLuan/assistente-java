package br.com.confirmia.assistente.atendimento.relatorios.infra;

import java.time.OffsetDateTime;
import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * {@code relatorio_config} (spec R, R3, D8): o valor médio de uma avaliação que a clínica informa. Sob o RLS do cliente do contexto: nenhuma consulta filtra pelo cliente à
 * mão, e a linha é uma só por cliente.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnExpression("${assistente.relatorios.ativo:false} and ${assistente.relatorios.conta-em-reais.ativo:false}")
public class RepositorioDaConfigDoRelatorio {

	private final JdbcClient jdbc;

	RepositorioDaConfigDoRelatorio(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** O valor médio do cliente do contexto, em centavos; vazio se a clínica ainda não informou. */
	public Optional<Long> valorMedioCentavos() {
		return jdbc.sql("SELECT valor_medio_centavos FROM relatorio_config").query(Long.class).optional();
	}

	/** Grava (ou troca) o valor do cliente do contexto; o tenant vem do default da coluna e o RLS confere. */
	public void gravar(long valorMedioCentavos, OffsetDateTime em, String por) {
		jdbc.sql(
				"""
						INSERT INTO relatorio_config (valor_medio_centavos, atualizado_em, atualizado_por) VALUES (?, ?, ?)
						ON CONFLICT ON CONSTRAINT relatorio_config_pkey DO UPDATE SET valor_medio_centavos = EXCLUDED.valor_medio_centavos, atualizado_em = EXCLUDED.atualizado_em,
						atualizado_por = EXCLUDED.atualizado_por""")
				.params(valorMedioCentavos, em, por).update();
	}
}
