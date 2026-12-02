package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** CAG7.1 (portão e log), CAG7.3 (dois números no mesmo grupo), CAG7.4 (o bot e os outros números dele), CAG7.8 (cliente suspenso) e a escolha de quem trata o grupo (B1). */
class PortaDoGrupoTest extends BaseDoGrupoDaAgenda {

	private void doisNumerosNoGrupo() {
		semearAg("INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (" + numB + ", 1)");
		config(numB, "grupo_interno_jid", GRUPO_INTERNO);
	}

	@Test
	void cag7_1_agenda_desligada_ou_funcao_desligada_nao_chama_o_modelo() {
		roteiro(ferramenta("responder", resp("oi", false)));
		semearAg("UPDATE agenda SET ativa = false WHERE id = 1");
		equipeDiz("agenda hoje");
		assertThat(chamadas()).isEmpty();
		semearAg("UPDATE agenda SET ativa = true WHERE id = 1");
		ligarAFuncao(false);
		equipeDiz("agenda hoje");
		assertThat(chamadas()).isEmpty();
		assertThat(comandos()).isZero();
		assertThat(aoGrupo()).isEmpty();
	}

	@Test
	void cag7_1_o_texto_do_comando_nunca_vai_ao_log() {
		roteiro(ferramenta("responder", resp("ok", false)));
		equipeDiz("agenda TEXTO-SECRETO-DO-COMANDO hoje");
		equipeDiz("conversa do grupo TEXTO-SECRETO-IGNORADO");
		assertThat(log.tudo()).doesNotContain("TEXTO-SECRETO-DO-COMANDO").doesNotContain("TEXTO-SECRETO-IGNORADO");
	}

	@Test
	void cag7_3_dois_numeros_no_mesmo_grupo_um_so_trata() {
		doisNumerosNoGrupo();
		roteiro(ferramenta("responder", resp("Nada hoje.", false)), ferramenta("responder", resp("Nada hoje.", false)));
		var m = msg(GRUPO_INTERNO, "MESMO-ID").participant(MEMBRO).texto("agenda hoje");
		postar("atend-a", m);
		postar("atend-b", m);
		assentar();
		assertThat(chamadas()).hasSize(1);
		assertThat(comandos()).isEqualTo(1);
		assertThat(aoGrupo()).hasSize(1);
	}

	@Test
	void b1_o_menor_id_sem_agenda_ou_desconectado_nao_segura_o_grupo() {
		roteiro(ferramenta("responder", resp("A", false)), ferramenta("responder", resp("B", false)));
		// 1) numA (menor id) sem agenda; numB com agenda no mesmo grupo: numB trata
		semearAg("DELETE FROM agenda_numero WHERE numero_id = " + numA, "INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (" + numB + ", 1)");
		config(numB, "grupo_interno_jid", GRUPO_INTERNO);
		postar("atend-b", msg(GRUPO_INTERNO, "B1-A").participant(MEMBRO).texto("agenda hoje"));
		assentar();
		assertThat(comandos()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT numero_id FROM agenda_comando").query(Long.class).single()).isEqualTo(numB);
		// 2) numA com agenda mas desconectado: numB continua tratando
		semearAg("INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (" + numA + ", 1)");
		PostgresDeTeste.compartilhado().semearComoDono(1, "UPDATE numero SET status = 'desconectado' WHERE id = " + numA);
		postar("atend-b", msg(GRUPO_INTERNO, "B1-B").participant(MEMBRO).texto("agenda hoje de novo"));
		assentar();
		assertThat(comandos()).isEqualTo(2);
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_comando WHERE numero_id = " + numB).query(Long.class).single()).isEqualTo(2);
	}

	@Test
	void cag7_4_mensagem_de_outro_numero_do_bot_ou_ja_enviada_pelo_bot_e_ignorada() {
		roteiro(ferramenta("responder", resp("oi", false)));
		postar("atend-a", msg(GRUPO_INTERNO, "DO-OUTRO").participant(B_JID).texto("agenda hoje"));
		assentar();
		semearAg("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (" + numA + ", 'ENVIADA-PELO-BOT', now())");
		postar("atend-a", msg(GRUPO_INTERNO, "ENVIADA-PELO-BOT").participant(MEMBRO).texto("agenda hoje"));
		assentar();
		assertThat(chamadas()).isEmpty();
		assertThat(comandos()).isZero();
	}

	@Test
	void cag7_8_cliente_suspenso_nao_trata_comando() {
		roteiro(ferramenta("responder", resp("oi", false)));
		PostgresDeTeste.compartilhado().semearComoDono(1, "UPDATE cliente SET situacao = 'suspenso' WHERE id = 1");
		try {
			equipeDiz("agenda hoje");
		}
		finally {
			PostgresDeTeste.compartilhado().semearComoDono(1, "UPDATE cliente SET situacao = 'ativo' WHERE id = 1");
		}
		assertThat(chamadas()).isEmpty();
		assertThat(comandos()).isZero();
		assertThat(aoGrupo()).isEmpty();
	}
}
