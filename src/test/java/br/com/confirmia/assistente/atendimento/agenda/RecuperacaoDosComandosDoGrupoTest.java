package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** CAG7.12: depois de uma queda o modelo não é chamado de novo; o comando recente sem resposta recebe a falha fixa uma vez; o já respondido só é concluído. */
class RecuperacaoDosComandosDoGrupoTest extends BaseDoGrupoDaAgenda {

	private static final java.time.Instant SUBIDA = java.time.Instant.parse("2026-10-16T17:30:00Z");

	@Autowired
	RecuperacaoDosComandosDoGrupo recuperacao;

	private void comando(String id, String resposta, String quando) {
		semearAg("INSERT INTO agenda_comando (numero_id, grupo_jid, wa_msg_id, resposta, criado_em) VALUES (" + numA + ", '" + GRUPO_INTERNO + "', '" + id
				+ "', "
				+ (resposta == null ? "NULL" : "'" + resposta + "'") + ", '" + quando + "')");
	}

	@Test
	void cag7_12_sem_resposta_recebe_a_falha_uma_vez_e_enviando_nao_refaz() {
		comando("recente", null, "2026-10-16T17:25:00Z");
		comando("enviando", "enviando", "2026-10-16T17:25:00Z");
		comando("velho", null, "2026-10-16T14:30:00Z");
		assertThat(recuperacao.recuperar(SUBIDA)).isEqualTo(3);
		assertThat(chamadas()).isEmpty();
		assertThat(aoGrupo()).containsExactly(TextosDoGrupo.FALHA);
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_comando WHERE desfecho IS NULL").query(Long.class).single()).isZero();
		assertThat(recuperacao.recuperar(SUBIDA)).isZero();
		assertThat(aoGrupo()).hasSize(1);
	}

	@Test
	void b4_comando_aberto_depois_da_subida_esta_em_curso_e_nunca_e_recuperado() {
		comando("em-curso", null, "2026-10-16T17:31:00Z");
		assertThat(recuperacao.recuperar(SUBIDA)).isZero();
		assertThat(aoGrupo()).isEmpty();
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_comando WHERE concluido_em IS NULL").query(Long.class).single()).isEqualTo(1);
	}
}
