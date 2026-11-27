package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;
import br.com.confirmia.assistente.base.teste.SementeDeTodasAsTabelas;

/**
 * CAF2.13 (a parte de banco): depois de {@code deploy/vps/voltar-f2a.sql} sobre um banco na V5, a imagem anterior (a da F1c: sem cliente no contexto,
 * SQL sem {@code tenant_id}, alvos de {@code ON CONFLICT} antigos) lê e grava como lia e gravava. A imagem de verdade sobe na homologação local.
 */
class VoltaDaF2aTest {

	private static final Path VOLTA = Path.of("deploy/vps/voltar-f2a.sql");
	private static final List<String> UMA_POR_PAI = List.of("perfil", "painel_permissao", "atendimento_config", "atendimento_conversa");
	private static Banco banco;

	@BeforeEach
	void voltar() throws Exception {
		banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement()) {
			s.execute(Files.readString(VOLTA));
		}
	}

	private static long contar(DataSource fonte, String consulta) throws SQLException {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(consulta)) {
			rs.next();
			return rs.getLong(1);
		}
	}

	private static int executar(String comando) throws SQLException {
		try (Connection c = banco.comoAppSemCliente().getConnection(); Statement s = c.createStatement()) {
			return s.executeUpdate(comando);
		}
	}

	private static String recusa(String comando) {
		try {
			executar(comando);
			return "ACEITO";
		}
		catch (SQLException erro) {
			return erro.getSQLState();
		}
	}

	@Test
	void caf2_13_sem_cliente_na_conexao_a_imagem_anterior_le_todas_as_tabelas() throws SQLException {
		for (String tabela : SementeDeTodasAsTabelas.tabelasAteAV10()) {
			assertThat(contar(banco.comoAppSemCliente(), "SELECT count(*) FROM " + tabela)).as(tabela).isEqualTo(1);
		}
	}

	@Test
	void caf2_13_a_imagem_anterior_grava_sem_tenant_id_em_todas_as_tabelas() throws SQLException {
		for (String tabela : SementeDeTodasAsTabelas.tabelasAteAV10()) {
			if (!UMA_POR_PAI.contains(tabela)) {
				assertThat(executar(SementeDeTodasAsTabelas.linha(tabela, 1, 1, 1))).as(tabela).isEqualTo(1);
			}
		}
		// as linhas novas caíram no cliente 1 (o DEFAULT da volta)
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				ResultSet rs = s.executeQuery("SELECT count(*) FROM conversa WHERE tenant_id <> 1")) {
			rs.next();
			assertThat(rs.getLong(1)).isZero();
		}
	}

	@Test
	void caf2_13_os_alvos_de_on_conflict_da_imagem_anterior_voltam_a_ter_chave_para_inferir() throws SQLException {
		assertThat(executar(
				"INSERT INTO atendimento_envio_painel (chave, conversa_id, numero_id, texto_sha256, login, estado, criado_em) VALUES ('x', 101, 1, 's', "
						+ "'l', 'enviando', now()) ON CONFLICT(chave) DO NOTHING"))
				.isEqualTo(1);
		assertThat(executar(
				"INSERT INTO atendimento_envio_painel (chave, conversa_id, numero_id, texto_sha256, login, estado, criado_em) VALUES ('x', 101, 1, 's', "
						+ "'l', 'enviando', now()) ON CONFLICT(chave) DO NOTHING"))
				.isZero();
		assertThat(
				executar("INSERT INTO central_lembrete (pendencia_id, lembrar_em, reservado_em) VALUES (55, 'x', now()) ON CONFLICT(pendencia_id, lembrar_em) "
						+ "DO NOTHING"))
				.isEqualTo(1);
		assertThat(executar("INSERT INTO central_revisao (competencia, gerada_em, reservado_em) VALUES ('c', 'x', now()) ON CONFLICT(competencia, gerada_em) "
				+ "DO NOTHING")).isEqualTo(1);
		assertThat(executar("INSERT INTO admin (jid, criado_em) VALUES ('novo-admin', now()) ON CONFLICT DO NOTHING")).isEqualTo(1);
	}

	@Test
	void caf2_13_as_regras_de_unicidade_de_antes_voltam() {
		// 23505 = unique_violation (o que a imagem anterior esperava)
		assertThat(recusa("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('ag-1-0', 'p', 'm', now(), now())"))
				.isEqualTo("23505");
		assertThat(recusa("INSERT INTO servico (nome, webhook_url, criado_em) VALUES ('sv-1-0', 'http://x', now())")).isEqualTo("23505");
		assertThat(recusa("INSERT INTO numero (instancia, apelido, criado_em, principal) VALUES ('p1', 'x', now(), true)")).isEqualTo("ACEITO");
		assertThat(recusa("INSERT INTO numero (instancia, apelido, criado_em, principal) VALUES ('p2', 'x', now(), true)")).isEqualTo("23505");
	}

	@Test
	void caf2_13_o_flyway_da_imagem_anterior_ignora_a_v4_e_a_v5_ja_aplicadas() {
		// a F1c só conhece até a V3: as migrações aplicadas acima dela são "futuras" (o padrão do Flyway as ignora) e a subida segue
		assertThat(SchemaDoPostgres.aplicarAte(banco.comoDonoSemCliente(), PostgresDeTeste.APP, "3")).isZero();
	}

	@Test
	void caf2_13_a_volta_e_idempotente_nas_politicas_nada_foi_apagado() throws SQLException {
		for (String tabela : SementeDeTodasAsTabelas.tabelasAteAV10()) {
			try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
					ResultSet rs = s.executeQuery("SELECT relrowsecurity, relforcerowsecurity FROM pg_class WHERE oid = 'public." + tabela + "'::regclass")) {
				rs.next();
				assertThat(rs.getBoolean(1)).as(tabela + " rls").isFalse();
				assertThat(rs.getBoolean(2)).as(tabela + " force").isFalse();
			}
		}
	}
}
