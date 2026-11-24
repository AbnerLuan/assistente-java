package br.com.confirmia.assistente.conversas;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.texto.PythonTexto;

/** {@code recusar_se_em_uso} (rotas.py:1141): agente ou serviço que ainda é destino de conversa não sai nem desativa. */
@Component
public class DestinosEmUso {

	private final JdbcClient jdbc;

	DestinosEmUso(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** 409 com os jids no {@code repr} do Python, em ordem de id. */
	public void recusarSeEmUso(String tipo, long id) {
		List<String> jids = jdbc.sql("SELECT jid FROM conversa WHERE destino_tipo = ? AND destino_id = ? ORDER BY id")
				.params(tipo, id)
				.query(String.class)
				.list();
		if (!jids.isEmpty()) {
			throw new ErroHttp(409, "Ainda é destino de: " + PythonTexto.reprDaLista(jids) + ". Mude o destino delas antes.");
		}
	}
}
