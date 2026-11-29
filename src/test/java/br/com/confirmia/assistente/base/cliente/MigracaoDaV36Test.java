package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec I3 (V36, agente do cliente): a migração liga ao segmento (e à versão 1) os números de cliente com ativação que ainda não tinham nicho, sem mudar o texto deles; não liga
 * quem não tem ativação, quem tem segmento sem modelo publicado nem quem já tinha nicho. As três funções de leitura valem de dentro de um cliente, e a do segmento do cliente devolve
 * só o do próprio cliente.
 */
class MigracaoDaV36Test {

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

	private static String numero(DataSource s, int id) {
		return um(s,
				"SELECT coalesce(nicho, '-') || ':' || coalesce(nicho_versao::text, '-') || ':' || coalesce(ia_instrucoes, '-') FROM public.atendimento_config WHERE numero_id = "
						+ id);
	}

	@Test
	void a_migracao_liga_os_numeros_ao_segmento_sem_mudar_o_texto_e_so_onde_deve() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "34");
		var s = banco.comoSuperusuario();
		executar(s,
				"INSERT INTO public.cliente (id, nome, situacao) VALUES (2, 'Negocio B', 'ativo'), (3, 'Negocio C', 'ativo'), (4, 'Negocio D', 'ativo'), (5, 'Negocio E', 'ativo')",
				"INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_em) VALUES (2, 1, 'estetica', 'equipe', now()), (3, 1, 'outro', 'equipe', now()), "
						+ "(5, 1, 'estetica', 'equipe', now())",
				"INSERT INTO public.numero (id, tenant_id, instancia, apelido, criado_em) VALUES (20, 2, 'atend-b', 'B', now()), (21, 2, 'atend-b2', 'B2', now()), "
						+ "(30, 3, 'atend-c', 'C', now()), (40, 4, 'atend-d', 'D', now()), (50, 5, 'atend-e', 'E', now())",
				"INSERT INTO public.atendimento_config (numero_id, tenant_id, modo, fuso, ia_instrucoes, nicho, nicho_versao, atualizado_em) VALUES "
						+ "(20, 2, 'desligado', 'America/Sao_Paulo', 'instrucoes-b', NULL, NULL, now()), "
						+ "(21, 2, 'desligado', 'America/Sao_Paulo', 'instrucoes-b2', 'estetica', 1, now()), "
						+ "(30, 3, 'desligado', 'America/Sao_Paulo', 'instrucoes-c', NULL, NULL, now()), "
						+ "(40, 4, 'desligado', 'America/Sao_Paulo', 'instrucoes-d', NULL, NULL, now()), "
						+ "(50, 5, 'desligado', 'America/Sao_Paulo', NULL, NULL, NULL, now())");
		SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP);

		assertThat(numero(s, 20)).as("com ativação e modelo publicado: ligado à versão 1, texto igual").isEqualTo("estetica:1:instrucoes-b");
		assertThat(numero(s, 21)).as("já tinha nicho: não muda").isEqualTo("estetica:1:instrucoes-b2");
		assertThat(numero(s, 30)).as("segmento sem modelo publicado: não liga").isEqualTo("-:-:instrucoes-c");
		assertThat(numero(s, 40)).as("sem ativação (a instalação, por exemplo): não liga").isEqualTo("-:-:instrucoes-d");
		assertThat(numero(s, 50)).as("sem texto nenhum também liga, e continua sem texto").isEqualTo("estetica:1:-");
		assertThat(um(s, "SELECT count(*) FROM public.atendimento_config WHERE nicho_aplicado_em IS NOT NULL")).as("não finge que a equipe aplicou o modelo")
				.isEqualTo("0");
		assertThat(um(s, "SELECT relforcerowsecurity FROM pg_class WHERE oid = 'public.atendimento_config'::regclass")).as("o FORCE volta antes do fim")
				.isEqualTo("t");
	}

	@Test
	void as_funcoes_de_leitura_valem_de_dentro_do_cliente_e_o_segmento_do_cliente_e_so_o_dele() {
		var banco = PostgresDeTeste.migrado();
		var s = banco.comoSuperusuario();
		executar(s, "INSERT INTO public.cliente (id, nome, situacao) VALUES (2, 'Negocio B', 'ativo'), (3, 'Negocio C', 'ativo')",
				"INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_em) VALUES (2, 1, 'estetica', 'equipe', now()), (3, 1, 'outro', 'equipe', now())");
		var b = banco.comoAppDoCliente(2);
		assertThat(um(b, "SELECT equipe.ia_segmento_do_cliente_atual()")).isEqualTo("estetica");
		assertThat(um(banco.comoAppDoCliente(3), "SELECT equipe.ia_segmento_do_cliente_atual()")).as("nunca o de outro cliente").isEqualTo("outro");
		assertThat(um(banco.comoAppDoCliente(1), "SELECT equipe.ia_segmento_do_cliente_atual() IS NULL")).isEqualTo("t");
		assertThat(um(b, "SELECT r_versao FROM equipe.ia_segmento_versao('estetica', 1)")).isEqualTo("1");
		assertThat(um(b, "SELECT count(*) FROM equipe.ia_segmento_versao('estetica', 99)")).isEqualTo("0");
		assertThat(um(b, "SELECT r_segmento || ':' || r_versao || ':' || r_nome FROM equipe.ia_segmentos_publicados()")).isEqualTo("estetica:1:Estética");
		// a tabela continua fechada para a sessão do cliente (o RLS da camada não devolve linha)
		assertThat(um(b, "SELECT count(*) FROM equipe.ativacao")).isEqualTo("0");
	}

	@Test
	void as_tres_funcoes_sao_security_definer_com_search_path_fixo_e_sem_execute_para_public() {
		var banco = PostgresDeTeste.migrado();
		var s = banco.comoSuperusuario();
		String funcoes = "p.pronamespace = 'equipe'::regnamespace AND p.proname IN ('ia_segmento_versao', 'ia_segmentos_publicados', 'ia_segmento_do_cliente_atual')";
		assertThat(um(s, "SELECT count(*) FROM pg_proc p WHERE " + funcoes)).isEqualTo("3");
		assertThat(um(s, "SELECT count(*) FROM pg_proc p WHERE " + funcoes + " AND p.prosecdef")).as("SECURITY DEFINER").isEqualTo("3");
		assertThat(um(s, "SELECT count(*) FROM pg_proc p WHERE " + funcoes + " AND p.proconfig::text LIKE '%search_path=pg_catalog, pg_temp%'"))
				.as("search_path fixo")
				.isEqualTo("3");
		assertThat(um(s, "SELECT count(*) FROM pg_proc p, aclexplode(p.proacl) a WHERE " + funcoes + " AND a.grantee = 0 AND a.privilege_type = 'EXECUTE'"))
				.as("sem EXECUTE para PUBLIC").isEqualTo("0");
		assertThat(um(s, "SELECT count(*) FROM pg_proc p WHERE " + funcoes + " AND pg_get_userbyid(p.proowner) = '" + SchemaDoPostgres.PAPEL_RESOLVEDOR + "'"))
				.as("do resolvedor").isEqualTo("3");
		assertThat(um(s, "SELECT count(*) FROM pg_proc p WHERE " + funcoes + " AND has_function_privilege('" + PostgresDeTeste.APP + "', p.oid, 'EXECUTE')"))
				.as("a aplicação executa").isEqualTo("3");
	}
}
