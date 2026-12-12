package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAG3.7 (spec AG3, DAG3.1): a V46 dá {@code agenda} editar a todo usuário de cliente (tenant diferente de 1) que edita {@code atendimento_conversas}; quem só vê as conversas, quem não as tem e a
 * instalação não mudam; repetir não duplica nem rebaixa; o FORCE do RLS volta ligado.
 */
class MigracaoDaV46Test {

	private static String usuario(long id, String login) {
		return "INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id + ", '" + login + "', '" + login
				+ "', 'x', false, now(), now())";
	}

	private static String permissao(long usuario, String funcao, String nivel) {
		return "INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + usuario + ", '" + funcao + "', '" + nivel + "')";
	}

	@Test
	void a_v46_da_agenda_editar_a_quem_edita_conversas_nos_clientes_e_so_a_eles() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "45");
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'Cliente Sintetico 2')");
		banco.semearComoDono(1, usuario(10, "inst.atendente"), permissao(10, "atendimento_conversas", "editar"));
		banco.semearComoDono(2, usuario(20, "b.recepcao"), permissao(20, "atendimento_conversas", "editar"), permissao(20, "atendimento_envio", "editar"),
				usuario(21, "b.so.ve"), permissao(21, "atendimento_conversas", "ver"), usuario(22, "b.sem.conversas"),
				permissao(22, "cliente_config", "editar"),
				usuario(23, "b.ja.tem"), permissao(23, "atendimento_conversas", "editar"), permissao(23, "agenda", "ver"));
		var s = banco.comoSuperusuario();

		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP)).as("a V46, a V47 e a V48 são novas sobre a V45").isEqualTo(UltimaMigracao.TOTAL - 45);
		assertThat(MigracaoDaV44Test.um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
		assertThat(MigracaoDaV44Test.um(s, "SELECT nivel FROM painel_permissao WHERE usuario_id = 20 AND funcao = 'agenda'"))
				.as("quem edita conversas ganha agenda editar").isEqualTo("editar");
		assertThat(MigracaoDaV44Test.um(s, "SELECT count(*) FROM painel_permissao WHERE usuario_id = 21 AND funcao = 'agenda'"))
				.as("quem só vê as conversas não ganha").isEqualTo("0");
		assertThat(MigracaoDaV44Test.um(s, "SELECT count(*) FROM painel_permissao WHERE usuario_id = 22 AND funcao = 'agenda'"))
				.as("quem não tem conversas não ganha").isEqualTo("0");
		assertThat(MigracaoDaV44Test.um(s, "SELECT count(*) FROM painel_permissao WHERE usuario_id = 10 AND funcao = 'agenda'")).as("a instalação não muda")
				.isEqualTo("0");
		assertThat(MigracaoDaV44Test.um(s, "SELECT nivel FROM painel_permissao WHERE usuario_id = 23 AND funcao = 'agenda'"))
				.as("o que já tinha a função não é mexido").isEqualTo("ver");
		assertThat(MigracaoDaV44Test.um(s, "SELECT count(*) FROM painel_permissao WHERE funcao = 'agenda'")).isEqualTo("2");
		assertThat(MigracaoDaV44Test.um(s, "SELECT count(*) FROM pg_class WHERE relname = 'painel_permissao' AND relforcerowsecurity"))
				.as("o FORCE do RLS voltou").isEqualTo("1");
	}
}
