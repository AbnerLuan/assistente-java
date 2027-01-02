package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

/** CAGD.3 e CAGD.4 (grupo): com o grupo sem prefixo toda mensagem é para o agente, e a conversa que não é pedido fica sem resposta; desligado, nada muda. */
class GrupoSemPrefixoTest extends BaseDoAgente {

	private void semPrefixo() {
		semearAg("UPDATE agenda SET grupo_sem_prefixo = true");
	}

	private static Map<String, Object> ignorar() {
		return Map.of("texto", "-", "pergunta", false, "ignorar", true);
	}

	@Test
	void cagd3_mensagem_comum_e_tratada_sem_o_prefixo() {
		semPrefixo();
		roteiro(ferramenta("agenda_do_dia", Map.of("data", "2026-10-22")), ferramenta("responder", resp("ok", false)));
		equipeDiz("como está quinta?");
		assertThat(aoGrupo()).hasSize(1);
		assertThat(chamadas().getFirst().json().toString()).contains("<canal>grupo sem prefixo</canal>");
	}

	@Test
	void cagd3_conversa_que_nao_e_pedido_nao_gera_resposta() {
		semPrefixo();
		roteiro(ferramenta("responder", ignorar()));
		equipeDiz("gente, alguém viu a chave?");
		assertThat(aoGrupo()).isEmpty();
		assertThat(desfechoDoUltimo()).isEqualTo("ignorado");
	}

	@Test
	void cagd3_ignorar_nao_vale_depois_de_uma_escrita() {
		semPrefixo();
		long id = marcadoNaSegunda(70, "Maria");
		roteiro(ferramenta("agenda_cancelar", Map.of("compromisso_id", id)), ferramenta("responder", ignorar()));
		equipeDiz("cancela a Maria");
		assertThat(aoGrupo()).hasSize(1);
		assertThat(aoGrupo().getFirst()).startsWith("❌");
	}

	@Test
	void cagd3_desligado_continua_a_regra_do_prefixo() {
		equipeDiz("como está quinta?");
		assertThat(chamadas()).isEmpty();
		assertThat(comandos()).isZero();
		assertThat(aoGrupo()).isEmpty();
	}

	@Test
	void cagd4_audio_do_grupo_com_prefixo_exigido_nao_e_baixado() {
		audioDiz(GRUPO_INTERNO, MEMBRO, "agenda como está quinta?");
		assertThat(evo.chamadas("midia")).isEmpty();
		assertThat(comandos()).isZero();
		assertThat(aoGrupo()).isEmpty();
	}

	@Test
	void cagd4_audio_do_grupo_sem_prefixo_e_tratado() {
		semPrefixo();
		roteiro(ferramenta("agenda_do_dia", Map.of("data", "2026-10-22")), ferramenta("responder", resp("ok", false)));
		audioDiz(GRUPO_INTERNO, MEMBRO, "como está quinta?");
		assertThat(evo.chamadas("midia")).hasSize(1);
		assertThat(aoGrupo()).hasSize(1);
	}
}
