package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** DA5: o número que dá o expediente à agenda padrão é o de menor id com pelo menos uma faixa de horário de verdade. */
class DadosIniciaisParaAAgendaTest extends BaseDoAtendimento {

	@Autowired
	DadosIniciaisParaAAgenda dados;

	@Test
	void pula_o_numero_com_horario_sem_nenhuma_faixa() {
		configs.garantirConfig(numA);
		configs.garantirConfig(numB);
		jdbc.sql("UPDATE atendimento_config SET horario_json = CAST(? AS jsonb), fuso = 'America/Manaus' WHERE numero_id = ?")
				.params("{\"seg\":[],\"feriados\":[]}", numA).update();
		jdbc.sql("UPDATE atendimento_config SET horario_json = CAST(? AS jsonb), fuso = 'America/Sao_Paulo' WHERE numero_id = ?")
				.params("{\"ter\":[[\"09:00\",\"12:00\"]]}", numB).update();
		assertThat(dados.horarioJson()).hasValueSatisfying(h -> assertThat(h).contains("09:00"));
		assertThat(dados.fuso()).contains("America/Sao_Paulo");
	}
}
