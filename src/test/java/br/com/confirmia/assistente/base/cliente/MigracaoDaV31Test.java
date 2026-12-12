package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAE.9 e CAE.11 (spec E, D3): a V31 só acrescenta quatro funções do resolvedor, com as quais o cliente emite, lista e apaga <b>só</b> os códigos {@code convite} do próprio cliente.
 * A política da camada da equipe em {@code equipe.codigo} não muda (a imagem anterior a confere na subida): a tabela segue fechada para a aplicação na sessão de cliente, e as funções
 * recusam usuário de outro cliente e conexão sem cliente.
 */
class MigracaoDaV31Test {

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

	private static String usuario(long id, long cliente, String login) {
		return "INSERT INTO painel_usuario (id, tenant_id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id + ", " + cliente
				+ ", '" + login + "', '"
				+ login + "', 'x', false, now(), now())";
	}

	private static String codigo(String tipo, long cliente, long usuario, String hash) {
		return "INSERT INTO equipe.codigo (tipo, hash, cliente_id, usuario_id, expira_em, criado_em) VALUES ('" + tipo + "', '" + hash + "', " + cliente + ", "
				+ usuario
				+ ", now() + interval '1 hour', now())";
	}

	private static String emitir(String hash, long usuario) {
		return "SELECT equipe.emitir_convite('" + hash + "', " + usuario + ", '2026-10-18T14:30:00-03:00', '2026-10-15T14:30:00-03:00')";
	}

	@Test
	void cae9_a_v31_chega_sobre_a_v30_e_o_cliente_so_alcanca_o_convite_dele() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "30");
		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP))
				.as("a V31, a V32 (Q1), a V33 (D) a V34 (I1), a V35 (G3), a V36 (I3) a V37 (M) , a V38 (I2c), a V39 (O5), a V40 (O6) e a V41 (O7) são novas sobre a V30")
				.isEqualTo(UltimaMigracao.TOTAL - 30);
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
		executar(s, "INSERT INTO public.cliente (id, nome, situacao) VALUES (2, 'Clinica B', 'ativo'), (3, 'Clinica C', 'ativo')",
				usuario(20, 2, "b@b.example"),
				usuario(30, 3, "c@c.example"));
		executar(s, codigo("convite", 3, 30, "h-convite-c"), codigo("redefinicao", 2, 20, "h-redefinicao-b"));

		var comoB = banco.comoAppDoCliente(2);
		// emite para o usuário dele; para o de outro cliente não emite nada
		assertThat(um(comoB, emitir("h-convite-b", 20))).isNotNull();
		assertThat(um(comoB, emitir("h-invasor", 30))).isNull();
		assertThat(um(comoB, emitir("h-fantasma", 999))).isNull();
		assertThat(um(s, "SELECT string_agg(hash, ',' ORDER BY hash) FROM equipe.codigo WHERE tipo = 'convite'")).isEqualTo("h-convite-b,h-convite-c");
		// lista só o dele
		assertThat(um(comoB, "SELECT string_agg(r_usuario::text, ',') FROM equipe.convites_pendentes()")).isEqualTo("20");
		assertThat(um(banco.comoAppDoCliente(3), "SELECT string_agg(r_usuario::text, ',') FROM equipe.convites_pendentes()")).isEqualTo("30");
		// a tabela segue fechada: nem lê nem grava direto
		assertThat(um(comoB, "SELECT count(*) FROM equipe.codigo")).isEqualTo("0");
		assertThatThrownBy(() -> executar(comoB, codigo("convite", 2, 20, "h-direto"))).isInstanceOf(IllegalStateException.class);
		// não apaga o de outro cliente nem outro tipo; apaga o dele (o novo antes do velho vale)
		assertThat(um(comoB, "SELECT equipe.descartar_convites(30, NULL)")).isEqualTo("0");
		assertThat(um(comoB, "SELECT equipe.descartar_convite(" + um(s, "SELECT id FROM equipe.codigo WHERE hash = 'h-convite-c'") + ")")).isEqualTo("0");
		assertThat(um(comoB, "SELECT equipe.descartar_convites(20, 1)")).as("nenhum com id menor que 1").isEqualTo("0");
		assertThat(um(comoB, "SELECT equipe.descartar_convites(20, NULL)")).isEqualTo("1");
		assertThat(um(s, "SELECT string_agg(hash, ',' ORDER BY hash) FROM equipe.codigo")).isEqualTo("h-convite-c,h-redefinicao-b");
		// sem cliente na conexão, nada acontece
		var semCliente = banco.comoAppSemCliente();
		assertThat(um(semCliente, emitir("h-sem-cliente", 20))).isNull();
		assertThat(um(semCliente, "SELECT count(*) FROM equipe.convites_pendentes()")).isEqualTo("0");
		assertThat(um(semCliente, "SELECT equipe.descartar_convites(30, NULL)")).isEqualTo("0");
		assertThat(um(banco.comoAppNaCamada(), "SELECT count(*) FROM equipe.convites_pendentes()")).isEqualTo("0");
	}

	@Test
	void cae11_a_politica_da_camada_nao_mudou_e_a_v31_so_acrescenta() throws IOException {
		var banco = PostgresDeTeste.vazio();
		SchemaDoPostgres.aplicar(banco.comoDonoSemCliente(), PostgresDeTeste.APP);
		assertThat(um(banco.comoSuperusuario(), "SELECT string_agg(polname, ',') FROM pg_policy WHERE polrelid = 'equipe.codigo'::regclass"))
				.isEqualTo("camada_da_equipe");
		String sql = Files.readString(Path.of("src/main/resources/db/migration/V31__convite_da_equipe.sql"));
		assertThat(sql).doesNotContainPattern("(?im)^[ \t]*(DROP|TRUNCATE|CREATE[ \t]+POLICY|ALTER[ \t]+POLICY)\b");
	}
}
