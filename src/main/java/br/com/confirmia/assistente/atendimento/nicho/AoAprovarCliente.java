package br.com.confirmia.assistente.atendimento.nicho;

import java.util.List;

import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.provisionamento.ClienteAprovado;

/** Trata o {@link ClienteAprovado} (spec I3, CAI3.1): o agente dos números que o cliente já tem nasce do modelo do segmento publicado. Roda dentro do cliente aprovado. */
@Component
@NoPerfilAtendimento
class AoAprovarCliente {

	private final AgenteDoNumero agente;
	private final JdbcClient jdbc;

	AoAprovarCliente(AgenteDoNumero agente, JdbcClient jdbc) {
		this.agente = agente;
		this.jdbc = jdbc;
	}

	@EventListener
	void aoAprovar(ClienteAprovado evento) {
		List<Long> numeros = jdbc.sql("SELECT id FROM numero ORDER BY id").query(Long.class).list();
		numeros.forEach(agente::nascer);
	}
}
