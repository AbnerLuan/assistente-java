package br.com.confirmia.assistente.agenda.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** A4 (quarta volta da AG5): o padrão da hora do aviso cai dentro da janela de envio configurada. */
class AvisoPadraoNaJanelaTest {

	private static String padrao(String inicio, String fim) {
		var servico = new ConfiguracaoDaAgendaPadrao(null, null, null, null, Clock.systemUTC(), "");
		ReflectionTestUtils.setField(servico, "janelaInicio", inicio);
		ReflectionTestUtils.setField(servico, "janelaFim", fim);
		return servico.avisoPadraoNaJanela();
	}

	@Test
	void com_a_janela_padrao_ou_que_cabe_o_08_30_fica() {
		assertThat(padrao("08:00", "20:00")).isEqualTo("08:30");
		assertThat(padrao("07:00", "19:00")).isEqualTo("08:30");
	}

	@Test
	void janela_que_abre_depois_das_08_30_usa_o_inicio_mais_30_minutos() {
		assertThat(padrao("09:00", "20:00")).isEqualTo("09:30");
		assertThat(padrao("10:15", "18:00")).isEqualTo("10:45");
	}

	@Test
	void janela_curta_limita_ao_ultimo_minuto_antes_do_fim() {
		assertThat(padrao("09:00", "09:20")).isEqualTo("09:19");
	}

	@Test
	void janela_que_fecha_antes_das_08_30_usa_o_inicio_mais_30_minutos_limitado() {
		assertThat(padrao("06:00", "08:00")).isEqualTo("06:30");
		assertThat(padrao("06:00", "06:10")).isEqualTo("06:09");
	}
}
