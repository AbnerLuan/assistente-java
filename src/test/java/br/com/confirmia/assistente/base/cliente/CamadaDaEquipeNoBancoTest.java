package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;

/**
 * O banco fecha a camada da equipe (spec F4, F4a, D2, CAF4.2): a aplicação no cliente A, no global, sem nada, ou com a chave {@code app.camada} em qualquer valor que
 * não seja exatamente {@code 'equipe'} lê zero linhas das tabelas do schema {@code equipe} (lidas do catálogo) e a escrita é recusada; na camada, lê e grava; na
 * camada, as tabelas de negócio devolvem zero linhas e o {@code INSERT} nelas falha.
 */
class CamadaDaEquipeNoBancoTest {

	private static Banco banco;
	private static List<String> tabelas;

	@BeforeAll
	static void semear() throws SQLException {
		banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'Cliente B')");
		banco.semearComoDono(1, "INSERT INTO numero (instancia, apelido, criado_em) VALUES ('a', 'da-a', now())");
		try (Connection c = banco.comoDonoNaCamada().getConnection(); Statement s = c.createStatement()) {
			s.execute(
					"INSERT INTO equipe.membro (login, nome, senha_hash, papel, criado_em, atualizado_em) VALUES ('ana', 'Ana', 'x', 'equipe', now(), now())");
			// uma linha em cada tabela da V11, da V12, da V14 e da V18 (a camada responde com o que tem)
			s.execute("INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_em) VALUES (1, 1, 'estetica', 'equipe', now())");
			s.execute("INSERT INTO equipe.acesso (membro_id, cliente_id, modo, aberto_em, expira_em) VALUES (1, 1, 'ver', now(), now())");
			s.execute("INSERT INTO equipe.resumo_do_cliente (cliente_id, calculado_em) VALUES (1, now())");
			s.execute(
					"INSERT INTO equipe.atendimento_de_suporte (cliente_id, membro_id, em, canal, minutos, resumo, criado_em) VALUES (1, 1, now(), 'outro', 5, 'sintetico', now())");
			s.execute("INSERT INTO equipe.alerta_da_equipe (cliente_id, tipo, dia, enviado_em) VALUES (1, 'numero_desconectado', current_date, now())");
			s.execute("INSERT INTO equipe.conta (cliente_id, razao_social, documento, email_cobranca, criado_em, atualizado_em) "
					+ "VALUES (1, 'Razao', '00', 'c@x.test', now(), now())");
			s.execute("INSERT INTO equipe.plano (codigo, nome, preco_mensal_centavos) VALUES ('p', 'Plano', 100)");
			s.execute("INSERT INTO equipe.assinatura (cliente_id, plano_id, periodicidade, estado, criado_em, atualizado_em) "
					+ "VALUES (1, 1, 'mensal', 'ativa', now(), now())");
			s.execute("INSERT INTO equipe.pagamento (assinatura_id, cliente_id, valor_centavos, forma, estado, vencimento, criado_em) "
					+ "VALUES (1, 1, 100, 'pix', 'pendente', current_date, now())");
			// a V39 (O5): uma função liberada para o cliente 1
			s.execute(
					"INSERT INTO equipe.funcao_do_cliente (cliente_id, funcao, ligada, motivo, feito_em) VALUES (1, 'envio_em_massa', true, 'Teste sintético', now())");
			// a V57 (LD): um lead do site (número inventado)
			s.execute("INSERT INTO equipe.lead (nome, whatsapp, nicho, pagina, politica_versao, criado_em, atualizado_em) "
					+ "VALUES ('Lead Sintético', '5542900000001', 'estetica', '/estetica/', '4', now(), now())");
			// a V54 (X20): o histórico da marca de conta de teste
			s.execute("INSERT INTO equipe.historico_da_conta_de_teste (cliente_id, marcada, motivo, membro_id, em) VALUES (1, true, 'sintetico', 1, now())");
			// a V34 (I1) traz a versão 1 das regras fixas e do segmento; só o rascunho precisa de linha
			s.execute("INSERT INTO equipe.ia_rascunho (camada, conteudo, atualizado_em) VALUES ('regras_fixas', '{\"texto\": \"x\"}'::jsonb, now())");
			// a da V38 (CAI2.5): quem publica a IA
			s.execute(
					"INSERT INTO equipe.membro_permissao (membro_id, permissao, ligada, motivo, por, em) VALUES (1, 'publicar_ia', true, 'sintetico', 1, now())");
			// as três da V17 (C2): o pré-cadastro, o código de uso único e as tentativas de taxa
			s.execute("INSERT INTO equipe.cadastro (nome, email, criado_em) VALUES ('N', 'n@x.test', now())");
			s.execute("INSERT INTO equipe.codigo (tipo, hash, cadastro_id, expira_em, criado_em) VALUES ('verificacao', 'h', 1, now(), now())");
			s.execute("INSERT INTO equipe.tentativa (tipo, chave, criado_em) VALUES ('cadastro_ip', 'k', now())");
			// as da V29 (A, cobrança): a condição comercial, o evento da assinatura e a caixa do webhook do Asaas (o preço do plano vem da semente da migração)
			s.execute(
					"INSERT INTO equipe.condicao_comercial (assinatura_id, cliente_id, tipo, valor, inicio, motivo, criado_em) VALUES (1, 1, 'desconto_valor', 100, current_date, 'sintetico', now())");
			s.execute(
					"INSERT INTO equipe.evento_da_assinatura (assinatura_id, cliente_id, de, para, origem, em) VALUES (1, 1, 'ativa', 'ativa', 'equipe', now())");
			s.execute(
					"INSERT INTO equipe.evento_asaas (asaas_evento_id, tipo, tentativa_em, recebido_em) VALUES ('evt_teste_sintetico', 'PAYMENT_RECEIVED', now(), now())");
			// a da V33 (D, dados cadastrais): uma versão
			s.execute(
					"INSERT INTO equipe.dados_cadastrais (cliente_id, versao, criado_em, alterado_por_tipo, origem) VALUES (1, 9, now(), 'sistema', 'migracao')");
			// a da V27 (J): o registro de acesso dos membros
			s.execute("INSERT INTO equipe.registro_de_acesso_do_membro (membro_id, ip, momento) VALUES (1, '203.0.113.2', now())");
		}
		tabelas = new ArrayList<>();
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement();
				ResultSet rs = s.executeQuery("SELECT c.relname FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'equipe' "
						+ "AND c.relkind = 'r' ORDER BY c.relname")) {
			while (rs.next()) {
				tabelas.add(rs.getString(1));
			}
		}
	}

	static List<String> tabelas() {
		return tabelas;
	}

	static List<String> comoFechadas() {
		return List.of("cliente", "global", "sem", "EQUIPE", " equipe", "equipe ", "Equipe", "equipe;", "'equipe'", "");
	}

	private static DataSource como(String forma) {
		return switch (forma) {
			case "cliente" -> banco.comoAppDoCliente(1);
			case "global" -> banco.comoAppComValorCru("");
			case "sem" -> banco.comoAppSemCliente();
			default -> banco.comoAppComCamadaCrua(forma);
		};
	}

	private static long contar(DataSource fonte, String tabela) throws SQLException {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT count(*) FROM " + tabela)) {
			rs.next();
			return rs.getLong(1);
		}
	}

	@Test
	void a_camada_tem_as_tabelas_das_v10_a_v40() {
		assertThat(tabelas).containsExactly("acesso", "alerta_da_equipe", "assinatura", "atendimento_de_suporte", "ativacao", "cadastro", "codigo",
				"condicao_comercial",
				"conta", "dados_cadastrais", "evento_asaas", "evento_da_assinatura", "funcao_do_cliente", "historico_da_conta_de_teste",
				"ia_modelo_segmento_versao", "ia_rascunho",
				"ia_regras_da_agenda_versao",
				"ia_regras_fixas_versao",
				"lead", "membro", "membro_permissao", "pagamento",
				"plano",
				"preco_do_plano", "registro_de_acesso_do_membro", "resumo_do_cliente", "tentativa");
	}

	@ParameterizedTest
	@MethodSource("tabelas")
	void caf4_2_na_camada_a_tabela_responde(String tabela) throws SQLException {
		assertThat(contar(banco.comoAppNaCamada(), "equipe." + tabela)).isGreaterThanOrEqualTo(1);
	}

	@ParameterizedTest
	@MethodSource("tabelas")
	void caf4_2_fora_da_camada_a_tabela_devolve_zero_linhas_em_qualquer_forma(String tabela) throws SQLException {
		for (String forma : comoFechadas()) {
			assertThat(contar(como(forma), "equipe." + tabela)).as("forma '%s'", forma).isZero();
		}
	}

	@Test
	void caf4_2_fora_da_camada_a_escrita_e_recusada() throws SQLException {
		for (String forma : comoFechadas()) {
			try (Connection c = como(forma).getConnection(); Statement s = c.createStatement()) {
				assertThatThrownBy(() -> s.execute("INSERT INTO equipe.membro (login, nome, senha_hash, papel, criado_em, atualizado_em) "
						+ "VALUES ('intruso', 'I', 'x', 'equipe', now(), now())")).as("INSERT na forma '%s'", forma).isInstanceOf(SQLException.class)
						.hasMessageContaining("row-level security");
				// O UPDATE e o DELETE não enxergam linha nenhuma: nada muda (e a aplicação nem tem DELETE)
				assertThat(s.executeUpdate("UPDATE equipe.membro SET nome = 'invadido'")).as("UPDATE na forma '%s'", forma).isZero();
			}
		}
		try (Connection c = banco.comoAppNaCamada().getConnection(); Statement s = c.createStatement();
				ResultSet rs = s.executeQuery("SELECT nome FROM equipe.membro WHERE login = 'ana'")) {
			rs.next();
			assertThat(rs.getString(1)).isEqualTo("Ana");
		}
	}

	@Test
	void caf4_2_na_camada_grava_e_atualiza_mas_a_aplicacao_nao_apaga() throws SQLException {
		try (Connection c = banco.comoAppNaCamada().getConnection(); Statement s = c.createStatement()) {
			s.execute(
					"INSERT INTO equipe.membro (login, nome, senha_hash, papel, criado_em, atualizado_em) VALUES ('bia', 'Bia', 'x', 'equipe', now(), now())");
			assertThat(s.executeUpdate("UPDATE equipe.membro SET nome = 'Bia 2' WHERE login = 'bia'")).isEqualTo(1);
			assertThatThrownBy(() -> s.execute("DELETE FROM equipe.membro WHERE login = 'bia'")).isInstanceOf(SQLException.class)
					.hasMessageContaining("permission denied");
		}
		try (Connection c = banco.comoDonoNaCamada().getConnection(); Statement s = c.createStatement()) {
			s.execute("DELETE FROM equipe.membro WHERE login = 'bia'");
		}
	}

	@Test
	void caf4_2_na_camada_as_tabelas_de_negocio_devolvem_zero_linhas_e_o_insert_falha() throws SQLException {
		var fonte = banco.comoAppNaCamada();
		assertThat(contar(fonte, "numero")).isZero();
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement()) {
			assertThatThrownBy(() -> s.execute("INSERT INTO numero (instancia, apelido, criado_em) VALUES ('x', 'x', now())")).isInstanceOf(SQLException.class);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"cliente", "global"})
	void a_funcao_da_chave_responde_nulo_sem_a_camada(String forma) throws SQLException {
		try (Connection c = como(forma).getConnection(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT equipe.app_camada_atual()")) {
			rs.next();
			assertThat(rs.getString(1)).isNull();
		}
	}
}
