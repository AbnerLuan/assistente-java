package br.com.confirmia.assistente.atendimento.agenda;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/** O grupo da equipe está configurado (AG7)? Para a ficha da equipe (AG8, DG8.6): algum número ativo da agenda tem {@code grupo_interno_jid}. */
@Component
@NoPerfilAtendimento
class GrupoConfiguradoDaAgenda {

	private final JdbcClient jdbc;

	GrupoConfiguradoDaAgenda(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	boolean em(List<Long> numerosDaAgenda) {
		if (numerosDaAgenda.isEmpty()) {
			return false;
		}
		return jdbc.sql(
				"SELECT EXISTS (SELECT 1 FROM atendimento_config c JOIN numero n ON n.id = c.numero_id WHERE c.numero_id IN (:ids) AND n.ativo AND c.grupo_interno_jid IS NOT NULL)")
				.param("ids", numerosDaAgenda).query(Boolean.class).single();
	}
}
