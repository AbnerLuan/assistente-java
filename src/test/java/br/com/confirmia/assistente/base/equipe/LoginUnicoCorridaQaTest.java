package br.com.confirmia.assistente.base.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * QA da F4a (CAF4.12): a corrida do login único entre as camadas. Os gatilhos da V10 conferem o outro lado por {@code EXISTS} no instante do {@code INSERT}; duas
 * transações abertas ao mesmo tempo (uma cria o usuário de um cliente, outra o membro) não enxergam uma à outra e as duas passam.
 */
class LoginUnicoCorridaQaTest {

	private BancoDaEquipe base;

	@BeforeEach
	void montar() {
		base = new BancoDaEquipe();
		base.comoSuperusuario("INSERT INTO cliente (id, nome) VALUES (2, 'B')");
	}

	@AfterEach
	void fechar() {
		base.close();
	}

	@Test
	void caf4_12_corrida_usuario_de_cliente_e_membro_com_o_mesmo_login_so_um_pode_existir() throws SQLException {
		try (Connection a = base.banco.comoSuperusuario().getConnection(); Connection b = base.banco.comoSuperusuario().getConnection()) {
			a.setAutoCommit(false);
			b.setAutoCommit(false);
			boolean umFalhou = false;
			try (var sa = a.createStatement(); var sb = b.createStatement(); var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
				sa.execute(
						"INSERT INTO painel_usuario (login, nome, senha_hash, criado_em, atualizado_em, tenant_id) VALUES ('corrida.xx', 'U', 'x', now(), now(), 2)");
				// o gatilho da equipe espera o lock do mesmo login até a outra transação confirmar; só então enxerga a linha e recusa
				var segunda = pool.submit(() -> {
					sb.execute(
							"INSERT INTO equipe.membro (login, nome, senha_hash, papel, criado_em, atualizado_em) VALUES ('corrida.xx', 'M', 'x', 'equipe', now(), now())");
					b.commit();
					return null;
				});
				a.commit();
				try {
					segunda.get(30, java.util.concurrent.TimeUnit.SECONDS);
				}
				catch (java.util.concurrent.ExecutionException recusado) {
					umFalhou = recusado.getCause() instanceof SQLException e && "23505".equals(e.getSQLState());
				}
				catch (java.util.concurrent.TimeoutException | InterruptedException travou) {
					throw new IllegalStateException("a segunda transação não terminou", travou);
				}
			}
			long total = Long
					.parseLong(base.texto("SELECT (SELECT count(*) FROM painel_usuario WHERE login = 'corrida.xx') + (SELECT count(*) FROM equipe.membro "
							+ "WHERE login = 'corrida.xx')"));
			assertThat(total).as("o login existe nas duas camadas (falhou algum commit: %s)", umFalhou).isEqualTo(1);
			assertThat(umFalhou).as("a segunda transação foi recusada pelo gatilho (23505)").isTrue();
		}
	}
}
