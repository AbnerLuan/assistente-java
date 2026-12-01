package br.com.confirmia.assistente.agenda.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

/** CAG1.16 (unidade): o texto da opção, calculado no servidor no fuso da agenda. */
class TextoDaOpcaoTest {

	private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");

	@Test
	void dia_da_semana_data_e_hora_no_fuso_da_agenda() {
		// 10/12/2026 é quinta; 18:00Z = 15:00 em São Paulo
		assertThat(TextoDaOpcao.de(Instant.parse("2026-12-10T18:00:00Z"), SP, "Carla", 1)).isEqualTo("quinta, 10/12, às 15:00");
		assertThat(TextoDaOpcao.de(Instant.parse("2026-12-12T12:30:00Z"), SP, null, 3)).isEqualTo("sábado, 12/12, às 09:30");
		assertThat(TextoDaOpcao.de(Instant.parse("2026-12-08T12:00:00Z"), SP, null, 1)).startsWith("terça, 08/12");
	}

	@Test
	void com_o_nome_so_quando_ha_mais_de_um_profissional_ativo_e_sem_artigo() {
		assertThat(TextoDaOpcao.de(Instant.parse("2026-12-10T18:00:00Z"), SP, "Carla", 2)).isEqualTo("quinta, 10/12, às 15:00, com Carla");
		assertThat(TextoDaOpcao.de(Instant.parse("2026-12-10T18:00:00Z"), SP, "Carla", 1)).doesNotContain("Carla");
	}

	@Test
	void o_fuso_da_agenda_define_o_dia() {
		Instant instante = Instant.parse("2026-12-10T12:00:00Z");
		assertThat(TextoDaOpcao.de(instante, ZoneId.of("America/Manaus"), null, 1)).isEqualTo("quinta, 10/12, às 08:00");
		assertThat(TextoDaOpcao.de(Instant.parse("2026-12-10T02:00:00Z"), ZoneId.of("America/Manaus"), null, 1)).startsWith("quarta, 09/12");
	}
}
