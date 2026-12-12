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
 * CAG3.4 e a V35 (spec G, G3): a tabela {@code contato_ignorado} nasce sobre a V32 sem mexer em nada que já existe, o banco recusa o contato malformado, o apelido grande e o repetido,
 * a linha cai com o número, um cliente não aponta para o número de outro, e a aplicação lê, inclui e apaga (não corrige).
 */
class MigracaoDaV35Test {

	private static String um(DataSource fonte, String consulta) {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(consulta)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static final String NUMERO_DE_1 = "INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (501, 'inst-g3-1', 'n', now())";
	private static final String NUMERO_DE_2 = "INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (502, 'inst-g3-2', 'n', now())";

	private static String marca(long numero, String contato, String apelido) {
		return "INSERT INTO contato_ignorado (numero_id, contato, apelido, criado_em, criado_por) VALUES (" + numero + ", '" + contato + "', " + apelido
				+ ", now(), 'teste')";
	}

	@Test
	void cag3_4_a_v35_e_a_unica_nova_sobre_a_v32_e_o_banco_ja_com_dados_segue_igual() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "32");
		banco.semearComoDono(1, NUMERO_DE_1);

		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP))
				.as("a V33, a V34, a V35, a V36, a V37, a V38, a V39, a V40 e a V41 são novas sobre a V32")
				.isEqualTo(UltimaMigracao.TOTAL - 32);

		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
		assertThat(um(s, "SELECT count(*) FROM numero")).isEqualTo("1");
		assertThat(um(s, "SELECT count(*) FROM contato_ignorado")).as("nasce vazia: ninguém é ignorado por padrão").isEqualTo("0");
		assertThat(um(s, "SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE oid = 'public.contato_ignorado'::regclass")).isEqualTo("t");
	}

	@Test
	void cag3_3_o_banco_recusa_contato_malformado_apelido_grande_e_repetido() {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, NUMERO_DE_1);
		for (String ruim : new String[]{"123", "55 42 99999 8888", "5542999998888@s.whatsapp.net", "abc@lid", "@lid", "", "123456789012345678901"}) {
			assertThatThrownBy(() -> banco.semearComoDono(1, marca(501, ruim, "NULL"))).as(ruim).isInstanceOf(RuntimeException.class);
		}
		assertThatThrownBy(() -> banco.semearComoDono(1, marca(501, "5542999998888", "'" + "a".repeat(61) + "'"))).isInstanceOf(RuntimeException.class);
		assertThatThrownBy(() -> banco.semearComoDono(1, marca(501, "5542999998888", "''"))).as("apelido vazio é nulo, não texto vazio")
				.isInstanceOf(RuntimeException.class);
		banco.semearComoDono(1, marca(501, "5542999998888", "'" + "a".repeat(60) + "'"), marca(501, "123456789@lid", "NULL"));
		assertThatThrownBy(() -> banco.semearComoDono(1, marca(501, "5542999998888", "NULL"))).as("única por número e contato")
				.isInstanceOf(RuntimeException.class);
		assertThat(um(banco.comoSuperusuario(), "SELECT count(*) FROM contato_ignorado")).isEqualTo("2");
	}

	@Test
	void cag3_4_a_linha_cai_com_o_numero_e_um_cliente_nao_aponta_para_o_numero_de_outro() {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'Cliente B')");
		banco.semearComoDono(1, NUMERO_DE_1);
		banco.semearComoDono(2, NUMERO_DE_2);
		banco.semearComoDono(1, marca(501, "5542999998888", "NULL"));
		// o cliente 2 não marca contato no número do cliente 1 (a chave estrangeira leva o tenant_id)
		assertThatThrownBy(() -> banco.semearComoDono(2, marca(501, "5511988887777", "NULL"))).isInstanceOf(RuntimeException.class);
		banco.semearComoDono(2, marca(502, "5542999998888", "NULL"));
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT count(*) FROM contato_ignorado")).isEqualTo("2");
		assertThat(um(s, "SELECT count(*) FROM contato_ignorado WHERE tenant_id = 1 AND numero_id = 501")).isEqualTo("1");
		banco.semearComoDono(1, "DELETE FROM numero WHERE id = 501");
		assertThat(um(s, "SELECT count(*) FROM contato_ignorado")).as("a linha do número apagado cai junto").isEqualTo("1");
	}

	@Test
	void cag3_4_a_aplicacao_le_inclui_e_apaga_mas_nao_corrige() {
		var banco = PostgresDeTeste.migrado();
		var s = banco.comoSuperusuario();
		for (String esperado : new String[]{"SELECT:true", "INSERT:true", "DELETE:true", "UPDATE:false", "TRUNCATE:false"}) {
			String[] partes = esperado.split(":");
			assertThat(um(s, "SELECT has_table_privilege('" + PostgresDeTeste.APP + "', 'public.contato_ignorado', '" + partes[0] + "')"))
					.as(partes[0]).isEqualTo(partes[1].equals("true") ? "t" : "f");
		}
	}
}
