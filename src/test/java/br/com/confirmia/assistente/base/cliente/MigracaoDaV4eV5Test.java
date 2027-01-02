package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.SementeDeTodasAsTabelas;

/**
 * CAF2.9: um banco com os dados de hoje (cópia sintética do schema da V3, todas as tabelas preenchidas) recebe a V4 e a V5: todas as linhas ficam no
 * cliente 1, as contagens não mudam, a aplicação lê tudo no cliente 1 e o próximo id de {@code cliente} é o 2.
 */
class MigracaoDaV4eV5Test {

	private static Map<String, Long> contagens(DataSource fonte) throws SQLException {
		var mapa = new LinkedHashMap<String, Long>();
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement()) {
			var tabelas = new ArrayList<String>();
			try (ResultSet rs = s.executeQuery("SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename NOT IN ('flyway_schema_history', "
					// as duas da V8 (F3b) são novas, sem dado migrado: o teste de privilégios e da semente do cliente 1 as cobre
					// e as três da V13 (retomada), o aceite da V14 (C1), a da V16 (próximo passo) a identidade do usuário da V17 (C2) e a da V20 (painel do cliente), idem
					+ "'cliente', 'parceiro', 'memoria_numero', 'memoria_contato', 'memoria_fato', 'conversa_leitura', 'agenda', 'agenda_numero', 'agenda_recurso', 'agenda_servico', 'agenda_servico_recurso', 'agenda_compromisso', 'agenda_ocupacao', 'agenda_bloqueio', 'agenda_evento', 'agenda_espera', 'agenda_envio', 'agenda_envio_numero', 'agenda_aviso_do_dia', 'agenda_vaga', 'agenda_comando', 'agenda_aviso_telefone', 'agenda_recado', 'agenda_recado_item', 'ativacao_etapa', 'limite_do_cliente', 'aviso_de_limite', 'retomada_config', 'retomada_envio', 'contato_sem_retomada', 'aceite', 'proximo_passo', 'identidade_do_usuario', 'painel_do_cliente', 'relatorio_emitido', 'relatorio_config', 'formulario_de_ativacao', 'aviso_juridico', 'registro_de_acesso', 'contato_ignorado', 'numero_meta', 'meta_template_estado', 'meta_status_mensagem', 'meta_custo_diario') ORDER BY tablename")) {
				while (rs.next()) {
					tabelas.add(rs.getString(1));
				}
			}
			for (String tabela : tabelas) {
				try (ResultSet rs = s.executeQuery("SELECT count(*) FROM " + tabela)) {
					rs.next();
					mapa.put(tabela, rs.getLong(1));
				}
			}
		}
		return mapa;
	}

	@Test
	void caf2_9_a_v4_e_a_v5_deixam_tudo_no_cliente_1_sem_mudar_as_contagens() throws Exception {
		var banco = PostgresDeTeste.migradoNaV3();
		var dono = banco.comoDonoSemCliente();
		var comandos = new ArrayList<>(List.of(SementeDeTodasAsTabelas.doClienteAteAV10(1)));
		// uma segunda linha em algumas tabelas, e as globais
		comandos.add(SementeDeTodasAsTabelas.linha("conversa", 1, 1, 1));
		comandos.add(SementeDeTodasAsTabelas.linha("mensagem", 1, 1, 1));
		comandos.add("INSERT INTO meta (chave, valor) VALUES ('k', 'v')");
		comandos.add("INSERT INTO log_servidor (criado_em, nivel, origem, mensagem) VALUES (now(), 'INFO', 'o', 'm')");
		comandos.add("INSERT INTO painel_passe_usado (jti, usado_em) VALUES ('jti', now())");
		try (Connection c = dono.getConnection(); Statement s = c.createStatement()) {
			for (String comando : comandos) {
				s.execute(comando);
			}
		}
		var antes = contagens(dono);
		assertThat(antes.values()).as("todas as tabelas preenchidas").allMatch(n -> n > 0);
		assertThat(antes).hasSize(30);

		// a V4, a V5, a V6 (F2b), a V7 (F3a), a V8 (F3b), a V9 (F3c), a V10 (F4a), a V11 e a V12 (F4b) a V13 (VR; seu seed fica de fora), a V14 (C1) e a V15 (VE, três colunas nullable), a V16 (VP), a V17 (C2) e a V18 e a V19 (suporte, tabelas do schema equipe), a V22 (C3, formulário de ativação), a V23 (P3, colunas do painel) , a V24 (P4, usuários por cliente) e a V25 (S4, alerta da equipe) , a V26 (R3, valor médio) a V27 (J, avisos jurídicos), a V28 (auditoria só inclusão) , a V29 (cobrança, Asaas) e a V30 (T, tema do painel) e a V31 (E, convite da equipe) e a V32 (nome da clínica): a V6 e a V7 só acrescentam funções SECURITY DEFINER, a V8 tabelas novas, a V9 colunas com DEFAULT e índices, e as demais o schema equipe; rodam sobre o banco com dados
		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP)).isEqualTo(UltimaMigracao.TOTAL - 3);

		var superusuario = banco.comoSuperusuario();
		assertThat(contagens(superusuario)).isEqualTo(antes);
		try (Connection c = superusuario.getConnection(); Statement s = c.createStatement()) {
			for (String tabela : SementeDeTodasAsTabelas.tabelasAteAV10()) {
				try (ResultSet rs = s.executeQuery("SELECT count(*), count(*) FILTER (WHERE tenant_id = 1) FROM " + tabela)) {
					rs.next();
					assertThat(rs.getLong(2)).as(tabela + " no cliente 1").isEqualTo(rs.getLong(1)).isPositive();
				}
			}
			try (ResultSet rs = s.executeQuery("SELECT id, nome, situacao, parceiro_id FROM cliente")) {
				assertThat(rs.next()).isTrue();
				assertThat(rs.getLong(1)).isEqualTo(1);
				assertThat(rs.getString(2)).isEqualTo("Cliente da instalação");
				assertThat(rs.getString(3)).isEqualTo("ativo");
				assertThat(rs.getObject(4)).isNull();
				assertThat(rs.next()).isFalse();
			}
		}
		// a aplicação, no cliente 1, lê o mesmo; sem cliente, nada
		assertThat(contagens(banco.comoApp())).isEqualTo(antes);
		var semCliente = contagens(banco.comoAppSemCliente());
		SementeDeTodasAsTabelas.tabelasAteAV10().forEach(t -> assertThat(semCliente.get(t)).as(t).isZero());
		// o próximo id de cliente é o 2
		try (Connection c = superusuario.getConnection(); Statement s = c.createStatement();
				ResultSet rs = s.executeQuery("INSERT INTO cliente (nome) VALUES ('novo') RETURNING id")) {
			rs.next();
			assertThat(rs.getLong(1)).isEqualTo(2);
		}
	}

	@Test
	void caf2_9_a_v4_nao_roda_sem_o_cliente_1_e_as_fks_antigas_foram_trocadas_pelas_compostas() throws Exception {
		var banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement();
				// nenhuma chave estrangeira simples sobrou entre tabelas de negócio; as 52 compostas estão lá (a V35 traz a do contato ignorado, a V37, as três da memória do contato e a V44, as quinze da agenda)
				ResultSet rs = s.executeQuery("SELECT count(*) FILTER (WHERE cardinality(conkey) = 1), count(*) FILTER (WHERE cardinality(conkey) = 2) "
						+ "FROM pg_constraint WHERE contype = 'f' AND connamespace = 'public'::regnamespace AND confrelid <> 'public.cliente'::regclass AND confrelid <> 'public.parceiro'::regclass")) {
			rs.next();
			assertThat(rs.getLong(1)).as("FKs simples entre tabelas de negócio").isZero();
			assertThat(rs.getLong(2)).as("FKs compostas").isEqualTo(67);
		}
	}
}
