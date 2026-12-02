package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** CAG7.12: depois de uma queda o modelo não é chamado de novo; o comando recente sem resposta recebe a falha fixa uma vez; o já respondido só é concluído. */
class RecuperacaoDosComandosDoGrupoTest extends BaseDoGrupoDaAgenda {

	@Autowired
	RecuperacaoDosComandosDoGrupo recuperacao;

	private void comando(String id, String resposta, String quando) {
		semearAg("INSERT INTO agenda_comando (numero_id, grupo_jid, wa_msg_id, resposta, criado_em) VALUES (" + numA + ", '" + GRUPO_INTERNO + "', '" + id + "', "
				+ (resposta == null ? "NULL" : "'" + resposta + "'") + ", '" + quando + "')");
	}

	@Test
	void cag7_12_sem_resposta_recebe_a_falha_uma_vez_e_enviando_nao_refaz() {
		comando("recente", null, "2026-10-16T17:25:00Z");
		comando("enviando", "enviando", "2026-10-16T17:25:00Z");
		comando("velho", null, "2026-10-16T14:30:00Z");
		assertThat(recuperacao.recuperar()).isEqualTo(3);
		assertThat(chamadas()).isEmpty();
		assertThat(aoGrupo()).containsExactly(TextosDoGrupo.FALHA);
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_comando WHERE desfecho IS NULL").query(Long.class).single()).isZero();
		assertThat(recuperacao.recuperar()).isZero();
		assertThat(aoGrupo()).hasSize(1);
	}
}
