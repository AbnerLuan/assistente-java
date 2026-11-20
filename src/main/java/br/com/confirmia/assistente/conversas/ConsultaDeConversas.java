package br.com.confirmia.assistente.conversas;

import java.sql.ResultSetMetaData;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.custos.RelatorioDeCustos;
import br.com.confirmia.assistente.nucleo.Perfil;

/**
 * {@code select_conversa}/{@code consultar_conversas} (rotas.py:1370-1396), a peça que o {@code /api/agentes/{id}/conversas}
 * usa e a spec 06 reaproveita: {@code c.*} sem o texto do resumo, mais {@code numero_apelido} e {@code destino_nome}
 * (um LEFT JOIN por tipo de destino do perfil que tem tabela; no ATENDIMENTO só o módulo, que não tem), por
 * {@code ultima_mensagem_em} decrescente. {@code autorizada} e {@code responder_sempre} saem como bool.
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
			String[][] destinos = { { "AGENTE", "agente" }, { "SERVICO", "servico" } };
			for (int i = 0; i < destinos.length; i++) {
				nomes.append("d").append(i).append(".nome, ");
				juncoes.append(" LEFT JOIN ").append(destinos[i][1]).append(" d").append(i).append(" ON c.destino_tipo = '")
					.append(destinos[i][0]).append("' AND d").append(i).append(".id = c.destino_id");
			}
		}
		return "SELECT c.*, n.apelido AS numero_apelido, coalesce(" + nomes + "NULL) AS destino_nome "
				+ "FROM conversa c LEFT JOIN numero n ON n.id = c.numero_id" + juncoes;
	}

	public List<Map<String, Object>> consultar(String filtro, Object... parametros) {
		var sql = jdbc.sql(select() + " " + filtro + " ORDER BY c.ultima_mensagem_em DESC");
		for (Object p : parametros) {
			sql = sql.param(p);
		}
		return sql.query((rs, linha) -> {
			ResultSetMetaData colunas = rs.getMetaData();
			var saida = new LinkedHashMap<String, Object>();
			for (int i = 1; i <= colunas.getColumnCount(); i++) {
				String nome = colunas.getColumnLabel(i);
				if (nome.equals("resumo")) {
					continue;
				}
				Object valor = rs.getObject(i);
				if (nome.equals("autorizada") || nome.equals("responder_sempre")) {
					valor = valor != null && ((Number) valor).longValue() != 0;
				}
				saida.put(nome, valor);
			}
			return (Map<String, Object>) saida;
		}).list();
	}

	/** conversa_completa: o detalhe leva também o gasto de hoje e do mês (só o {@code uso} da própria conversa). */
	public Optional<Map<String, Object>> detalhe(long id) {
		return consultar("WHERE c.id = ?", id).stream().findFirst().map(conversa -> {
			var detalhe = new LinkedHashMap<String, Object>(conversa);
			detalhe.putAll(custos.gastoDeHojeEDoMes(id));
			return detalhe;
		});
	}
}
