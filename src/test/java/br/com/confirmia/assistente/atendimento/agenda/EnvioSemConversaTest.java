package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** CAG5.8 (DG5.7): o compromisso sem conversa (marcado pelo painel ou pelo grupo, com telefone) sai pelo número certo, a conversa é criada uma vez e o compromisso passa a apontar para ela. */
class EnvioSemConversaTest extends BaseDaConfirmacao {

	private static final String TEL = "5531988880001";

	private Long conversaDoCompromisso(long id) {
		return jdbc.sql("SELECT conversa_id FROM agenda_compromisso WHERE id = ?").param(id).query(Long.class).optional().orElse(null);
	}

	@Test
	void cag5_8_cria_a_conversa_no_envio_liga_o_compromisso_e_nao_cria_de_novo() {
		long c = compromisso("Eva Lima", TEL, null, sexta(10, 0), "marcado");
		int antes = totalDeConversas();

		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(enviadasAo(TEL + SUFIXO)).hasSize(1);
		assertThat(enviadasAo(TEL + SUFIXO).getFirst()).startsWith("Oi, Eva! Confirmando seu horário de Corte amanhã, sexta, 16/10, às 10:00");
		assertThat(totalDeConversas()).isEqualTo(antes + 1);
		Long conversa = conversaDoCompromisso(c);
		assertThat(conversa).isNotNull();
		assertThat(jdbc.sql("SELECT numero_id FROM conversa WHERE id = ?").param(conversa).query(Long.class).single()).isEqualTo(numA);
		assertThat(passarEVoltar(300)).isZero();
		assertThat(totalDeConversas()).isEqualTo(antes + 1);
		assertThat(eventosDoSistema(c, "confirmacao_pedida")).isEqualTo(1);
	}

	@Test
	void cag5_8_acha_a_conversa_que_ja_existe_sem_o_nono_digito() {
		long existente = semearConversa(numA, "553188880002@s.whatsapp.net", "Fê", "ia");
		long c = compromisso("Fê", "5531988880002", null, sexta(10, 0), "marcado");
		int antes = totalDeConversas();
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(totalDeConversas()).isEqualTo(antes);
		assertThat(conversaDoCompromisso(c)).isEqualTo(existente);
		assertThat(enviadasAo("553188880002@s.whatsapp.net")).hasSize(1);
	}

	@Test
	void sem_whatsapp_fica_pulado_e_sem_telefone_tambem() {
		evo.semWhatsapp(TEL);
		long semZap = compromisso("Eva", TEL, null, sexta(10, 0), "marcado");
		long semTel = compromisso("Gil", null, null, sexta(11, 0), "marcado");
		for (int i = 0; i < 3; i++) {
			passarEVoltar(200);
		}
		assertThat(motivoDoEnvio(semZap, "confirmacao")).isEqualTo("sem_whatsapp");
		assertThat(motivoDoEnvio(semTel, "confirmacao")).isEqualTo("sem_telefone");
		assertThat(envios()).isEmpty();
	}
}
