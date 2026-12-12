package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.atendimento.IaNaNuvem;
import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec I1 (V34, camadas da IA): a migração traz a versão 1 das regras fixas e do segmento estética (iguais ao que a IA já recebia), as tabelas ficam só na camada da equipe
 * e só de inclusão, as funções de leitura valem de qualquer sessão sem abrir a camada, e nenhum número existente muda.
 */
class MigracaoDaV34Test {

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

	private static String arquivo(String caminho) throws IOException {
		return Files.readString(Path.of(caminho), StandardCharsets.UTF_8).strip();
	}

	@Test
	void a_carga_inicial_e_o_texto_de_hoje_regras_fixas_e_modelo_de_estetica() throws IOException {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "32");
		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP))
				.as("a V33 (spec D), a V34, a V35 (G3), a V36 (I3) a V37 (M) , a V38 (I2c), a V39 (O5), a V40 (O6) e a V41 (O7) são novas sobre a V32")
				.isEqualTo(UltimaMigracao.TOTAL - 32);
		var camada = banco.comoDonoNaCamada();
		assertThat(um(camada, "SELECT count(*) FROM equipe.ia_regras_fixas_versao")).isEqualTo("1");
		assertThat(um(camada, "SELECT texto FROM equipe.ia_regras_fixas_versao WHERE versao = 1")).isEqualTo(IaNaNuvem.REGRAS);
		assertThat(um(camada, "SELECT texto FROM equipe.ia_regras_fixas_versao WHERE versao = 1"))
				.isEqualTo(arquivo("src/test/resources/ia-camadas/regras-fixas-v1.txt"));
		assertThat(um(camada, "SELECT motivo FROM equipe.ia_regras_fixas_versao WHERE versao = 1")).startsWith("Carga inicial");
		assertThat(um(camada, "SELECT publicado_por IS NULL FROM equipe.ia_regras_fixas_versao WHERE versao = 1")).isEqualTo("t");
		String modelo = "SELECT %s FROM equipe.ia_modelo_segmento_versao WHERE segmento = 'estetica' AND versao = 1";
		assertThat(um(camada, "SELECT count(*) FROM equipe.ia_modelo_segmento_versao")).isEqualTo("1");
		String pasta = "src/main/resources/nichos/estetica/";
		assertThat(um(camada, modelo.formatted("nome"))).isEqualTo("Estética");
		assertThat(um(camada, modelo.formatted("regras"))).isEqualTo(arquivo(pasta + "regras.md"));
		assertThat(um(camada, modelo.formatted("instrucoes"))).isEqualTo(arquivo(pasta + "instrucoes.md"));
		assertThat(um(camada, modelo.formatted("mensagem_transferencia"))).isEqualTo(arquivo(pasta + "mensagem_transferencia.txt"));
		assertThat(um(camada, modelo.formatted("base_secoes->0->>'texto'"))).isEqualTo(arquivo(pasta + "base.md"));
		assertThat(um(camada, modelo.formatted("jsonb_array_length(base_secoes)"))).isEqualTo("1");
		var retomadas = tools.jackson.databind.json.JsonMapper.builder().build().readTree(arquivo(pasta + "retomadas.json"));
		assertThat(tools.jackson.databind.json.JsonMapper.builder().build().readTree(um(camada, modelo.formatted("retomadas::text")))).isEqualTo(retomadas);
		assertThat(um(camada, modelo.formatted("ajustes::text"))).isEqualTo("{}");
		// o que o modelo de arquivo declara (nome e versão) é o que a carga gravou
		assertThat(arquivo(pasta + "modelo.json")).contains("\"versao\": 1").contains("\"nome\": \"Estética\"");
	}

	@Test
	void a_migracao_nao_muda_nenhum_numero_nem_o_texto_que_ele_tem() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "32");
		var s = banco.comoSuperusuario();
		executar(s, "INSERT INTO public.cliente (id, nome, situacao) VALUES (2, 'Negocio B', 'ativo')",
				"INSERT INTO public.numero (id, tenant_id, instancia, apelido, criado_em) VALUES (10, 2, 'atend-b', 'B', now()), (11, 2, 'atend-c', 'C', now())",
				"INSERT INTO public.atendimento_config (numero_id, tenant_id, modo, fuso, ia_instrucoes, ia_base, nicho, nicho_versao, atualizado_em) "
						+ "VALUES (10, 2, 'desligado', 'America/Sao_Paulo', 'instrucoes-b', 'base-b', 'estetica', 1, now())",
				"INSERT INTO public.atendimento_config (numero_id, tenant_id, modo, fuso, ia_instrucoes, ia_base, atualizado_em) "
						+ "VALUES (11, 2, 'desligado', 'America/Sao_Paulo', 'instrucoes-c', 'base-c', now())");
		String antes = um(s, "SELECT string_agg((to_jsonb(c) - 'acompanhado_ate')::text, '|' ORDER BY numero_id) FROM public.atendimento_config c");
		SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP);
		assertThat(um(s, "SELECT string_agg((to_jsonb(c) - 'acompanhado_ate')::text, '|' ORDER BY numero_id) FROM public.atendimento_config c"))
				.as("nenhuma linha de número mudou")
				.isEqualTo(antes);
		// o que tinha nicho continua apontando para um modelo publicado (a versão 1)
		assertThat(um(banco.comoAppDoCliente(2), "SELECT r_versao FROM equipe.ia_segmento_publicado('estetica')")).isEqualTo("1");
	}

	@Test
	void as_tabelas_so_abrem_na_camada_e_as_versoes_so_aceitam_inclusao() {
		var banco = PostgresDeTeste.migrado();
		var camada = banco.comoAppNaCamada();
		assertThat(um(camada, "SELECT count(*) FROM equipe.ia_regras_fixas_versao")).isEqualTo("1");
		// a camada insere versão nova, mas não edita nem apaga uma versão publicada
		executar(camada, "INSERT INTO equipe.ia_regras_fixas_versao (versao, texto, publicado_em, motivo) VALUES (2, 'nova', now(), 'teste')");
		assertThatThrownBy(() -> executar(camada, "UPDATE equipe.ia_regras_fixas_versao SET texto = 'x' WHERE versao = 2"))
				.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> executar(camada, "DELETE FROM equipe.ia_regras_fixas_versao WHERE versao = 2")).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> executar(camada, "UPDATE equipe.ia_modelo_segmento_versao SET regras = 'x'")).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> executar(camada, "DELETE FROM equipe.ia_modelo_segmento_versao")).isInstanceOf(IllegalStateException.class);
		// versão repetida, motivo vazio e texto vazio são recusados pelo banco
		assertThatThrownBy(
				() -> executar(camada, "INSERT INTO equipe.ia_regras_fixas_versao (versao, texto, publicado_em, motivo) VALUES (2, 'outra', now(), 'm')"))
				.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(
				() -> executar(camada, "INSERT INTO equipe.ia_regras_fixas_versao (versao, texto, publicado_em, motivo) VALUES (3, 'x', now(), ' ')"))
				.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(
				() -> executar(camada, "INSERT INTO equipe.ia_regras_fixas_versao (versao, texto, publicado_em, motivo) VALUES (3, ' ', now(), 'm')"))
				.isInstanceOf(IllegalStateException.class);
		// o rascunho se edita e se apaga
		executar(camada, "INSERT INTO equipe.ia_rascunho (camada, conteudo, atualizado_em) VALUES ('regras_fixas', '{\"texto\": \"a\"}'::jsonb, now())",
				"UPDATE equipe.ia_rascunho SET conteudo = '{\"texto\": \"b\"}'::jsonb WHERE camada = 'regras_fixas'",
				"INSERT INTO equipe.ia_rascunho (camada, conteudo, atualizado_em) VALUES ('segmento:estetica', '{}'::jsonb, now())");
		assertThatThrownBy(() -> executar(camada, "INSERT INTO equipe.ia_rascunho (camada, conteudo, atualizado_em) VALUES ('qualquer', '{}'::jsonb, now())"))
				.isInstanceOf(IllegalStateException.class);
		executar(camada, "DELETE FROM equipe.ia_rascunho");
	}

	@Test
	void de_fora_da_camada_as_tabelas_estao_fechadas_mas_as_funcoes_leem_o_que_vale_hoje() {
		var banco = PostgresDeTeste.migrado();
		executar(banco.comoSuperusuario(), "INSERT INTO public.cliente (id, nome, situacao) VALUES (2, 'Negocio B', 'ativo')");
		for (DataSource fora : new DataSource[]{banco.comoAppDoCliente(2), banco.comoAppSemCliente()}) {
			for (String tabela : new String[]{"ia_regras_fixas_versao", "ia_modelo_segmento_versao", "ia_rascunho"}) {
				assertThat(um(fora, "SELECT count(*) FROM equipe." + tabela)).as(tabela).isEqualTo("0");
				assertThatThrownBy(() -> executar(fora, "INSERT INTO equipe." + tabela + " (versao) VALUES (9)")).isInstanceOf(IllegalStateException.class);
			}
			assertThat(um(fora, "SELECT r_versao || ':' || length(r_texto) FROM equipe.ia_regras_fixas_publicada()"))
					.isEqualTo("1:" + IaNaNuvem.REGRAS.length());
			assertThat(um(fora, "SELECT r_versao || ':' || r_nome FROM equipe.ia_segmento_publicado('estetica')")).isEqualTo("1:Estética");
			assertThat(um(fora, "SELECT count(*) FROM equipe.ia_segmento_publicado('nao-existe')")).isEqualTo("0");
		}
		// a leitura acompanha a publicação (a última versão vale)
		executar(banco.comoAppNaCamada(), "INSERT INTO equipe.ia_regras_fixas_versao (versao, texto, publicado_em, motivo) VALUES (2, 'nova', now(), 'teste')");
		assertThat(um(banco.comoAppDoCliente(2), "SELECT r_versao || ':' || r_texto FROM equipe.ia_regras_fixas_publicada()")).isEqualTo("2:nova");
	}

	@Test
	void as_funcoes_sao_so_leitura_do_resolvedor_sem_execute_para_public_e_uso_ganha_tres_colunas_nulas() {
		var banco = PostgresDeTeste.migrado();
		var s = banco.comoSuperusuario();
		for (String funcao : new String[]{"ia_regras_fixas_publicada", "ia_segmento_publicado"}) {
			assertThat(um(s,
					"SELECT p.prosecdef::text || '|' || pg_get_userbyid(p.proowner) || '|' || array_to_string(p.proconfig, ',') || '|' || p.provolatile::text "
							+ "FROM pg_proc p WHERE p.proname = '" + funcao + "'"))
					.isEqualTo("true|" + SchemaDoPostgres.PAPEL_RESOLVEDOR + "|search_path=pg_catalog, pg_temp|s");
			assertThat(um(s, "SELECT has_function_privilege('public', p.oid, 'EXECUTE')::text FROM pg_proc p WHERE p.proname = '" + funcao + "'"))
					.isEqualTo("false");
			assertThat(um(s,
					"SELECT has_function_privilege('" + PostgresDeTeste.APP + "', p.oid, 'EXECUTE')::text FROM pg_proc p WHERE p.proname = '" + funcao + "'"))
					.isEqualTo("true");
		}
		assertThat(um(s, "SELECT string_agg(column_name || ':' || data_type || ':' || is_nullable, ',' ORDER BY column_name) FROM information_schema.columns "
				+ "WHERE table_schema = 'public' AND table_name = 'uso' AND column_name LIKE 'ia\\_%'"))
				.isEqualTo("ia_regras_versao:integer:YES,ia_segmento:text:YES,ia_segmento_versao:integer:YES");
		assertThat(um(s, "SELECT count(*) FROM equipe.ia_regras_fixas_versao")).as("o superusuário ignora o RLS").isEqualTo("1");
	}

	@Test
	void a_migracao_so_acrescenta() throws IOException {
		String sql = Files.readString(Path.of("src/main/resources/db/migration/V34__ia_em_camadas.sql"));
		assertThat(sql).doesNotContainPattern("(?im)^[ \t]*(DROP|TRUNCATE|CREATE[ \t]+POLICY[ \t]+(?!camada_da_equipe)|ALTER[ \t]+POLICY)\b");
		assertThat(sql).doesNotContainPattern("(?im)^[ \t]*(UPDATE|DELETE)\b");
	}
}
