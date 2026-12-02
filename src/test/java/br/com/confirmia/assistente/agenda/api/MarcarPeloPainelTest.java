package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAG3.9 (spec AG3, DAG3.7 a DAG3.9): marcar com o contato da conversa (nome editável, telefone da conversa, só de número apontado para a agenda), com contato novo (telefone em dígitos), o
 * compromisso livre (título, duração e quem atende obrigatórios), "qualquer um" completado pelo servidor e a observação que fica no compromisso.
 */
class MarcarPeloPainelTest extends BaseDoCalendario {

	private static String corpoLivre(String extra) {
		return "{\"servico_id\":null," + extra + "\"inicio\":\"2026-10-16T10:00\",\"contato\":{\"nome\":\"Equipe\"},\"observacao\":\"\",\"encaixe\":false}";
	}

	@Test
	void cag3_9_contato_da_conversa_grava_a_conversa_o_nome_editavel_e_o_telefone_dela() {
		long conversa = conversa(JID_ANA, "Ana Souza");
		var r = post(recepcao, "/compromissos",
				"{\"servico_id\":" + limpeza + ",\"inicio\":\"2026-10-16T10:00\",\"recursos\":{},\"contato\":{\"conversa_id\":" + conversa
						+ ",\"nome\":\"Ana S.\",\"telefone\":\"5511000000000\"},\"observacao\":\"\",\"encaixe\":false}");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		var contato = corpo(r).get("contato");
		assertThat(contato.get("conversa_id").asLong()).isEqualTo(conversa);
		assertThat(contato.get("nome").asString()).as("o nome pode ser trocado na tela").isEqualTo("Ana S.");
		assertThat(contato.get("telefone").asString()).as("o telefone é o da conversa, não o do corpo").isEqualTo("5542999990001");
		// sem o nome no corpo, vale o da conversa
		var semNome = post(recepcao, "/compromissos",
				"{\"servico_id\":" + limpeza + ",\"inicio\":\"2026-10-16T14:00\",\"recursos\":{},\"contato\":{\"conversa_id\":" + conversa
						+ "},\"observacao\":\"\",\"encaixe\":false}");
		assertThat(status(semNome)).as(texto(semNome)).isEqualTo(201);
		assertThat(corpo(semNome).get("contato").get("nome").asString()).isEqualTo("Ana Souza");
		assertThat(comoSuperusuario("SELECT count(*) FROM agenda_compromisso WHERE conversa_id = " + conversa + " AND origem = 'painel'")).isEqualTo("2");
	}

	@Test
	void cag3_9_conversa_de_numero_nao_apontado_ou_que_nao_existe_e_422_em_body_contato_conversa_id() {
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (202, 'atend-c2-202', 'Outro', '5500000000202', 'conectado', now())",
				"INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, criada_em) VALUES (202, '5542999990009@s.whatsapp.net', 'Fora', 'individual', 'MODULO', NULL, 'atendimento', true, now())");
		long fora = Long.parseLong(comoSuperusuario("SELECT id FROM conversa WHERE tenant_id = 2 AND numero_id = 202"));
		for (long id : new long[]{fora, 999999}) {
			var r = post(recepcao, "/compromissos",
					"{\"servico_id\":" + limpeza + ",\"inicio\":\"2026-10-16T10:00\",\"recursos\":{},\"contato\":{\"conversa_id\":" + id
							+ ",\"nome\":\"X\"},\"observacao\":\"\",\"encaixe\":false}");
			assertThat(status(r)).isEqualTo(422);
			assertThat(corpo(r).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"contato\",\"conversa_id\"]");
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM agenda_compromisso WHERE tenant_id = 2")).isEqualTo("0");
	}

