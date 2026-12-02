package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** CAG7.1 e CAG7.4: só a mensagem do grupo certo, com o prefixo "agenda" (ou citando pergunta nossa), de quem não é o bot, chega ao modelo; o resto do grupo segue ignorado. */
class EntradaDoGrupoTest extends BaseDoGrupoDaAgenda {

	@Test
	void prefixo_sem_acento_nem_maiuscula_vale_e_agendamento_nao() {
		assertThat(EntradaDoGrupo.comPrefixo("Agenda: hoje")).isTrue();
		assertThat(EntradaDoGrupo.comPrefixo("  AGENDA")).isTrue();
		assertThat(EntradaDoGrupo.comPrefixo("agenda, o que tem?")).isTrue();
		assertThat(EntradaDoGrupo.comPrefixo("agendamento de amanhã")).isFalse();
		assertThat(EntradaDoGrupo.comPrefixo("vamos ver a agenda")).isFalse();
	}

	@Test
	void cag7_1_conversa_do_grupo_sem_o_prefixo_nao_chama_o_modelo_nem_grava() {
		roteiro(ferramenta("responder", resp("oi", false)));
		equipeDiz("bom dia pessoal, a agenda de hoje está cheia");
		assertThat(chamadas()).isEmpty();
		assertThat(comandos()).isZero();
		assertThat(aoGrupo()).isEmpty();
	}

	@Test
	void cag7_1_com_o_prefixo_responde_no_grupo_e_grava_o_comando() {
		roteiro(ferramenta("responder", resp("Hoje não há compromissos.", false)));
		equipeDiz("agenda o que tem hoje?");
		assertThat(chamadas()).hasSize(1);
		assertThat(aoGrupo()).containsExactly("Hoje não há compromissos.");
		assertThat(comandos()).isEqualTo(1);
		assertThat(desfechoDoUltimo()).isEqualTo("executado");
	}

	@Test
	void cag7_4_outro_grupo_ou_grupo_nao_configurado_e_ignorado() {
		roteiro(ferramenta("responder", resp("oi", false)));
		postar("atend-a", msg("120363999999999999@g.us").participant(MEMBRO).texto("agenda hoje"));
		config(numA, "grupo_interno_jid", null);
		equipeDiz("agenda hoje");
		assertThat(chamadas()).isEmpty();
		assertThat(comandos()).isZero();
	}

	@Test
	void cag7_4_mensagem_do_proprio_bot_e_ignorada() {
		roteiro(ferramenta("responder", resp("oi", false)));
		postar("atend-a", msg(GRUPO_INTERNO).deMim().texto("agenda hoje"));
		assentar();
		assertThat(chamadas()).isEmpty();
		assertThat(comandos()).isZero();
	}
}
