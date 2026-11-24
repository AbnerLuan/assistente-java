package br.com.confirmia.assistente.atendimento;

import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Uma linha de um SELECT do atendimento como mapa: o rótulo da coluna é a chave e a ordem é a do SELECT. É o único mapper
 * genérico do módulo; quem o usa lista as colunas no SELECT (nunca {@code SELECT *}), para que coluna nova no banco não vá sozinha
 * para a resposta da API.
 */
public final class LinhaDoBanco {

	private LinhaDoBanco() {
	}

	public static Map<String, Object> doResultSet(ResultSet rs) throws SQLException {
		ResultSetMetaData colunas = rs.getMetaData();
		var saida = new LinkedHashMap<String, Object>();
		for (int i = 1; i <= colunas.getColumnCount(); i++) {
			saida.put(colunas.getColumnLabel(i), rs.getObject(i));
		}
		return saida;
	}
}
