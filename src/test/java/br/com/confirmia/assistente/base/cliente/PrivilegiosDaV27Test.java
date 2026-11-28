package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;

/**
 * CAJ.20 (spec J): o cliente B não apaga nem altera a linha do cliente A em {@code aviso_juridico} e em {@code registro_de_acesso}; a aplicação não tem UPDATE em nenhuma das
 * três tabelas da V27, nem na da equipe ({@code equipe.registro_de_acesso_do_membro}), que só responde na camada da equipe.
 */
class PrivilegiosDaV27Test {

	private static Banco banco;

	@BeforeAll
	static void semear() throws SQLException {
		banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, "INSERT INTO aviso_juridico (chave, reservado_em) VALUES ('fim-do-teste', now())",
				"INSERT INTO registro_de_acesso (usuario_id, login, ip, momento) VALUES (7, 'a@exemplo.test', '203.0.113.1', now())");
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'Cliente B')");
		try (Connection c = banco.comoDonoNaCamada().getConnection(); Statement s = c.createStatement()) {
			s.execute(
					"INSERT INTO equipe.membro (login, nome, senha_hash, papel, criado_em, atualizado_em) VALUES ('ana', 'Ana', 'x', 'equipe', now(), now())");
			s.execute("INSERT INTO equipe.registro_de_acesso_do_membro (membro_id, ip, momento) VALUES (1, '203.0.113.2', now())");
		}
	}

	private static int executar(javax.sql.DataSource fonte, String sql) throws SQLException {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement()) {
			return s.executeUpdate(sql);
		}
	}

	private static long contar(javax.sql.DataSource fonte, String tabela) throws SQLException {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery("SELECT count(*) FROM " + tabela)) {
			rs.next();
			return rs.getLong(1);
		}
	}

	@Test
	void b_nao_ve_nao_apaga_e_a_linha_de_a_segue_inteira() throws SQLException {
		var b = banco.comoAppDoCliente(2);
		for (String tabela : new String[]{"aviso_juridico", "registro_de_acesso"}) {
			assertThat(contar(b, tabela)).as(tabela + " visto por B").isZero();
			assertThat(executar(b, "DELETE FROM " + tabela)).as(tabela + " apagado por B").isZero();
			assertThat(contar(banco.comoAppDoCliente(1), tabela)).as(tabela + " de A").isEqualTo(1);
		}
	}

	@Test
	void b_nao_altera_a_linha_de_a_e_ninguem_da_aplicacao_tem_update() {
		for (long cliente : new long[]{1, 2}) {
			var app = banco.comoAppDoCliente(cliente);
			assertThatThrownBy(() -> executar(app, "UPDATE aviso_juridico SET chave = 'x'")).isInstanceOf(SQLException.class).hasMessageContaining("permiss");
			assertThatThrownBy(() -> executar(app, "UPDATE registro_de_acesso SET ip = 'x'")).isInstanceOf(SQLException.class).hasMessageContaining("permiss");
		}
	}

	@Test
	void a_tabela_da_equipe_so_responde_na_camada_e_nao_tem_update() throws SQLException {
		assertThat(contar(banco.comoAppNaCamada(), "equipe.registro_de_acesso_do_membro")).isEqualTo(1);
		assertThat(contar(banco.comoAppDoCliente(1), "equipe.registro_de_acesso_do_membro")).as("de dentro de um cliente").isZero();
		var camada = banco.comoAppNaCamada();
		assertThatThrownBy(() -> executar(camada, "UPDATE equipe.registro_de_acesso_do_membro SET ip = 'x'")).isInstanceOf(SQLException.class)
				.hasMessageContaining("permiss");
		assertThat(executar(banco.comoAppDoCliente(1), "DELETE FROM equipe.registro_de_acesso_do_membro")).isZero();
		assertThat(contar(camada, "equipe.registro_de_acesso_do_membro")).isEqualTo(1);
	}
}
