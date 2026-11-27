package br.com.confirmia.assistente.base.equipe.provisionamento;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;

/**
 * Spec C, C1, D11: {@code equipe.liberar_cliente} confere {@code pendente} antes de gravar qualquer coisa e grava permissões, aprovação, auditoria e situação numa
 * transação só. Uma recusa concorrente (que segura a linha do cliente) faz a liberação esperar e depois devolver falso sem deixar permissão nem auditoria.
 */
class LiberacaoAtomicaNoBancoTest {

	private static final String GRADE = "{\"conversas\":\"editar\",\"numeros\":\"ver\"}";

	private static void semear(Banco banco, long id) throws SQLException {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			s.execute("INSERT INTO cliente (id, nome, situacao) VALUES (" + id + ", 'C" + id + "', 'pendente')");
			s.execute("INSERT INTO painel_usuario (tenant_id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id + ", 'r" + id
					+ "@exemplo.com.br', 'R', 'x', true, now(), now())");
			s.execute("INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_em) "
					+ "SELECT " + id + ", id, 'estetica', 'autocadastro', now() FROM painel_usuario WHERE tenant_id = " + id);
		}
	}

	private static boolean liberar(Banco banco, long id) throws SQLException {
		try (Connection c = banco.comoAppNaCamada().getConnection();
				var ps = c.prepareStatement("SELECT equipe.liberar_cliente(?, NULL, 'equipe:dono', '2026-11-26T10:00:00', ?::jsonb)")) {
			ps.setLong(1, id);
			ps.setString(2, GRADE);
			try (var rs = ps.executeQuery()) {
				rs.next();
				return rs.getBoolean(1);
			}
		}
	}

	private static long contar(Banco banco, String sql) throws SQLException {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getLong(1);
		}
	}

	private static String situacao(Banco banco, long id) throws SQLException {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT situacao FROM cliente WHERE id = " + id)) {
			rs.next();
			return rs.getString(1);
		}
	}

	@Test
	void libera_com_permissoes_aprovacao_auditoria_e_situacao_juntas() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		semear(banco, 31);
		assertThat(liberar(banco, 31)).isTrue();
		assertThat(situacao(banco, 31)).isEqualTo("ativo");
		assertThat(contar(banco, "SELECT count(*) FROM painel_permissao WHERE tenant_id = 31")).isEqualTo(2);
		assertThat(contar(banco, "SELECT count(*) FROM painel_auditoria WHERE tenant_id = 31")).isEqualTo(1);
		assertThat(contar(banco, "SELECT count(*) FROM equipe.ativacao WHERE cliente_id = 31 AND aprovado_em IS NOT NULL")).isEqualTo(1);
		// de novo: já não está pendente, nada novo
		assertThat(liberar(banco, 31)).isFalse();
		assertThat(contar(banco, "SELECT count(*) FROM painel_auditoria WHERE tenant_id = 31")).isEqualTo(1);
	}

	@Test
	void cliente_que_nao_esta_pendente_nao_grava_nada() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		semear(banco, 32);
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			s.execute("UPDATE cliente SET situacao = 'encerrado' WHERE id = 32");
		}
		assertThat(liberar(banco, 32)).isFalse();
		assertThat(situacao(banco, 32)).isEqualTo("encerrado");
		assertThat(contar(banco, "SELECT count(*) FROM painel_permissao WHERE tenant_id = 32")).isZero();
		assertThat(contar(banco, "SELECT count(*) FROM painel_auditoria WHERE tenant_id = 32")).isZero();
		assertThat(contar(banco, "SELECT count(*) FROM equipe.ativacao WHERE cliente_id = 32 AND aprovado_em IS NOT NULL")).isZero();
	}

	@Test
	void recusa_concorrente_vence_e_a_liberacao_nao_deixa_permissao_nem_auditoria() throws Exception {
		var banco = PostgresDeTeste.migrado();
		semear(banco, 33);
		try (Connection recusa = banco.comoAppNaCamada().getConnection()) {
			recusa.setAutoCommit(false);
			try (Statement s = recusa.createStatement()) {
				s.execute("SELECT equipe.mudar_situacao_do_cliente(33, 'pendente', 'encerrado')");
			}
			var liberacao = CompletableFuture.supplyAsync(() -> {
				try {
					return liberar(banco, 33);
				}
				catch (SQLException erro) {
					throw new IllegalStateException(erro);
				}
			});
			Thread.sleep(500);
			assertThat(liberacao.isDone()).as("a liberação espera a recusa").isFalse();
			recusa.commit();
			assertThat(liberacao.get(20, TimeUnit.SECONDS)).isFalse();
		}
		assertThat(situacao(banco, 33)).isEqualTo("encerrado");
		assertThat(contar(banco, "SELECT count(*) FROM painel_permissao WHERE tenant_id = 33")).isZero();
		assertThat(contar(banco, "SELECT count(*) FROM painel_auditoria WHERE tenant_id = 33")).isZero();
		assertThat(contar(banco, "SELECT count(*) FROM equipe.ativacao WHERE cliente_id = 33 AND aprovado_em IS NOT NULL")).isZero();
	}

	@Test
	void fora_da_camada_devolve_falso_e_nada_muda() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		semear(banco, 34);
		try (Connection c = banco.comoAppDoCliente(34).getConnection();
				var ps = c.prepareStatement("SELECT equipe.liberar_cliente(34, NULL, 'x', '2026-11-26T10:00:00', ?::jsonb)")) {
			ps.setString(1, GRADE);
			try (var rs = ps.executeQuery()) {
				rs.next();
				assertThat(rs.getBoolean(1)).isFalse();
			}
		}
		assertThat(situacao(banco, 34)).isEqualTo("pendente");
	}
}
