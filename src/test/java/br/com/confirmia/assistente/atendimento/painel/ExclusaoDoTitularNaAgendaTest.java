package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * CAG1.18: depois de {@code DELETE /api/atendimento/contatos/{numero_id}/{jid}}, os compromissos da conversa e os sem conversa com o telefone do titular (com e sem o nono dígito) nas
 * agendas apontadas pelo número têm nome "(apagado)", telefone nulo e observação vazia (e o livre, o título "(apagado)"), com horário, serviço, situação, ocupações e eventos intactos;
 * compromissos de outro número ou de outro telefone não mudam; a resposta da rota é a de hoje.
 */
class ExclusaoDoTitularNaAgendaTest extends BaseDoPainelDoAtendimento {

	private long conversa;

	private void compromisso(long id, long agenda, String servico, Long conversaId, String nome, String telefone, String titulo, String hora) {
		jdbc.sql(
				"INSERT INTO agenda_compromisso (id, agenda_id, servico_id, titulo, conversa_id, contato_nome, contato_telefone, inicio, fim, situacao, origem, observacao, criado_em, "
						+ "atualizado_em) VALUES (?, ?, " + servico + ", ?, ?, ?, ?, '2026-12-10T" + hora + ":00Z', '2026-12-10T" + hora.substring(0, 2)
						+ ":50:00Z', 'marcado', 'painel', 'observação "
						+ "do " + nome + "', now(), now())")
				.params(id, agenda, titulo, conversaId, nome, telefone).update();
	}

	@BeforeEach
	void semear() {
		conversa = conversaDoAtendimento(numA, CLI, "ia", "Ana");
		jdbc.sql("INSERT INTO agenda (id, nome, fuso, criado_em, atualizado_em) VALUES (1, 'A', 'America/Sao_Paulo', now(), now())").update();
		jdbc.sql("INSERT INTO agenda (id, nome, fuso, criado_em, atualizado_em) VALUES (2, 'B', 'America/Sao_Paulo', now(), now())").update();
		jdbc.sql("INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (?, 1)").param(numA).update();
		jdbc.sql("INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (?, 2)").param(numB).update();
		jdbc.sql("INSERT INTO agenda_recurso (id, agenda_id, tipo, nome) VALUES (1, 1, 'profissional', 'Carla')").update();
		jdbc.sql("INSERT INTO agenda_servico (id, agenda_id, nome, duracao_min) VALUES (1, 1, 'Corte', 50)").update();
		compromisso(1, 1, "1", conversa, "Ana", CLI_TEL, "", "10");
		compromisso(2, 1, "1", null, "Ana (sem nono dígito)", "554299990001", "", "11");
		compromisso(3, 1, "1", null, "Outra pessoa", "5542999990002", "", "12");
		compromisso(4, 2, "NULL", null, "Ana na outra agenda", CLI_TEL, "Reunião na outra", "13");
		compromisso(5, 1, "NULL", null, "Ana (livre)", CLI_TEL, "Reunião com a Ana", "14");
		for (int id = 1; id <= 5; id++) {
			if (id != 4) {
				jdbc.sql("INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo) VALUES (?, 1, tstzrange('2026-12-10T" + (9 + id)
						+ ":00:00Z', '2026-12-10T" + (9 + id)
						+ ":50:00Z', '[)'))").param(id).update();
			}
			jdbc.sql("INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) VALUES (?, 'criado', 'painel', now())").param(id).update();
		}
	}

	private String linha(long id) {
		return jdbc.sql(
				"SELECT contato_nome || '|' || COALESCE(contato_telefone, 'NULO') || '|' || observacao || '|' || titulo || '|' || COALESCE(conversa_id::text, 'NULO') "
						+ "FROM agenda_compromisso WHERE id = ?")
				.param(id).query(String.class).single();
	}

	@Test
	void cag1_18_anonimiza_o_titular_e_deixa_o_resto() {
		String horarios = jdbc.sql(
				"SELECT string_agg(id || ':' || inicio || ':' || fim || ':' || situacao || ':' || COALESCE(servico_id::text, '-'), ',' ORDER BY id) FROM agenda_compromisso")
				.query(String.class).single();

		var r = delete("/contatos/" + numA + "/" + CLI_TEL);

		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).as("a resposta é a de hoje, sem chave nova")
				.isEqualTo("{\"conversas\":1,\"assistente_fios\":0,\"mensagens\":0,\"pedidos\":0,\"eventos\":0,\"uso_anonimizado\":0}");
		assertThat(conversaId(numA, CLI)).isNull();
		assertThat(linha(1)).isEqualTo("(apagado)|NULO||" + "|NULO");
		assertThat(linha(2)).as("o telefone sem o nono dígito").isEqualTo("(apagado)|NULO||" + "|NULO");
		assertThat(linha(5)).as("o compromisso livre perde o título").isEqualTo("(apagado)|NULO||(apagado)|NULO");
		assertThat(linha(3)).as("outro telefone").isEqualTo("Outra pessoa|5542999990002|observação do Outra pessoa||NULO");
		assertThat(linha(4)).as("agenda de outro número")
				.isEqualTo("Ana na outra agenda|" + CLI_TEL + "|observação do Ana na outra agenda|Reunião na outra|NULO");
		assertThat(jdbc.sql(
				"SELECT string_agg(id || ':' || inicio || ':' || fim || ':' || situacao || ':' || COALESCE(servico_id::text, '-'), ',' ORDER BY id) FROM agenda_compromisso")
				.query(String.class).single()).as("horário, serviço e situação ficam").isEqualTo(horarios);
		assertThat(contar("agenda_ocupacao", "1 = 1")).isEqualTo(4);
		assertThat(contar("agenda_evento", "1 = 1")).isEqualTo(5);
	}
}
