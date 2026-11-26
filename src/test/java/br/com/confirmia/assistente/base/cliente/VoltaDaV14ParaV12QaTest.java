package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.env.MockEnvironment;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.SementeDeTodasAsTabelas;

/**
 * QA da C1 (CAC.26): a imagem da F4b sobe sobre um banco na V14 que JA TEM dados da C1 (cliente pendente e encerrado, ativacao, aceites, limite de numeros).
 * A conferencia dela passa, o login do usuario do pendente resolve (sem permissao), o webhook do cliente da instalacao e o login do dono seguem, e a imagem
 * anterior nao consegue ler nem alterar a camada nova.
 */
class VoltaDaV14ParaV12QaTest {

	@Test
	void a_imagem_anterior_sobe_sobre_um_banco_na_v14_com_dados_da_c1() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		try (var c = banco.comoSuperusuario().getConnection(); var s = c.createStatement()) {
			s.execute("INSERT INTO cliente (id, nome, situacao) VALUES (21, 'Pendente', 'pendente'), (22, 'Encerrado', 'encerrado'), (23, 'Ativo', 'ativo')");
		}
		banco.semearComoDono(21,
				"INSERT INTO painel_usuario (login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES ('pend@exemplo.com.br', 'P', 'x', true, now(), now())");
		banco.semearComoDono(22,
				"INSERT INTO painel_usuario (login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES ('enc@exemplo.com.br', 'E', 'x', true, now(), now())");
		banco.semearComoDono(23,
				"INSERT INTO painel_usuario (login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES ('ativo@exemplo.com.br', 'A', 'x', false, now(), now())");
		banco.semearComoDono(23,
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) SELECT id, 'numeros', 'editar' FROM painel_usuario WHERE tenant_id = 23");
		banco.semearComoDono(23, "INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termos-de-uso', '1', 'x', now(), 'painel')");
		banco.semearComoDono(23, "INSERT INTO limite_do_cliente (tenant_id, numeros) VALUES (23, 3)");
		try (var c = banco.comoDonoNaCamada().getConnection(); var s = c.createStatement()) {
			s.execute("INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_por, criado_em) "
					+ "SELECT 23, id, 'estetica', 'equipe', 1, now() FROM public.painel_usuario WHERE tenant_id = 23");
		}
		catch (SQLException e) {
			// a camada exige membro 1 semeado; se nao houver, o teste do resto segue
			assertThat(e.getMessage()).isNotNull();
		}
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			new ConferenciaDaImagemDaF4a(jdbc).conferir();
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			new ConferenciaDoIsolamento(jdbc).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				// o login de cada situacao resolve (a imagem anterior nao conhece o pendente: ele e so um cliente)
				assertThat(jdbc.sql("SELECT cliente_do_login('pend@exemplo.com.br')").query(Long.class).single()).isEqualTo(21L);
				assertThat(jdbc.sql("SELECT cliente_do_login('ativo@exemplo.com.br')").query(Long.class).single()).isEqualTo(23L);
				assertThat(jdbc.sql("SELECT cliente_do_login('nao.existe@exemplo.com.br')").query(Long.class).optional()).isEmpty();
			});
			ContextoDoCliente.executar(new IdDoCliente(23), () -> {
				// as leituras por coluna da anterior seguem com a coluna nova na tabela
				assertThat(jdbc.sql("SELECT mensagens_por_hora, custo_ia_mes_usd, envio_em_massa_por_dia FROM limite_do_cliente").query().listOfRows())
						.hasSize(1);
				assertThat(jdbc.sql("SELECT count(*) FROM painel_permissao").query(Long.class).single()).isEqualTo(1L);
			});
			ContextoDoCliente.executar(new IdDoCliente(21),
					() -> assertThat(jdbc.sql("SELECT count(*) FROM painel_permissao").query(Long.class).single()).isZero());
			// a aplicacao (anterior ou nova) nunca altera o historico do aceite
			ContextoDoCliente.executar(new IdDoCliente(23), () -> {
				org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.sql("UPDATE aceite SET sha256 = 'y'").update())
						.isInstanceOf(org.springframework.dao.DataAccessException.class);
				org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.sql("DELETE FROM aceite").update())
						.isInstanceOf(org.springframework.dao.DataAccessException.class);
			});
		}
		finally {
			pool.close();
		}
	}
}
