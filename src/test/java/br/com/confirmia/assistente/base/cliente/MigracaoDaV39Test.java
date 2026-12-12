package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.ZoneId;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAO5.1 e a V39 (spec O, O5): a tabela {@code equipe.funcao_do_cliente} nasce vazia sobre a V36 sem mexer no que existe (cliente novo, tudo desligado), fica só na camada da equipe
 * com RLS forçado, é só de inclusão para a aplicação, o banco recusa motivo fora de 3 a 500, limite fora de 1 a 1000 e chave malformada, a linha cai com o cliente, e a leitura de dentro
 * de um cliente ({@code equipe.funcoes_do_cliente_atual()}) devolve só o estado de hoje das funções do PRÓPRIO cliente.
 */
class MigracaoDaV39Test {

	private static String um(DataSource fonte, String consulta) {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(consulta)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static void naCamada(DataSource fonte, String... comandos) {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement()) {
			for (String comando : comandos) {
				s.execute(comando);
			}
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static String linha(long cliente, String funcao, boolean ligada, String limite, String motivo) {
		return "INSERT INTO equipe.funcao_do_cliente (cliente_id, funcao, ligada, limite, motivo, feito_por, feito_em) VALUES (" + cliente + ", '" + funcao
				+ "', " + ligada + ", "
				+ limite + ", '" + motivo + "', 1, now())";
	}

	@Test
	void cao5_1_a_v39_e_a_unica_nova_sobre_a_v36_e_a_tabela_nasce_vazia() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "36");
		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP)).as("a V37 (M), a V38 (I2c), a V39 (O5), a V40 (O6) e a V41 (O7) são novas sobre a V36")
				.isEqualTo(UltimaMigracao.TOTAL - 36);
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
		assertThat(um(s, "SELECT count(*) FROM equipe.funcao_do_cliente")).as("ninguém tem função extra por padrão").isEqualTo("0");
		assertThat(um(s, "SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE oid = 'equipe.funcao_do_cliente'::regclass")).isEqualTo("t");
	}

	@Test
	void a_aplicacao_so_le_e_inclui_e_o_publico_nao_alcanca_nada() {
		var banco = PostgresDeTeste.migrado();
		var s = banco.comoSuperusuario();
		for (String esperado : new String[]{"SELECT:true", "INSERT:true", "UPDATE:false", "DELETE:false", "TRUNCATE:false"}) {
			String[] partes = esperado.split(":");
			assertThat(um(s, "SELECT has_table_privilege('" + PostgresDeTeste.APP + "', 'equipe.funcao_do_cliente', '" + partes[0] + "')")).as(partes[0])
					.isEqualTo(partes[1].equals("true") ? "t" : "f");
		}
		assertThat(um(s, "SELECT has_function_privilege('" + PostgresDeTeste.APP + "', 'equipe.funcoes_do_cliente_atual()', 'EXECUTE')")).isEqualTo("t");
		assertThat(um(s, "SELECT count(*) FROM pg_proc p WHERE p.oid = 'equipe.funcoes_do_cliente_atual()'::regprocedure AND p.prosecdef "
				+ "AND p.proconfig::text LIKE '%search_path=pg_catalog, pg_temp%' AND p.proowner = '" + SchemaDoPostgres.PAPEL_RESOLVEDOR + "'::regrole"))
				.as("SECURITY DEFINER do resolvedor com search_path fixo").isEqualTo("1");
		assertThat(um(s, "SELECT coalesce(bool_or(a.privilege_type = 'EXECUTE'), false) FROM pg_proc p, aclexplode(p.proacl) a "
				+ "WHERE p.oid = 'equipe.funcoes_do_cliente_atual()'::regprocedure AND a.grantee = 0")).as("sem EXECUTE para PUBLIC").isEqualTo("f");
	}

	@Test
	void o_banco_recusa_motivo_fora_de_3_a_500_limite_fora_de_1_a_1000_e_chave_malformada_e_a_linha_cai_com_o_cliente() {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'Cliente B')");
		var camada = banco.comoDonoNaCamada();
		for (String ruim : new String[]{linha(2, "envio_em_massa", true, "NULL", "ab"), linha(2, "envio_em_massa", true, "NULL", "   "),
				linha(2, "envio_em_massa", true, "NULL", "x".repeat(501)), linha(2, "numeros_whatsapp", true, "0", "Motivo valido"),
				linha(2, "numeros_whatsapp", true, "1001", "Motivo valido"), linha(2, "Envio-Em-Massa", true, "NULL", "Motivo valido"),
				linha(999, "envio_em_massa", true, "NULL", "Motivo valido")}) {
			assertThatThrownBy(() -> naCamada(camada, ruim)).as(ruim.substring(0, Math.min(ruim.length(), 120))).isInstanceOf(RuntimeException.class);
		}
		naCamada(camada, linha(2, "envio_em_massa", true, "NULL", "Motivo valido"), linha(2, "numeros_whatsapp", true, "1000", "Motivo valido"));
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT count(*) FROM equipe.funcao_do_cliente")).isEqualTo("2");
		naCamada(banco.comoSuperusuario(), "DELETE FROM public.cliente WHERE id = 2");
		assertThat(um(s, "SELECT count(*) FROM equipe.funcao_do_cliente")).as("o expurgo do cliente leva as linhas junto").isEqualTo("0");
	}

	@Test
	void a_leitura_de_dentro_do_cliente_devolve_so_o_estado_de_hoje_das_funcoes_dele() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'Cliente B')");
		banco.semearComoDono(3, "INSERT INTO cliente (id, nome) VALUES (3, 'Cliente C')");
		naCamada(banco.comoDonoNaCamada(), linha(2, "envio_em_massa", true, "NULL", "Liga"), linha(2, "envio_em_massa", false, "NULL", "Desliga"),
				linha(2, "envio_em_massa", true, "NULL", "Liga de novo"), linha(2, "numeros_whatsapp", true, "2", "Dois"),
				linha(2, "numeros_whatsapp", true, "3", "Tres"),
				linha(3, "envio_em_massa", true, "NULL", "So do C"));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			String deB = ContextoDoCliente.executar(new IdDoCliente(2), () -> jdbc
					.sql("SELECT string_agg(r_funcao || ':' || r_ligada || ':' || coalesce(r_limite::text, '-'), '|' ORDER BY r_funcao) FROM equipe.funcoes_do_cliente_atual()")
					.query(String.class).single());
			assertThat(deB).as("a última linha de cada função, só as do cliente 2").isEqualTo("envio_em_massa:true:-|numeros_whatsapp:true:3");
			String deC = ContextoDoCliente.executar(new IdDoCliente(3), () -> jdbc
					.sql("SELECT string_agg(r_funcao || ':' || r_ligada, '|') FROM equipe.funcoes_do_cliente_atual()").query(String.class).single());
			assertThat(deC).isEqualTo("envio_em_massa:true");
			Long deA = ContextoDoCliente.executar(new IdDoCliente(1),
					() -> jdbc.sql("SELECT count(*) FROM equipe.funcoes_do_cliente_atual()").query(Long.class).single());
			assertThat(deA).as("quem nunca teve linha não vê a de ninguém").isZero();
			// a tabela em si continua fechada para a conexão do cliente (RLS da camada)
			Long direto = ContextoDoCliente.executar(new IdDoCliente(2),
					() -> jdbc.sql("SELECT count(*) FROM equipe.funcao_do_cliente").query(Long.class).single());
			assertThat(direto).isZero();
		}
		finally {
			pool.close();
		}
	}
}
