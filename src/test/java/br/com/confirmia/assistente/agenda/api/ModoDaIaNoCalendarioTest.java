package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** CAG9.6 (spec AG9, DAG9.4): o calendário e o {@code /hoje} devolvem o {@code modo_ia} da agenda, para o painel avisar quando a agenda está ligada e a IA não usa. */
class ModoDaIaNoCalendarioTest extends BaseDoCalendario {

	@ParameterizedTest
	@ValueSource(strings = {"marca", "sugere", "desligada"})
	void cag9_6_calendario_e_hoje_devolvem_o_modo_da_ia(String modo) {
		comoSuperusuarioExecutar("UPDATE agenda SET modo_ia = '" + modo + "' WHERE id = " + agendaId);

		assertThat(corpo(get(soVer, "")).get("agenda").get("modo_ia").asString()).isEqualTo(modo);
		assertThat(corpo(get(soVer, "/hoje")).get("modo_ia").asString()).isEqualTo(modo);
	}
}
