package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * CAG4.2 e CAG4.3: a IA consulta os horários de verdade, oferece só o que a ferramenta devolveu, marca e responde com o texto que a ferramenta devolveu; com data e hora exatas livres
 * marca na hora, e ocupado a ferramenta devolve alternativas.
 */
class IaMarcandoTest extends BaseDaAgendaNaIa {

	@Test
	void cag4_2_sabado_a_noite_consulta_oferece_marca_e_responde_com_o_texto_da_ferramenta() {
		relogio.definir(LocalDateTime.of(2026, 10, 17, 23, 0, 0));
		ligar("ia_primeiro");

		roteiro(ferramenta("agenda_horarios", Map.of("servico_id", 1)), responder("Tenho segunda, 19/10, às 09:00 ou às 09:30. Qual prefere?"));
		cicloCom("quero cortar o cabelo");
		var primeira = chamadas();
		assertThat(primeira).as("uma chamada com a consulta e a segunda com o resultado").hasSize(2);
		var corpo1 = primeira.get(0).json();
		assertThat(corpo1.path("tools")).as("decidir, as cinco da agenda e a da lista de espera (ligada por padrão)").hasSize(7);
		assertThat(corpo1.path("tools").get(0).path("name").asString()).isEqualTo("decidir");
		assertThat(corpo1.path("tools").get(1).path("name").asString()).isEqualTo("agenda_horarios");
		assertThat(corpo1.path("tool_choice").path("type").asString()).isEqualTo("any");
		assertThat(corpo1.path("tool_choice").path("disable_parallel_tool_use").asBoolean()).isTrue();
		assertThat(corpo1.path("thinking").path("type").asString()).isEqualTo("disabled");
		assertThat(primeira.get(0).usuario()).contains("<agenda>").contains("<servico id=\"1\" duracao_min=\"60\">Corte.").contains("(sem expediente)");
		var mensagens2 = primeira.get(1).json().path("messages");
		assertThat(mensagens2).hasSize(3);
		assertThat(mensagens2.get(1).path("role").asString()).isEqualTo("assistant");
		assertThat(mensagens2.get(2).path("content").get(0).path("type").asString()).isEqualTo("tool_result");
		var resultado = mensagens2.get(2).path("content").get(0).path("content").asString();
		assertThat(resultado).contains("\"ok\":true").contains("segunda, 19/10, às 09:00").contains("2026-10-19T09:00-03:00");
		assertThat(enviadasAo(CLI)).containsExactly("Tenho segunda, 19/10, às 09:00 ou às 09:30. Qual prefere?");

		roteiro(ferramenta("agenda_marcar", Map.of("servico_id", 1, "inicio", "2026-10-19T09:00:00-03:00", "nome", "Ana")),
				responder("Marcado: segunda, 19/10, às 09:00. Até lá!"));
		cicloCom("pode ser às 9h");
		assertThat(contarDaAgenda("agenda_compromisso")).isEqualTo(1);
		var c = jdbc.sql("SELECT situacao, origem, contato_nome, wa_msg_id FROM agenda_compromisso").query().singleRow();
		assertThat(c.get("situacao")).isEqualTo("marcado");
		assertThat(c.get("origem")).isEqualTo("ia");
		assertThat(c.get("contato_nome")).isEqualTo("Ana");
		assertThat(contarDaAgenda("agenda_ocupacao")).isEqualTo(1);
		var depois = chamadas();
		assertThat(depois.get(3).json().path("messages").get(2).path("content").get(0).path("content").asString()).contains("\"ok\":true")
				.contains("\"texto\":\"segunda, 19/10, às 09:00\"");
		assertThat(enviadasAo(CLI)).last().asString().contains("segunda, 19/10, às 09:00");
		var json = pedidos().getLast().get("agenda_json").toString();
		assertThat(json).contains("\"voltas\":2").contains("\"acao\":\"marcar\"").contains("\"simulado\":false").doesNotContain("Ana");
	}

	@Test
	void cag4_3_data_e_hora_exatas_livres_marca_na_mesma_resposta_e_ocupada_devolve_alternativas() {
		ligar("ia_primeiro");
		roteiro(ferramenta("agenda_marcar", Map.of("servico_id", 1, "inicio", "2026-10-19T15:00:00-03:00", "nome", "Ana")),
				responder("Marcado: segunda, 19/10, às 15:00."));
		cicloCom("amanhã às 15h não, segunda às 15h");
		assertThat(contarDaAgenda("agenda_compromisso")).isEqualTo(1);
		assertThat(chamadas()).as("uma marcação e a resposta").hasSize(2);

		// outro contato pede o mesmo horário: ocupado, com alternativas, e a resposta só as oferece
		semearAg("DELETE FROM agenda_compromisso");
		long antes = chamadas().size();
		var outro = "5542999990002@s.whatsapp.net";
		roteiro(ferramenta("agenda_marcar", Map.of("servico_id", 1, "inicio", "2026-10-19T15:00:00-03:00", "nome", "Bia")),
				responder("Esse horário acabou de ser ocupado."));
		semearAg(
				"INSERT INTO agenda_compromisso (id, agenda_id, servico_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) VALUES (50, 1, 1, 'X', "
						+ "'2026-10-19T18:00:00Z', '2026-10-19T19:00:00Z', 'marcado', 'painel', now(), now())",
				"INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo) VALUES (50, 1, tstzrange('2026-10-19T18:00:00Z', '2026-10-19T19:00:00Z', '[)'))");
		clienteEm("atend-a", numA, outro, "oi");
		vencer();
		rodarAgendador();
		var chamadas = chamadas();
		assertThat(chamadas).hasSize((int) antes + 2);
		String resultado = chamadas.getLast().json().path("messages").get(2).path("content").get(0).path("content").asString();
		assertThat(resultado).contains("\"erro\":\"horario_ocupado\"").contains("alternativas");
		assertThat(contarDaAgenda("agenda_compromisso")).as("só o do outro").isEqualTo(1);
		assertThat(enviadasAo(outro)).as("a resposta não confirma nada").noneMatch(t -> t.startsWith("Marcado"));
	}
}
