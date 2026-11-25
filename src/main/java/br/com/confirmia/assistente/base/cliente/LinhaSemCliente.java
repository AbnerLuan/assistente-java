package br.com.confirmia.assistente.base.cliente;

import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.util.LinkedCaseInsensitiveMap;

/**
 * Uma linha de um SELECT como mapa, <b>sem a coluna do cliente</b> (spec F2, D15): a coluna {@code tenant_id} nunca sai pela API nem entra no
 * prompt. Os mapeadores genéricos ({@code SELECT *}, {@code listOfRows}) passam por aqui, e o nome da coluna só aparece neste pacote (D16).
 */
public final class LinhaSemCliente {

	private static final String COLUNA = "tenant_id";

	private LinhaSemCliente() {
	}

	/** A coluna é a do cliente (não vai para mapa nenhum). */
	public static boolean ehDoCliente(String rotulo) {
		return COLUNA.equalsIgnoreCase(rotulo);
	}

	/** O rótulo da coluna é a chave e a ordem é a do SELECT. */
	public static Map<String, Object> ordenada(ResultSet rs) throws SQLException {
		return copiar(rs, new LinkedHashMap<>());
	}

	/** O que o {@code listOfRows} do JdbcClient devolve (chaves sem diferença de caixa), para trocar sem mudar quem lê. */
	public static Map<String, Object> comoListOfRows(ResultSet rs, int linha) throws SQLException {
		return copiar(rs, new LinkedCaseInsensitiveMap<>());
	}

	private static Map<String, Object> copiar(ResultSet rs, Map<String, Object> saida) throws SQLException {
		ResultSetMetaData colunas = rs.getMetaData();
		for (int i = 1; i <= colunas.getColumnCount(); i++) {
			String rotulo = colunas.getColumnLabel(i);
			if (!ehDoCliente(rotulo)) {
				saida.put(rotulo, rs.getObject(i));
			}
		}
		return saida;
	}
}
