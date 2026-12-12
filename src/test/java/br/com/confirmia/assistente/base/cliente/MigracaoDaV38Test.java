package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec I2, CAI2.5 e a V38 (quem publica a IA): a tabela {@code equipe.membro_permissao} nasce sobre a V37 sem mexer em nada que já existe, só abre na
 * camada da equipe, só aceita inclusão (a auditoria não se corrige), recusa permissão desconhecida, motivo vazio e membro inexistente, e nasce vazia (ninguém publica por padrão).
 */
class MigracaoDaV38Test {

	private static String um(DataSource fonte, String consulta) {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(consulta)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static void executar(DataSource fonte, String... comandos) {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement()) {
			for (String comando : comandos) {
				s.execute(comando);
			}
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static final String MEMBRO = "INSERT INTO equipe.membro (login, nome, senha_hash, papel, criado_em, atualizado_em) VALUES ('ana.v38', 'Ana', 'x', 'equipe', now(), now())";

	private static String linha(String permissao, String ligada, String motivo) {
		return "INSERT INTO equipe.membro_permissao (membro_id, permissao, ligada, motivo, por, em) VALUES ("
				+ "(SELECT id FROM equipe.membro WHERE login = 'ana.v38'), '" + permissao + "', " + ligada + ", '" + motivo + "', 1, now())";
	}

	@Test
	void a_v38_e_a_unica_nova_sobre_a_v37_nasce_vazia_e_com_rls_forcado() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "37");
		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP)).as("a V38, a V39 (O5), a V40 (O6) e a V41 (O7) são novas sobre a V37")
				.isEqualTo(UltimaMigracao.TOTAL - 37);
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
		assertThat(um(banco.comoDonoNaCamada(), "SELECT count(*) FROM equipe.membro_permissao")).as("ninguém publica por padrão").isEqualTo("0");
		assertThat(um(s, "SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE oid = 'equipe.membro_permissao'::regclass")).isEqualTo("t");
		assertThat(um(s, "SELECT count(*) FROM pg_policies WHERE schemaname = 'equipe' AND tablename = 'membro_permissao' AND policyname = 'camada_da_equipe'"))
				.isEqualTo("1");
	}

	@Test
	void so_a_camada_da_equipe_abre_a_tabela_e_so_inclui() {
		var banco = PostgresDeTeste.migrado();
		var camada = banco.comoAppNaCamada();
		executar(camada, MEMBRO, linha("publicar_ia", "true", "ela cuida dos modelos"), linha("publicar_ia", "false", "terminou"));
		assertThat(um(camada, "SELECT count(*) FROM equipe.membro_permissao")).isEqualTo("2");
		assertThatThrownBy(() -> executar(camada, "UPDATE equipe.membro_permissao SET ligada = true")).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> executar(camada, "DELETE FROM equipe.membro_permissao")).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> executar(camada, "TRUNCATE equipe.membro_permissao")).isInstanceOf(IllegalStateException.class);
		executar(banco.comoSuperusuario(), "INSERT INTO public.cliente (id, nome, situacao) VALUES (2, 'Negocio B', 'ativo')");
		for (DataSource fora : new DataSource[]{banco.comoAppDoCliente(2), banco.comoAppSemCliente()}) {
			assertThat(um(fora, "SELECT count(*) FROM equipe.membro_permissao")).as("fora da camada lê zero linhas").isEqualTo("0");
			assertThatThrownBy(() -> executar(fora, linha("publicar_ia", "true", "de fora"))).isInstanceOf(IllegalStateException.class);
		}
	}

	@Test
	void o_banco_recusa_permissao_desconhecida_motivo_vazio_e_membro_inexistente() {
		var banco = PostgresDeTeste.migrado();
		var camada = banco.comoAppNaCamada();
		executar(camada, MEMBRO);
		assertThatThrownBy(() -> executar(camada, linha("outra_coisa", "true", "abc"))).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> executar(camada, linha("publicar_ia", "true", " "))).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> executar(camada,
				"INSERT INTO equipe.membro_permissao (membro_id, permissao, ligada, motivo, por, em) VALUES (999999, 'publicar_ia', true, 'abc', 1, now())"))
				.isInstanceOf(IllegalStateException.class);
		assertThat(um(camada, "SELECT count(*) FROM equipe.membro_permissao")).isEqualTo("0");
	}
}
