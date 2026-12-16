package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CompletableFuture;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec D, D1: a V33 sobre uma base com clientes (CAD1.9), as permissões e o isolamento da tabela de versões (CAD1.3 e CAD1.4), a gravação (CAD1.1, CAD1.2, CAD1.8) e a concorrência
 * de duas gravações no mesmo instante. Tudo sintético.
 */
class MigracaoDaV33Test {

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

	private static String gravar(long cliente, String json, int base) {
		return "SELECT equipe.gravar_dados_cadastrais(" + cliente + ", '" + json + "'::jsonb, " + base + ", 'cliente', 20, now())::text";
	}

	/** A base na V32 com um cliente completo (B), um sem nada (C) e o da instalação; depois aplica a V33. */
	private static PostgresDeTeste.Banco baseMigrada() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "32");
		var s = banco.comoSuperusuario();
		executar(s, "INSERT INTO public.cliente (id, nome, situacao) VALUES (2, 'Clinica B', 'ativo'), (3, 'Clinica C', 'ativo')",
				"INSERT INTO painel_usuario (id, tenant_id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (20, 2, 'b@b.example', 'Ana B', 'x', false, now(), now())",
				"INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_em) VALUES (2, 20, 'estetica', 'autocadastro', now())",
				"INSERT INTO formulario_de_ativacao (tenant_id, respostas, criado_em, atualizado_em) VALUES (2, '{\"nome_da_clinica\":\"Clinica Aurora\",\"cidade\":\"Cidade Sintetica\"}'::jsonb, now(), now())",
				"INSERT INTO equipe.conta (cliente_id, razao_social, documento, email_cobranca, criado_em, atualizado_em) VALUES (2, 'B Ltda', '11222333000181', 'fin@b.example', now(), now())");
		SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP);
		return banco;
	}

	@Test
	void cad1_9_todo_cliente_existente_ganha_a_versao_1_com_o_que_ja_se_sabia_e_a_conta_nao_muda() {
		var s = baseMigrada().comoSuperusuario();
		assertThat(um(s, "SELECT count(*) FROM equipe.dados_cadastrais")).isEqualTo(um(s, "SELECT count(*) FROM public.cliente"));
		assertThat(um(s, "SELECT count(*) FROM equipe.dados_cadastrais WHERE versao = 1 AND origem = 'migracao' AND alterado_por_tipo = 'sistema'"))
				.isEqualTo(um(s, "SELECT count(*) FROM public.cliente"));
		assertThat(um(s,
				"SELECT concat_ws('|', tipo_pessoa, nome_do_negocio, nome_legal, documento, responsavel_nome, responsavel_email, cidade, email_fiscal, cep, responsavel_telefone)"
						+ " FROM equipe.dados_cadastrais WHERE cliente_id = 2"))
				.isEqualTo("juridica|Clinica Aurora|B Ltda|11222333000181|Ana B|b@b.example|Cidade Sintetica|fin@b.example");
		assertThat(um(s,
				"SELECT concat_ws('|', tipo_pessoa, nome_do_negocio, nome_legal, documento, responsavel_nome, cidade) FROM equipe.dados_cadastrais WHERE cliente_id = 3"))
				.as("o que não existe fica nulo").isEmpty();
		assertThat(um(s,
				"SELECT razao_social || '|' || documento || '|' || email_cobranca || '|' || dados_no_asaas_pendente FROM equipe.conta WHERE cliente_id = 2"))
				.isEqualTo("B Ltda|11222333000181|fin@b.example|false");
	}

	@Test
	void cad1_3_a_aplicacao_nao_atualiza_nem_apaga_versao_e_so_a_camada_insere() {
		var banco = baseMigrada();
		var camada = banco.comoAppNaCamada();
		assertThat(um(camada, "SELECT count(*) FROM equipe.dados_cadastrais")).isNotEqualTo("0");
		assertThatThrownBy(() -> executar(camada, "UPDATE equipe.dados_cadastrais SET cidade = 'Outra'")).isInstanceOf(IllegalStateException.class)
				.hasRootCauseInstanceOf(SQLException.class);
		assertThatThrownBy(() -> executar(camada, "DELETE FROM equipe.dados_cadastrais")).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> executar(camada, "TRUNCATE equipe.dados_cadastrais")).isInstanceOf(IllegalStateException.class);
		assertThat(um(banco.comoSuperusuario(), "SELECT count(*) FROM equipe.dados_cadastrais WHERE cidade = 'Outra'")).isEqualTo("0");
		// fora da camada a tabela não responde nem recebe linha
		var doCliente = banco.comoAppDoCliente(2);
		assertThat(um(doCliente, "SELECT count(*) FROM equipe.dados_cadastrais")).isEqualTo("0");
		assertThatThrownBy(() -> executar(doCliente,
				"INSERT INTO equipe.dados_cadastrais (cliente_id, versao, criado_em, alterado_por_tipo, origem) VALUES (2, 9, now(), 'cliente', 'painel')"))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void cad1_1_cad1_2_cad1_4_o_cliente_grava_versao_nova_le_so_a_vigente_e_nunca_a_de_outro() {
		var banco = baseMigrada();
		var s = banco.comoSuperusuario();
		var b = banco.comoAppDoCliente(2);
		assertThat(um(b, gravar(2, "{\"responsavel_telefone\":\"11999990001\"}", 1))).contains("\"gravada\"").contains("\"versao\": 2");
		assertThat(um(b, gravar(2, "{\"responsavel_telefone\":\"11999990002\"}", 2))).contains("\"versao\": 3");
		assertThat(um(b, gravar(2, "{\"responsavel_telefone\":\"11999990004\"}", 3))).contains("\"versao\": 4");
		assertThat(um(b, "SELECT equipe.dados_cadastrais_do_cliente(2)->>'versao'")).as("a leitura devolve a vigente").isEqualTo("4");
		assertThat(um(b, "SELECT equipe.dados_cadastrais_do_cliente(2)->>'responsavel_telefone'")).isEqualTo("11999990004");
		assertThat(um(s, "SELECT string_agg(coalesce(responsavel_telefone, '-'), ',' ORDER BY versao) FROM equipe.dados_cadastrais WHERE cliente_id = 2"))
				.as("as anteriores seguem iguais").isEqualTo("-,11999990001,11999990002,11999990004");
		// CAD1.2: o mesmo conteúdo não cria versão
		assertThat(um(b, gravar(2, "{\"responsavel_telefone\":\"11999990004\"}", 4))).contains("\"sem_mudanca\"").contains("\"versao\": 4");
		assertThat(um(s, "SELECT count(*) FROM equipe.dados_cadastrais WHERE cliente_id = 2")).isEqualTo("4");
		// a versão-base desatualizada é conflito e nada se grava
		assertThat(um(b, gravar(2, "{\"responsavel_telefone\":\"11999990009\"}", 2))).contains("\"conflito\"");
		assertThat(um(s, "SELECT count(*) FROM equipe.dados_cadastrais WHERE cliente_id = 2")).isEqualTo("4");
		// CAD1.4: nunca lê nem grava o de outro cliente, nem como equipe sem a camada
		assertThat(um(b, "SELECT equipe.dados_cadastrais_do_cliente(3)::text")).isNull();
		assertThat(um(b, gravar(3, "{\"cidade\":\"Invasora\"}", 1))).contains("\"negada\"");
		assertThat(um(b, "SELECT equipe.gravar_dados_cadastrais(2, '{\"cidade\":\"Invasora\"}'::jsonb, 4, 'equipe', 1, now())::text")).contains("\"negada\"");
		assertThat(um(banco.comoAppSemCliente(), "SELECT equipe.dados_cadastrais_do_cliente(2)::text")).isNull();
		assertThat(um(s, "SELECT count(*) FROM equipe.dados_cadastrais WHERE cidade = 'Invasora'")).isEqualTo("0");
		// as funções internas não são da aplicação
		assertThatThrownBy(() -> um(b, "SELECT equipe.inserir_versao_dos_dados(2, '{}'::jsonb, NULL, 'sistema', NULL, 'migracao', now())"))
				.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> um(b, "SELECT equipe.versao_inicial_dos_dados(2, 'migracao', now(), 'sistema', NULL)"))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void cad1_8_a_versao_nova_copia_razao_social_documento_e_email_para_a_conta_na_mesma_instrucao() {
		var banco = baseMigrada();
		var s = banco.comoSuperusuario();
		var b = banco.comoAppDoCliente(2);
		assertThat(um(b, gravar(2,
				"{\"nome_legal\":\"B Serviços S.A.\",\"documento\":\"99887766000155\",\"email_fiscal\":\"nota@b.example\",\"tipo_pessoa\":\"juridica\"}", 1)))
				.contains("\"gravada\"");
		assertThat(um(s, "SELECT razao_social || '|' || documento || '|' || email_cobranca FROM equipe.conta WHERE cliente_id = 2"))
				.isEqualTo("B Serviços S.A.|99887766000155|nota@b.example");
		// cliente sem conta: grava a versão e não cria conta (ficha incompleta; a V56/AS2 só cria com razão social, documento e e-mail)
		assertThat(um(banco.comoAppDoCliente(3), "SELECT equipe.gravar_dados_cadastrais(3, '{\"cidade\":\"C\"}'::jsonb, 1, 'cliente', 30, now())::text"))
				.contains("\"gravada\"");
		assertThat(um(s, "SELECT count(*) FROM equipe.conta WHERE cliente_id = 3")).isEqualTo("0");
	}

	@Test
	void duas_gravacoes_no_mesmo_instante_nunca_geram_a_mesma_versao() throws Exception {
		var banco = baseMigrada();
		var b = banco.comoAppDoCliente(2);
		try (Connection a = b.getConnection(); Connection c = b.getConnection()) {
			a.setAutoCommit(false);
			String primeira;
			try (Statement st = a.createStatement(); var rs = st.executeQuery(gravar(2, "{\"cidade\":\"A\"}", 1))) {
				rs.next();
				primeira = rs.getString(1);
			}
			// a segunda parte da MESMA versão-base e espera a primeira confirmar: a UNIQUE a derruba como 'conflito'
			var segunda = CompletableFuture.supplyAsync(() -> {
				try (Statement st = c.createStatement(); var rs = st.executeQuery(gravar(2, "{\"cidade\":\"B\"}", 1))) {
					rs.next();
					return rs.getString(1);
				}
				catch (SQLException erro) {
					throw new IllegalStateException(erro);
				}
			});
			Thread.sleep(300);
			a.commit();
			assertThat(primeira).contains("\"gravada\"");
			assertThat(segunda.get()).contains("\"conflito\"");
		}
		assertThat(um(banco.comoSuperusuario(),
				"SELECT string_agg(versao::text || cidade, ',' ORDER BY versao) FROM equipe.dados_cadastrais WHERE cliente_id = 2 AND versao > 1"))
				.isEqualTo("2A");
	}

	@Test
	void a_v33_so_acrescenta() throws IOException {
		String sql = Files.readString(Path.of("src/main/resources/db/migration/V33__dados_cadastrais.sql"));
		assertThat(sql).doesNotContainPattern("(?im)^[ \t]*(DROP|TRUNCATE|ALTER[ \t]+POLICY)\b");
	}
}