	@Test
	void cag3_9_contato_novo_grava_nome_e_telefone_normalizado_sem_conversa() {
		var r = post(recepcao, "/compromissos",
				"{\"servico_id\":" + limpeza
						+ ",\"inicio\":\"2026-10-16T10:00\",\"recursos\":{},\"contato\":{\"nome\":\"  Bia Nova  \",\"telefone\":\"(42) 99999-8888\"},"
						+ "\"observacao\":\"\",\"encaixe\":false}");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("contato").get("nome").asString()).isEqualTo("Bia Nova");
		assertThat(corpo(r).get("contato").get("telefone").asString()).isEqualTo("5542999998888");
		assertThat(corpo(r).get("contato").get("conversa_id").isNull()).isTrue();
		var estrangeiro = post(recepcao, "/compromissos",
				"{\"servico_id\":" + limpeza
						+ ",\"inicio\":\"2026-10-16T14:00\",\"recursos\":{},\"contato\":{\"nome\":\"Cris\",\"telefone\":\"+1 415 555 1234\"},"
						+ "\"observacao\":\"\",\"encaixe\":false}");
		assertThat(corpo(estrangeiro).get("contato").get("telefone").asString()).isEqualTo("14155551234");
		var curto = post(recepcao, "/compromissos",
				"{\"servico_id\":" + limpeza + ",\"inicio\":\"2026-10-16T16:00\",\"recursos\":{},\"contato\":{\"nome\":\"Dani\",\"telefone\":\"123\"},"
						+ "\"observacao\":\"\",\"encaixe\":false}");
		assertThat(status(curto)).isEqualTo(422);
		assertThat(corpo(curto).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"contato\",\"telefone\"]");
		var semNome = post(recepcao, "/compromissos",
				"{\"servico_id\":" + limpeza + ",\"inicio\":\"2026-10-16T16:00\",\"recursos\":{},\"contato\":{},\"observacao\":\"\",\"encaixe\":false}");
		assertThat(corpo(semNome).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"contato\",\"nome\"]");
	}

	@Test
	void cag3_9_compromisso_livre_exige_titulo_duracao_e_quem_atende() {
		var semTitulo = post(recepcao, "/compromissos", corpoLivre("\"duracao_min\":45,\"recursos\":{\"profissional\":" + carla + "},"));
		assertThat(status(semTitulo)).isEqualTo(422);
		assertThat(corpo(semTitulo).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"titulo\"]");
		var semDuracao = post(recepcao, "/compromissos", corpoLivre("\"titulo\":\"Reunião\",\"recursos\":{\"profissional\":" + carla + "},"));
		assertThat(corpo(semDuracao).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"duracao_min\"]");
		var semRecurso = post(recepcao, "/compromissos", corpoLivre("\"titulo\":\"Reunião\",\"duracao_min\":45,\"recursos\":{},"));
		assertThat(status(semRecurso)).isEqualTo(422);
		assertThat(corpo(semRecurso).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"recursos\"]");
		var duracaoAlta = post(recepcao, "/compromissos",
				corpoLivre("\"titulo\":\"Reunião\",\"duracao_min\":481,\"recursos\":{\"profissional\":" + carla + "},"));
		assertThat(corpo(duracaoAlta).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"duracao_min\"]");

		var ok = post(recepcao, "/compromissos", corpoLivre("\"titulo\":\"Reunião\",\"duracao_min\":45,\"recursos\":{\"profissional\":" + carla + "},"));
		assertThat(status(ok)).as(texto(ok)).isEqualTo(201);
		var c = corpo(ok);
		assertThat(c.get("servico").isNull()).isTrue();
		assertThat(c.get("titulo").asString()).isEqualTo("Reunião");
		assertThat(c.get("hora_fim_local").asString()).isEqualTo("10:45");
		assertThat(c.get("recursos").get(0).get("id").asLong()).isEqualTo(carla);
	}

	@Test
	void cag3_9_qualquer_um_e_completado_pelo_servidor_segundo_a_distribuicao() {
		var bia = post(responsavel, "/recursos", "{\"tipo\":\"profissional\",\"nome\":\"Bia\"}");
		assertThat(status(bia)).as(texto(bia)).isEqualTo(201);
		var primeira = marcar("2026-10-16T10:00", "Ana Teste");
		var segunda = marcar("2026-10-16T10:00", "Bia Teste");
		assertThat(primeira.get("recursos")).hasSize(1);
		assertThat(segunda.get("recursos")).hasSize(1);
		assertThat(primeira.get("recursos").get(0).get("id").asLong()).as("com os dois livres, a de menor ordem").isEqualTo(carla);
		assertThat(segunda.get("recursos").get(0).get("id").asLong()).as("o horário da primeira está tomado: a outra atende").isNotEqualTo(carla);
		// a prévia completa "qualquer" pela mesma regra e diz quem atenderia
		var previa = post(recepcao, "/compromissos/previa", corpoDeMarcar(limpeza, "2026-10-16T15:00", "Cris Teste"));
		assertThat(corpo(previa).get("recursos")).hasSize(1);
		assertThat(corpo(previa).get("conflitos")).isEmpty();
	}

	@Test
	void cag3_9_a_observacao_fica_no_compromisso_ate_300_caracteres_e_a_origem_e_painel() {
		var r = post(recepcao, "/compromissos", "{\"servico_id\":" + limpeza
				+ ",\"inicio\":\"2026-10-16T10:00\",\"recursos\":{},\"contato\":{\"nome\":\"Ana\"},\"observacao\":\"Prefere sala 2\",\"encaixe\":false}");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("observacao").asString()).isEqualTo("Prefere sala 2");
		assertThat(corpo(r).get("origem").asString()).isEqualTo("painel");
		assertThat(corpo(r).get("situacao").asString()).isEqualTo("marcado");
		var longa = post(recepcao, "/compromissos",
				"{\"servico_id\":" + limpeza + ",\"inicio\":\"2026-10-16T14:00\",\"recursos\":{},\"contato\":{\"nome\":\"Ana\"},\"observacao\":\""
						+ "a".repeat(301)
						+ "\",\"encaixe\":false}");
		assertThat(status(longa)).isEqualTo(422);
		assertThat(corpo(longa).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"observacao\"]");
		// criado_por é o usuário do painel
		assertThat(comoSuperusuario("SELECT criado_por FROM agenda_compromisso WHERE id = " + corpo(r).get("id").asLong())).isEqualTo("291");
	}

	@Test
	void cag3_9_servico_ou_recurso_de_fora_da_agenda_e_recusado_e_horario_passado_e_422() {
		var servicoDeFora = post(recepcao, "/compromissos", corpoDeMarcar(999999, "2026-10-16T10:00", "Ana"));
		assertThat(status(servicoDeFora)).isEqualTo(404);
		var recursoDeFora = post(recepcao, "/compromissos",
				"{\"servico_id\":" + limpeza + ",\"inicio\":\"2026-10-16T10:00\",\"recursos\":{\"profissional\":999999},\"contato\":{\"nome\":\"Ana\"},"
						+ "\"observacao\":\"\",\"encaixe\":false}");
		assertThat(status(recursoDeFora)).isEqualTo(422);
		assertThat(corpo(recursoDeFora).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"recursos\"]");
		var passado = post(recepcao, "/compromissos", corpoDeMarcar(limpeza, "2026-10-15T10:00", "Ana"));
		assertThat(status(passado)).isEqualTo(422);
		assertThat(corpo(passado).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"inicio\"]");
	}
}
