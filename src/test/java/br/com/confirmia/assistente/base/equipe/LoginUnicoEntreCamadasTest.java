package br.com.confirmia.assistente.base.equipe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Logins únicos entre as duas camadas (spec F4, F4a, D4, CAF4.12), no banco: os gatilhos da V10 recusam, com SQLSTATE 23505, um login que já existe do outro
 * lado, em {@code INSERT} e em {@code UPDATE OF login}; {@code login_da_equipe(text)} só diz verdadeiro ou falso. A rota de usuários traduz o gatilho no 409
 * de hoje ({@code sessao/LoginUnicoNaRotaDeUsuariosTest}).
 */
class LoginUnicoEntreCamadasTest {

	private BancoDaEquipe base;

	@BeforeEach
	void montar() {
		base = new BancoDaEquipe();
		base.repositorio.criarMembro("ana", "Ana", "h");
		base.comoSuperusuario("INSERT INTO cliente (id, nome) VALUES (2, 'B')",
				"INSERT INTO painel_usuario (login, nome, senha_hash, criado_em, atualizado_em, tenant_id) VALUES ('carlos', 'Carlos', 'x', now(), now(), 1)",
				"INSERT INTO painel_usuario (login, nome, senha_hash, criado_em, atualizado_em, tenant_id) VALUES ('doutro', 'D', 'x', now(), now(), 2)");
	}

	@AfterEach
	void fechar() {
		base.close();
	}

	private String sqlState(String comando) {
		try (Connection c = base.banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			s.execute(comando);
			return "ok";
		}
		catch (SQLException erro) {
			return erro.getSQLState();
		}
	}

	@Test
	void usuario_com_login_de_membro_e_recusado_no_insert_por_qualquer_cliente() {
		assertThat(
				sqlState("INSERT INTO painel_usuario (login, nome, senha_hash, criado_em, atualizado_em, tenant_id) VALUES ('ana', 'X', 'x', now(), now(), 1)"))
				.isEqualTo("23505");
		assertThat(
				sqlState("INSERT INTO painel_usuario (login, nome, senha_hash, criado_em, atualizado_em, tenant_id) VALUES ('ana', 'X', 'x', now(), now(), 2)"))
				.isEqualTo("23505");
		assertThat(base.texto("SELECT count(*) FROM painel_usuario WHERE login = 'ana'")).isEqualTo("0");
	}

	@Test
	void usuario_renomeado_para_login_de_membro_e_recusado_e_o_mesmo_login_nao_dispara() {
		assertThat(sqlState("UPDATE painel_usuario SET login = 'ana' WHERE login = 'carlos'")).isEqualTo("23505");
		assertThat(sqlState("UPDATE painel_usuario SET login = 'carlos', nome = 'Carlos 2' WHERE login = 'carlos'")).as("o mesmo valor não é conflito")
				.isEqualTo("ok");
		assertThat(sqlState("UPDATE painel_usuario SET login = 'carlos.novo' WHERE login = 'carlos'")).isEqualTo("ok");
	}

	@Test
	void membro_com_login_de_usuario_de_qualquer_cliente_e_recusado_pelo_banco() {
		assertThatThrownBy(() -> base.repositorio.criarMembro("carlos", "X", "h")).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
		assertThatThrownBy(() -> base.repositorio.criarMembro("doutro", "X", "h")).as("o usuário é de outro cliente")
				.isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
		assertThatThrownBy(() -> base.repositorio.criarDono("carlos", "X", "h")).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
		assertThat(base.texto("SELECT count(*) FROM equipe.membro")).isEqualTo("1");
	}

	@Test
	void membro_renomeado_para_login_de_usuario_e_recusado() {
		assertThat(sqlState("UPDATE equipe.membro SET login = 'carlos' WHERE login = 'ana'")).isEqualTo("23505");
		assertThat(sqlState("UPDATE equipe.membro SET login = 'ana.nova' WHERE login = 'ana'")).isEqualTo("ok");
	}

	@Test
	void login_da_equipe_responde_so_verdadeiro_ou_falso_para_a_aplicacao_de_qualquer_cliente() throws SQLException {
		for (long cliente : new long[]{1, 2}) {
			try (Connection c = base.banco.comoAppDoCliente(cliente).getConnection(); Statement s = c.createStatement()) {
				try (var rs = s.executeQuery("SELECT login_da_equipe('ana'), login_da_equipe('ninguem')")) {
					rs.next();
					assertThat(rs.getBoolean(1)).isTrue();
					assertThat(rs.getBoolean(2)).isFalse();
				}
				// o cliente continua sem ler a tabela
				try (var rs = s.executeQuery("SELECT count(*) FROM equipe.membro")) {
					rs.next();
					assertThat(rs.getLong(1)).isZero();
				}
			}
		}
	}

	@Test
	void so_a_aplicacao_executa_a_funcao_e_os_gatilhos_nao_se_chamam_a_mao() {
		// o EXECUTE padrão de PUBLIC foi revogado: só a aplicação executa a função
		assertThat(base.texto("SELECT has_function_privilege('public', 'login_da_equipe(text)', 'EXECUTE')")).isEqualTo("f");
		assertThat(base.texto("SELECT has_function_privilege('assistente_app', 'login_da_equipe(text)', 'EXECUTE')")).isEqualTo("t");
		assertThat(base.texto("SELECT has_function_privilege('public', 'equipe.recusar_login_de_membro()', 'EXECUTE')")).isEqualTo("f");
	}
}
