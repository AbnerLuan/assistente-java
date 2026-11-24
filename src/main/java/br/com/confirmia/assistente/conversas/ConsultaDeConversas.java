package br.com.confirmia.assistente.conversas;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.custos.RelatorioDeCustos;
import br.com.confirmia.assistente.base.config.Perfil;

/**
 * A lista e o detalhe da conversa, peça que o {@code /api/agentes/{id}/conversas} também usa: as colunas de {@code conversa} sem o
 * texto do resumo, mais {@code numero_apelido} e {@code destino_nome} (um LEFT JOIN por tipo de destino do perfil que tem tabela; no
 * ATENDIMENTO só o módulo, que não tem), por {@code ultima_mensagem_em} decrescente.
 */
@Component
public class ConsultaDeConversas {

	private final JdbcClient jdbc;
	private final Perfil perfil;
	private final RelatorioDeCustos custos;

	ConsultaDeConversas(JdbcClient jdbc, Perfil perfil, RelatorioDeCustos custos) {
		this.jdbc = jdbc;
		this.perfil = perfil;
		this.custos = custos;
	}

	/** Tipo e tabela vêm do código, nunca do usuário; o NULL final deixa o coalesce válido mesmo sem nenhuma junção. */
	String select() {
		var juncoes = new StringBuilder();
		var nomes = new StringBuilder();
		if (perfil.atendimento()) {
			nomes.append("CASE WHEN c.destino_tipo = 'MODULO' THEN c.destino_modulo END, ");
		}
		else {
			String[][] destinos = {{"AGENTE", "agente"}, {"SERVICO", "servico"}};
			for (int i = 0; i < destinos.length; i++) {
				nomes.append("d").append(i).append(".nome, ");
				juncoes.append(" LEFT JOIN ").append(destinos[i][1]).append(" d").append(i).append(" ON c.destino_tipo = '")
						.append(destinos[i][0]).append("' AND d").append(i).append(".id = c.destino_id");
			}
		}
		return "SELECT c.*, n.apelido AS numero_apelido, coalesce(" + nomes + "NULL) AS destino_nome "
				+ "FROM conversa c LEFT JOIN numero n ON n.id = c.numero_id" + juncoes;
	}

	public List<ConversaSaida> consultar(String filtro, Object... parametros) {
		var sql = jdbc.sql(select() + " " + filtro + " ORDER BY c.ultima_mensagem_em DESC NULLS LAST");
		for (Object p : parametros) {
			sql = sql.param(p);
		}
		return sql.query(ConsultaDeConversas::conversa).list();
	}

	/** Uma linha de {@link #select()}: as colunas de {@code conversa} (sem o resumo), o apelido do número e o nome do destino. */
	private static ConversaSaida conversa(ResultSet rs, int linha) throws SQLException {
		return new ConversaSaida(rs.getLong("id"), rs.getLong("numero_id"), rs.getString("jid"), rs.getString("apelido"),
				rs.getString("tipo_jid"), rs.getString("destino_tipo"), longOuNulo(rs, "destino_id"), rs.getString("destino_modulo"),
				rs.getBoolean("autorizada"), rs.getBoolean("responder_sempre"), rs.getLong("contexto_desde_id"),
				rs.getLong("extraido_ate_id"), rs.getString("criada_em"), rs.getString("ultima_mensagem_em"),
				doubleOuNulo(rs, "limite_diario_usd"), rs.getString("limite_avisado_em"), rs.getLong("janela_desde_id"),
				rs.getString("resumo_atualizado_em"), rs.getLong("resumo_versao"), rs.getString("numero_apelido"),
				rs.getString("destino_nome"));
	}

	private static @Nullable Long longOuNulo(ResultSet rs, String coluna) throws SQLException {
		long valor = rs.getLong(coluna);
		return rs.wasNull() ? null : valor;
	}

	private static @Nullable Double doubleOuNulo(ResultSet rs, String coluna) throws SQLException {
		double valor = rs.getDouble(coluna);
		return rs.wasNull() ? null : valor;
	}

	/** O detalhe leva também o gasto de hoje e do mês (só o {@code uso} da própria conversa). */
	public Optional<DetalheDaConversa> detalhe(long id) {
		return consultar("WHERE c.id = ?", id).stream().findFirst().map(conversa -> {
			var gasto = custos.gastoDeHojeEDoMes(id);
			return new DetalheDaConversa(conversa, Objects.requireNonNull(gasto.get("custo_hoje")), Objects.requireNonNull(gasto.get("custo_mes")));
		});
	}
}
