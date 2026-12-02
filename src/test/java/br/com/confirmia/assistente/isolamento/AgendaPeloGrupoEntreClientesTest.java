package br.com.confirmia.assistente.isolamento;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.atendimento.agenda.BaseDoGrupoDaAgenda;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAG7.5: o comando do grupo do cliente A nunca lê nem escreve compromisso, contato ou comando do cliente B, e o nome de um contato de B nunca chega ao modelo de A (RLS por cliente, com a IA simulada).
 */
class AgendaPeloGrupoEntreClientesTest extends BaseDoGrupoDaAgenda {

	private static String doB(String sql) {
		try (var c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var r = s.executeQuery(sql)) {
			r.next();
			return r.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Test
	void cag7_5_o_grupo_de_A_nao_ve_nem_altera_nada_de_B() {
		PostgresDeTeste.compartilhado().semearComoDono(2, "INSERT INTO cliente (id, nome, situacao) VALUES (2, 'Clinica Sintetica B', 'ativo')");
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO agenda (id, nome, fuso, expediente_json, ativa, modo_ia, criado_em, atualizado_em) VALUES (91, 'B', 'America/Sao_Paulo', '{}', true, 'marca', now(), now())",
				"INSERT INTO agenda_recurso (id, agenda_id, tipo, nome) VALUES (91, 91, 'profissional', 'Dora')",
				"INSERT INTO agenda_servico (id, agenda_id, nome, duracao_min, ia_pode_marcar) VALUES (91, 91, 'Peeling', 30, true)",
				"INSERT INTO agenda_compromisso (id, agenda_id, servico_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) VALUES (91, 91, 91, 'ContatoSecretoDeB', "
						+ "'2026-10-19T13:00:00Z', '2026-10-19T14:00:00Z', 'marcado', 'painel', now(), now())",
				"INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo) VALUES (91, 91, tstzrange('2026-10-19T13:00:00Z', '2026-10-19T14:00:00Z', '[)'))");
		long a = marcadoNaSegunda(60, "ContatoDeA");

		roteiro(ferramenta("agenda_do_dia", Map.of("data", "2026-10-19")), ferramenta("agenda_contatos", Map.of("busca", "SecretoDeB")),
				ferramenta("agenda_cancelar", Map.of("compromisso_id", 91)), ferramenta("agenda_situacao", Map.of("compromisso_id", 91, "situacao", "faltou")),
				ferramenta("responder", resp("Não achei esse compromisso.", false)));
		equipeDiz("agenda cancela o ContatoSecretoDeB de segunda");

		assertThat(doB("SELECT situacao FROM agenda_compromisso WHERE id = 91 AND tenant_id = 2")).isEqualTo("marcado");
		assertThat(doB("SELECT count(*) FROM agenda_evento WHERE tenant_id = 2")).isEqualTo("0");
		// o nome só aparece na frase da equipe (o comando), nunca num resultado de ferramenta; o serviço de B não aparece em lugar nenhum
		for (var chamada : chamadas()) {
			assertThat(chamada.json().toString()).doesNotContain("Peeling");
			chamada.json().path("messages").forEach(m -> {
				if (!"user".equals(m.path("role").asString()) || !m.path("content").isArray()) {
					return;
				}
				assertThat(m.path("content").toString()).doesNotContain("ContatoSecretoDeB");
			});
		}
		assertThat(chamadas().get(3).json().toString()).contains("nao_encontrado");
		assertThat(jdbc.sql("SELECT situacao FROM agenda_compromisso WHERE id = ?").param(a).query(String.class).single()).isEqualTo("marcado");
		// o comando é só de A: o de B (sem relação) segue invisível e intocado
		assertThat(comandos()).isEqualTo(1);
		assertThat(aoGrupo()).hasSize(1);
	}
}
