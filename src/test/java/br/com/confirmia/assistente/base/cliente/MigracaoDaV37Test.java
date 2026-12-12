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
 * A V37 (spec M, memória do contato): as três tabelas nascem sobre a V36 sem mexer no que existe, com tenant_id, RLS forçado e grants mínimos; as linhas caem com a conversa e com o
 * número; um cliente não aponta para a conversa de outro (FK composta); o banco recusa texto grande e origem inválida.
 */
class MigracaoDaV37Test {

	private static final String NUMERO_1 = "INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (701, 'inst-m-1', 'n', now())";
	private static final String NUMERO_2 = "INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (702, 'inst-m-2', 'n', now())";
	private static final String CONVERSA_1 = "INSERT INTO conversa (id, numero_id, jid, tipo_jid, criada_em) VALUES (7001, 701, '5542999990001@s.whatsapp.net', 'individual', now())";
	private static final String CONVERSA_2 = "INSERT INTO conversa (id, numero_id, jid, tipo_jid, criada_em) VALUES (7002, 702, '5542999990002@s.whatsapp.net', 'individual', now())";

	private static String um(DataSource fonte, String consulta) {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(consulta)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static String fato(long conversa, String texto, String origem) {
		return "INSERT INTO memoria_fato (conversa_id, texto, origem, criado_em, atualizado_em) VALUES (" + conversa + ", '" + texto + "', '" + origem
				+ "', now(), now())";
	}

	@Test
	void a_v37_e_nova_sobre_a_v36_e_o_banco_com_dados_segue_igual() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "36");
		banco.semearComoDono(1, NUMERO_1, CONVERSA_1);
		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP)).as("a V37, a V38, a V39 (O5), a V40 (O6) e a V41 (O7) são novas sobre a V36")
				.isEqualTo(UltimaMigracao.TOTAL - 36);
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
		assertThat(um(s, "SELECT count(*) FROM conversa")).isEqualTo("1");
		for (String t : new String[]{"memoria_fato", "memoria_contato", "memoria_numero"}) {
			assertThat(um(s, "SELECT count(*) FROM " + t)).as(t + " nasce vazia").isEqualTo("0");
			assertThat(um(s, "SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE oid = 'public." + t + "'::regclass")).as(t + " com RLS forçado")
					.isEqualTo("t");
			assertThat(um(s, "SELECT count(*) FROM pg_policy WHERE polrelid = 'public." + t + "'::regclass")).isEqualTo("1");
		}
	}

	@Test
	void o_banco_recusa_origem_invalida_texto_vazio_ou_grande_e_sobre_grande() {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, NUMERO_1, CONVERSA_1);
		assertThatThrownBy(() -> banco.semearComoDono(1, fato(7001, "gosta de terça", "ia"))).isInstanceOf(RuntimeException.class);
		assertThatThrownBy(() -> banco.semearComoDono(1, fato(7001, "", "auto"))).isInstanceOf(RuntimeException.class);
		assertThatThrownBy(() -> banco.semearComoDono(1, fato(7001, "a".repeat(201), "auto"))).isInstanceOf(RuntimeException.class);
		banco.semearComoDono(1, fato(7001, "a".repeat(200), "auto"), fato(7001, "prefere terça", "manual"));
		assertThatThrownBy(() -> banco.semearComoDono(1,
				"INSERT INTO memoria_contato (conversa_id, sobre, atualizado_em) VALUES (7001, '" + "a".repeat(601) + "', now())"))
				.isInstanceOf(RuntimeException.class);
		assertThat(um(banco.comoSuperusuario(), "SELECT count(*) FROM memoria_fato")).isEqualTo("2");
	}

	@Test
	void as_linhas_caem_com_a_conversa_e_com_o_numero_e_um_cliente_nao_aponta_para_a_conversa_de_outro() {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'Cliente B')");
		banco.semearComoDono(1, NUMERO_1, CONVERSA_1);
		banco.semearComoDono(2, NUMERO_2, CONVERSA_2);
		banco.semearComoDono(1, fato(7001, "prefere terça", "manual"),
				"INSERT INTO memoria_contato (conversa_id, sobre, atualizado_em) VALUES (7001, 'Aninha', now())",
				"INSERT INTO memoria_numero (numero_id, lembrar, atualizado_em) VALUES (701, true, now())");
		assertThatThrownBy(() -> banco.semearComoDono(2, fato(7001, "x", "auto"))).as("FK composta: o cliente 2 não escreve na conversa do 1")
				.isInstanceOf(RuntimeException.class);
		assertThatThrownBy(() -> banco.semearComoDono(2, "INSERT INTO memoria_numero (numero_id, lembrar, atualizado_em) VALUES (701, true, now())"))
				.isInstanceOf(RuntimeException.class);
		banco.semearComoDono(2, fato(7002, "outro", "auto"));
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT count(*) FROM memoria_fato")).isEqualTo("2");
		banco.semearComoDono(1, "DELETE FROM conversa WHERE id = 7001");
		assertThat(um(s, "SELECT count(*) FROM memoria_fato WHERE conversa_id = 7001")).isEqualTo("0");
		assertThat(um(s, "SELECT count(*) FROM memoria_contato")).isEqualTo("0");
		assertThat(um(s, "SELECT count(*) FROM memoria_numero")).isEqualTo("1");
		banco.semearComoDono(1, "DELETE FROM numero WHERE id = 701");
		assertThat(um(s, "SELECT count(*) FROM memoria_numero")).as("cai com o número").isEqualTo("0");
		assertThat(um(s, "SELECT count(*) FROM memoria_fato")).as("o fato do cliente 2 fica").isEqualTo("1");
	}

	@Test
	void cada_cliente_so_ve_a_memoria_dele() {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'Cliente B')");
		banco.semearComoDono(1, NUMERO_1, CONVERSA_1, fato(7001, "do um", "auto"));
		banco.semearComoDono(2, NUMERO_2, CONVERSA_2, fato(7002, "do dois", "auto"));
		assertThat(um(banco.comoAppDoCliente(1), "SELECT string_agg(texto, ',') FROM memoria_fato")).isEqualTo("do um");
		assertThat(um(banco.comoAppDoCliente(2), "SELECT string_agg(texto, ',') FROM memoria_fato")).isEqualTo("do dois");
	}

	@Test
	void a_aplicacao_le_inclui_corrige_e_apaga_mas_nao_trunca() {
		var banco = PostgresDeTeste.migrado();
		var s = banco.comoSuperusuario();
		for (String t : new String[]{"memoria_fato", "memoria_contato", "memoria_numero"}) {
			for (String esperado : new String[]{"SELECT:t", "INSERT:t", "UPDATE:t", "DELETE:t", "TRUNCATE:f"}) {
				String[] p = esperado.split(":");
				assertThat(um(s, "SELECT has_table_privilege('" + PostgresDeTeste.APP + "', 'public." + t + "', '" + p[0] + "')")).as(t + " " + p[0])
						.isEqualTo(p[1]);
			}
		}
	}
}
