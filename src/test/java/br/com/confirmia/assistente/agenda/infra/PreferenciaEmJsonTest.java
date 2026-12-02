package br.com.confirmia.assistente.agenda.infra;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.util.Set;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.Periodo;
import br.com.confirmia.assistente.agenda.domain.PreferenciaDaEspera;

/** O {@code preferencia_json} da entrada: vai e volta na ordem da semana, e valor desconhecido é ignorado sem quebrar a leitura. */
class PreferenciaEmJsonTest {

	@Test
	void o_json_vai_e_volta_na_ordem_da_semana() {
		var p = new PreferenciaDaEspera(Set.of(DayOfWeek.FRIDAY, DayOfWeek.MONDAY), Set.of(Periodo.TARDE, Periodo.MANHA));
		assertThat(PreferenciaEmJson.escrever(p)).isEqualTo("{\"dias\":[\"seg\",\"sex\"],\"periodos\":[\"manha\",\"tarde\"]}");
		assertThat(PreferenciaEmJson.ler(PreferenciaEmJson.escrever(p))).isEqualTo(p);
		assertThat(PreferenciaEmJson.escrever(PreferenciaDaEspera.vazia())).isEqualTo("{}");
		assertThat(PreferenciaEmJson.ler("{}")).isEqualTo(PreferenciaDaEspera.vazia());
	}

	@Test
	void json_com_valor_desconhecido_e_ignorado_sem_quebrar() {
		assertThat(PreferenciaEmJson.ler("{\"dias\":[\"xyz\",\"qui\"],\"periodos\":[\"madrugada\"]}"))
				.isEqualTo(new PreferenciaDaEspera(Set.of(DayOfWeek.THURSDAY), Set.of()));
		assertThat(PreferenciaEmJson.ler("não é json")).isEqualTo(PreferenciaDaEspera.vazia());
		assertThat(PreferenciaEmJson.ler("[1,2]")).isEqualTo(PreferenciaDaEspera.vazia());
	}
}
