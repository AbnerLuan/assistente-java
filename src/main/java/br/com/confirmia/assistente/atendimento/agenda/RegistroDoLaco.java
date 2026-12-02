package br.com.confirmia.assistente.atendimento.agenda;

import java.util.LinkedHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import tools.jackson.databind.json.JsonMapper;

/**
 * O {@code atendimento_pedido.agenda_json} (AG4, DG4.11): voltas, versão das regras da agenda, custo e os efeitos do laço (ids, nunca texto do contato). Gravado depois de cada escrita, numa
 * instrução própria, e ao fim do laço; é de onde a recuperação na subida sabe que a IA já gravou algo. Só o laço com a agenda valendo grava aqui: no caminho de hoje a coluna fica nula.
 */
@Component
@NoPerfilAtendimento
class RegistroDoLaco {

	private static final Logger log = LoggerFactory.getLogger(RegistroDoLaco.class);
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final JdbcClient jdbc;

	RegistroDoLaco(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	void gravar(SessaoDaAgenda s) {
		try {
			var json = new LinkedHashMap<String, Object>();
			json.put("voltas", s.voltas());
			json.put("regras_da_agenda_versao", s.regrasVersao());
			json.put("custo_usd", s.custoUsd());
			json.put("efeitos", s.efeitos());
			jdbc.sql("UPDATE atendimento_pedido SET agenda_json = ? WHERE pedido_id = ?").params(JSON.writeValueAsString(json), s.pedidoId()).update();
		}
		catch (RuntimeException falha) {
			// O laço não cai por isso: a escrita da agenda já valeu
			log.error("Agenda na IA: não gravou o agenda_json do pedido {} ({})", s.pedidoId(), falha.getClass().getSimpleName());
		}
	}
}
