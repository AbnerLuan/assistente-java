package br.com.confirmia.assistente.cliente;

import br.com.confirmia.assistente.base.cliente.UltimaMigracao;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAG3.7 (spec AG3, DAG3.1): com a V46 aplicada sobre grades de hoje (sem {@code agenda}), os usuários Recepção, Gestão e responsável continuam reconhecidos pelo {@code PerfisDaEquipe.perfilDe}
 * (a grade migrada é a do perfil, agora com {@code agenda} editar), e quem só vê as conversas fica {@code personalizado}.
 */
class MigracaoDaV46PerfisTest {

	private static Map<String, String> semAgenda(Map<String, String> grade) {
		var g = new LinkedHashMap<>(grade);
		g.remove("agenda");
		return g;
	}

	private static String semear(long id, String login, Map<String, String> grade) {
		var sql = new StringBuilder("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id + ", '"
				+ login + "', '" + login
				+ "', 'x', false, now(), now());");
		grade.forEach((f, n) -> sql.append("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + id + ", '" + f + "', '" + n + "');"));
		return sql.toString();
	}

	private static Map<String, String> grade(java.sql.Connection c, long id) throws java.sql.SQLException {
		var m = new LinkedHashMap<String, String>();
		try (var s = c.createStatement(); var rs = s.executeQuery("SELECT funcao, nivel FROM painel_permissao WHERE usuario_id = " + id + " ORDER BY funcao")) {
			while (rs.next()) {
				m.put(rs.getString(1), rs.getString(2));
			}
		}
		return m;
	}

	@Test
	void cag3_7_os_usuarios_migrados_seguem_reconhecidos_como_recepcao_gestao_e_responsavel() throws Exception {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "45");
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'Cliente Sintetico 2')");
		var responsavel = new LinkedHashMap<String, String>();
		responsavel.put("numeros", "editar");
		responsavel.put("atendimento_indicadores", "ver");
		responsavel.put("atendimento_conversas", "editar");
		responsavel.put("atendimento_envio", "editar");
		responsavel.put("atendimento_fila", "ver");
		responsavel.put("cliente_config", "editar");
		responsavel.put("atendimento_bloqueios", "editar");
		responsavel.put("cliente_equipe", "editar");
		responsavel.put("atendimento_exclusao", "editar");
		banco.semearComoDono(2, semear(20, "recepcao", semAgenda(PerfisDaEquipe.grade("recepcao"))).split(";"));
		banco.semearComoDono(2, semear(21, "gestao", semAgenda(PerfisDaEquipe.grade("gestao"))).split(";"));
		banco.semearComoDono(2, semear(22, "responsavel", responsavel).split(";"));
		banco.semearComoDono(2, semear(23, "so.ve", Map.of("atendimento_conversas", "ver", "atendimento_indicadores", "ver")).split(";"));

		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP)).isEqualTo(UltimaMigracao.TOTAL - 45);
		try (var c = banco.comoSuperusuario().getConnection()) {
			assertThat(PerfisDaEquipe.perfilDe(grade(c, 20))).isEqualTo(PerfisDaEquipe.RECEPCAO);
			assertThat(PerfisDaEquipe.perfilDe(grade(c, 21))).isEqualTo(PerfisDaEquipe.GESTAO);
			assertThat(PerfisDaEquipe.perfilDe(grade(c, 22))).isEqualTo(PerfisDaEquipe.RESPONSAVEL);
			assertThat(PerfisDaEquipe.perfilDe(grade(c, 23))).isEqualTo(PerfisDaEquipe.PERSONALIZADO);
			assertThat(grade(c, 23)).as("quem só vê as conversas não ganha agenda").doesNotContainKey("agenda");
			assertThat(grade(c, 20)).containsEntry("agenda", "editar");
		}
	}
}
