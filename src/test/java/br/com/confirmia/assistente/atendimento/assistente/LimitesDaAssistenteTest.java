package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.agentes.PonteDaAssistente;

/**
 * CA17.6 (limites, at.py:607-615), contando só papel = 'user': 30 por pessoa na última hora e 300 por instalação desde a
 * meia-noite do Clock; 400 respostas não contam; a pergunta que falhou na API conta; 40 perguntas simultâneas dão 30 respostas e
 * 10 recusas 429, com 30 chamadas à falsa (D10: conferência dos limites e gravação da pergunta numa transação BEGIN IMMEDIATE).
 */
@Timeout(120)
class LimitesDaAssistenteTest extends BaseDaAssistente {

	// port: test_spec42_assistente.py::test_ca42_9_a_31a_pergunta_da_hora_da_mesma_pessoa_da_429_sem_chamar_a_api
	@Test
	void ca17_6_a_31a_pergunta_da_hora_da_mesma_pessoa_da_429_sem_chamar_a_api() {
		semearPerguntas(29, 30, null, "master");
		ok(perguntar("oi"));
		assertThat(chamadas()).hasSize(1);
		long antes = totalDeLinhas();
		var r = perguntar("oi");
		assertThat(r.status()).isEqualTo(429);
		assertThat(r.corpo()).isEqualTo("{\"detail\":\"" + TEXTO_LIMITE + "\"}");
		assertThat(chamadas()).hasSize(1);
		assertThat(totalDeLinhas()).isEqualTo(antes);
	}

	// port: test_spec42_assistente.py::test_ca42_9_outra_pessoa_nao_sofre_o_limite_da_hora_de_quem_estourou
	@Test
	void ca17_6_outra_pessoa_nao_sofre_o_limite_da_hora_de_quem_estourou() {
		var t = usuario("tecnica", SO_ASSISTENTE);
		semearPerguntas(30, 5, null, "master");
		assertThat(perguntar("oi").status()).isEqualTo(429);
		ok(perguntar("oi", null, t.token()));
	}

	// port: test_spec42_assistente.py::test_ca42_9_perguntas_de_mais_de_uma_hora_nao_contam_na_hora
	@Test
	void ca17_6_perguntas_de_61_minutos_atras_nao_contam_na_hora() {
		semearPerguntas(30, 61, null, "master");
		ok(perguntar("oi"));
	}

	// port: test_spec42_assistente.py::test_ca42_9_a_301a_do_dia_na_instalacao_da_429_mesmo_de_outra_pessoa
	@Test
	void ca17_6_a_301a_do_dia_na_instalacao_da_429_para_todos() {
		var t = usuario("tecnica", SO_ASSISTENTE);
		semearPerguntas(150, 60 * 5, null, "master");
		semearPerguntas(149, 60 * 4, 99L, "outro");
		ok(perguntar("oi", null, t.token()));
		assertThat(chamadas()).hasSize(1);
		var r = perguntar("oi", null, t.token());
		assertThat(r.status()).isEqualTo(429);
		assertThat(r.detail()).isEqualTo(TEXTO_LIMITE);
		assertThat(perguntar("oi").status()).as("o master também").isEqualTo(429);
		assertThat(chamadas()).hasSize(1);
	}

	// port: test_spec42_assistente.py::test_ca42_9_perguntas_de_ontem_nao_contam_no_dia
	@Test
	void ca17_6_perguntas_de_23h30_de_ontem_nao_contam_no_dia() {
		semearPerguntas(300, 60 * 15, null, "master");
		ok(perguntar("oi"));
	}

	// port: test_spec42_assistente.py::test_ca42_9_respostas_do_assistente_nao_contam_como_pergunta
	@Test
	void ca17_6_400_respostas_do_assistente_nao_contam_como_pergunta() {
		for (int i = 0; i < 400; i++) {
			jdbc.sql("INSERT INTO assistente_tecnica_mensagem (fio_id, usuario_id, login, papel, texto, criado_em) VALUES ('f', NULL, 'master', "
					+ "'assistant', 'r', ?)").param(agoraMenos(5, false)).update();
		}
		ok(perguntar("oi"));
	}

	// port: test_spec42_assistente.py::test_ca42_9_pergunta_que_falhou_na_api_conta_no_limite
	@Test
	void ca17_6_pergunta_que_falhou_na_api_conta_no_limite() {
		semearPerguntas(29, 5, null, "master");
		roteiro(PonteDaAssistente.erroSemRetentativa(500));
		ok(perguntar("oi"));
		assertThat(perguntar("oi").status()).isEqualTo(429);
	}

	// port: test_spec42_assistente.py::test_ca42_9_limite_de_hora_passa_a_valer_de_novo_com_o_tempo
	@Test
	void ca17_6_limite_de_hora_volta_depois_de_56_minutos() {
		semearPerguntas(30, 5, null, "master");
		assertThat(perguntar("oi").status()).isEqualTo(429);
		relogio.avancar(Duration.ofMinutes(56));
		ok(perguntar("oi"));
	}

	// port: test_spec42_assistente.py::test_ca42_9_rajada_concorrente_nao_passa_do_limite
	@Test
	void ca17_6_rajada_de_40_perguntas_simultaneas_dao_30_respostas_e_10_recusas() {
		PonteDaAssistente.padrao(PonteDaAssistente.texto("ok\nFontes: x").atrasada(10));
		List<Resp> rs = emParaleloPerguntas(40, "p", tokenDoDono);
		assertThat(rs.stream().filter(r -> r.status() == 200).count()).isEqualTo(30);
		var recusas = rs.stream().filter(r -> r.status() == 429).toList();
		assertThat(recusas).hasSize(10);
		assertThat(recusas).allMatch(r -> r.detail().equals(TEXTO_LIMITE));
		assertThat(chamadas()).hasSize(30);
		assertThat(linhas().stream().filter(m -> "user".equals(m.get("papel"))).count()).isEqualTo(30);
	}

	@Test
	void ca17_6_a_conferencia_e_por_usuario_id_e_nao_por_login_e_o_dono_conta_com_usuario_nulo() {
		var t = usuario("tecnica", SO_ASSISTENTE);
		semearPerguntas(30, 5, t.id(), "tecnica");
		assertThat(perguntar("oi", null, t.token()).status()).isEqualTo(429);
		ok(perguntar("oi"));
	}
}
