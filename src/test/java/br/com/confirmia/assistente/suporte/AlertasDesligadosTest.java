package br.com.confirmia.assistente.suporte;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

import br.com.confirmia.assistente.base.equipe.suporte.AlertasRegistrados;
import br.com.confirmia.assistente.suporte.alertas.AlertasDaEquipe;

/**
 * Os alertas desligados (spec Suporte, S4; CAS.15): com {@code assistente.suporte.alertas.ativo=false} (o padrão) nenhum bean da S4 sobe, nenhum e-mail sai e
 * {@code alerta_da_equipe} fica vazia, mesmo com a condição de alerta presente e o suporte ligado.
 */
class AlertasDesligadosTest extends BaseDosAlertas {

	@Autowired
	private ApplicationContext contexto;

	@Test
	void cas15_nenhum_email_sai_e_a_tabela_fica_vazia() {
		semear(A, "INSERT INTO numero (id, instancia, apelido, telefone, status, status_em, criado_em) VALUES (11, 'inst-11', 'Recepcao', '5500000000011', "
				+ "'desconectado', '2026-10-15T13:00:00', now())");
		voltar();
		voltar();
		assertThat(contexto.getBeanNamesForType(AlertasDaEquipe.class)).isEmpty();
		assertThat(contexto.getBeanNamesForType(AlertasRegistrados.class)).isEmpty();
		assertThat(carteiro.enviados()).isEmpty();
		assertThat(linhasDeAlerta()).isZero();
		assertThat(EVOLUTION.pedidos()).isEmpty();
	}
}
