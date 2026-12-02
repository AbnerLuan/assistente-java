package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.webhook.BaseDaConversa.Msg;

/** CAG7.3 (a mesma mensagem não roda duas vezes) e CAG7.8/7.9 (limite por hora: um aviso, depois silêncio). */
class IdempotenciaELimitesDoGrupoTest extends BaseDoGrupoDaAgenda {

	@Test
	void cag7_3_o_mesmo_wa_msg_id_nao_roda_duas_vezes() {
		roteiro(ferramenta("responder", resp("Nada hoje.", false)), ferramenta("responder", resp("Nada hoje.", false)));
		Msg m = msg(GRUPO_INTERNO, "ID-REPETIDO").participant(MEMBRO).texto("agenda hoje");
		postar("atend-a", m);
		assentar();
		postar("atend-a", m);
		assentar();
		assertThat(chamadas()).hasSize(1);
		assertThat(comandos()).isEqualTo(1);
		assertThat(aoGrupo()).hasSize(1);
	}

	@Test
	void cag7_8_o_61o_comando_da_hora_recebe_um_aviso_e_os_seguintes_ficam_sem_resposta() {
		for (int i = 0; i < 60; i++) {
			semearAg("INSERT INTO agenda_comando (numero_id, grupo_jid, wa_msg_id, desfecho, criado_em, concluido_em) VALUES (" + numA + ", '" + GRUPO_INTERNO
					+ "', 'antigo" + i
					+ "', 'executado', now(), now())");
		}
		roteiro(ferramenta("responder", resp("oi", false)));
		equipeDiz("agenda hoje");
		assertThat(chamadas()).isEmpty();
		assertThat(aoGrupo()).containsExactly(TextosDoGrupo.LIMITE);
		equipeDiz("agenda amanhã");
		assertThat(aoGrupo()).hasSize(1);
		assertThat(desfechoDoUltimo()).isEqualTo("limite");
	}
}
