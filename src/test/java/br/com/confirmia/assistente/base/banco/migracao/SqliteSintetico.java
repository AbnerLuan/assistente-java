package br.com.confirmia.assistente.base.banco.migracao;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Um SQLite v17 montado no teste (arquivo temporário) com casos de borda e só dado sintético: datas nas quatro formas e nula, 0/1, JSON,
 * unicode, ids com buracos, o ciclo mensagem/pedido, a {@code meta} com chaves do v1 e o {@code historico_migrado}. Nunca dado real.
 */
final class SqliteSintetico implements AutoCloseable {

	/** Um texto que nenhuma mensagem de erro nem a conferência pode conter. */
	static final String CONTEUDO_SECRETO = "CONTEUDO-SINTETICO-QUE-NAO-PODE-VAZAR";

	private final Path arquivo;
	private final Connection conexao;

	private SqliteSintetico(Path arquivo, Connection conexao) {
		this.arquivo = arquivo;
		this.conexao = conexao;
	}

	/** Só o schema v17 (e a versão 17 em schema_migracao), sem linhas. */
	static SqliteSintetico vazio() throws Exception {
		Path arquivo = Files.createTempFile("migracao-sintetica-", ".db");
		Connection conexao = DriverManager.getConnection("jdbc:sqlite:" + arquivo);
		try (Statement s = conexao.createStatement()) {
			s.executeUpdate(Files.readString(Path.of("src/test/resources/migracao/schema.sql")));
			s.executeUpdate("INSERT INTO schema_migracao (versao, nome, aplicada_em) VALUES (17, 'sintetica', '2026-01-01T00:00:00')");
			// A tabela que o Python v1 deixou e que a migração pula
			s.executeUpdate("CREATE TABLE historico_migrado (remetente TEXT PRIMARY KEY, mensagens TEXT NOT NULL, novas INTEGER NOT NULL DEFAULT 0)");
		}
		return new SqliteSintetico(arquivo, conexao);
	}

	/** O banco com os casos de borda de todas as tabelas. */
	static SqliteSintetico comCasosDeBorda() throws Exception {
		var banco = vazio();
		// numero: ids 1 e 5 (buraco), as quatro formas de data e a nula; um só principal
		banco.sql(
				"INSERT INTO numero (id, instancia, apelido, status_em, principal, criado_em) VALUES (1, 'inst-1', 'Principal', NULL, 1, '2026-11-24T10:00:00')");
		banco.sql("INSERT INTO numero (id, instancia, apelido, status_em, principal, ativo, criado_em, destino_padrao_tipo, destino_padrao_id) "
				+ "VALUES (5, 'inst-5', 'Outro número', '2026-11-24T10:00:00.123456', 0, 0, '2026-11-24T10:00:00+00:00', 'AGENTE', 9999)");
		banco.sql("INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (8, 'inst-8', 'Com espaço', '2026-11-24 10:00:00')");
		banco.sql("INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (9, 'inst-9', 'Fração curta e Z', '2026-11-24T10:00:00.5Z')");
		banco.sql("DELETE FROM numero WHERE id = 9");
		// conversa: ids 3 e 10, o AUTOINCREMENT já foi até 11 (id 11 apagado): o próximo tem de ser 12
		banco.sql(
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, autorizada, responder_sempre, criada_em, ultima_mensagem_em, limite_diario_usd, "
						+ "resumo, resumo_versao) VALUES (3, 1, '5500000000001@s.whatsapp.net', 'Olá, ação 😀 日本語', 'individual', 1, 0, '2026-11-24T09:00:00', "
						+ "'2026-11-24T09:30:00', 1.5, 'resumo', 2)");
		banco.sql("INSERT INTO conversa (id, numero_id, jid, tipo_jid, destino_tipo, destino_id, criada_em, limite_diario_usd) "
				+ "VALUES (10, 5, '5500000000002@s.whatsapp.net', 'grupo', 'AGENTE', 4, '2026-11-24T09:00:00', 0)");
		banco.sql("INSERT INTO conversa (id, numero_id, jid, tipo_jid, destino_tipo, destino_modulo, criada_em, contexto_desde_id, janela_desde_id) "
				+ "VALUES (11, 1, '5500000000003@s.whatsapp.net', 'individual', 'MODULO', 'central', '2026-11-24T09:00:00', 0, 0)");
		banco.sql("DELETE FROM conversa WHERE id = 11");
		// o ciclo: a mensagem aponta para o pedido e o pedido para a mensagem
		banco.sql("INSERT INTO mensagem (id, conversa_id, jid, papel, conteudo, criado_em, wa_msg_id) VALUES (7, 3, '5500000000001@s.whatsapp.net', 'user', "
				+ "'Olá! ação 😀 日本語 [{\"type\": \"text\"}] ''aspas'' \" \\ barra', '2026-11-24T09:01:00', 'wa-1')");
		banco.sql(
				"INSERT INTO mensagem (id, conversa_id, jid, papel, conteudo, criado_em) VALUES (20, 3, '5500000000001@s.whatsapp.net', 'assistant', 'resposta', NULL)");
		banco.sql("INSERT INTO atendimento_pedido (id, pedido_id, conversa_id, modo, ultima_msg_cliente_id, novas_a_partir_de_id, iniciado_em, concluido_em, "
				+ "duracao_ms, mensagens_json, enviadas, respondida_em) VALUES (2, 'ped-1', 3, 'real', 7, 7, '2026-11-24T09:02:00', '2026-11-24T09:02:03', 3000, "
				+ "'[{\"texto\": \"oi\", \"n\": 1.50}]', 1, '2026-11-24T12:00:00-03:00')");
		banco.sql("UPDATE mensagem SET pedido_id = 2 WHERE id = 20");
		banco.sql(
				"INSERT INTO fato (id, conversa_id, jid, texto, origem, criado_em) VALUES (4, 3, '5500000000001@s.whatsapp.net', 'gosta de café', 'manual', '2026-11-24T09:03:00')");
		banco.sql(
				"INSERT INTO perfil (conversa_id, jid, conteudo_md, atualizado_em) VALUES (3, '5500000000001@s.whatsapp.net', '# perfil', '2026-11-24T09:04:00')");
		banco.sql(
				"INSERT INTO lembrete (id, conversa_id, jid, texto, disparar_em, disparado_em, cancelado) VALUES (6, 3, '5500000000001@s.whatsapp.net', 'lembrar', "
						+ "'2026-12-01T09:00:00', NULL, 1)");
		// JSON: ordem de chaves, número com zero à direita, unicode, vazio
		banco.sql(
				"INSERT INTO agente (id, nome, system_prompt, modelo, ferramentas_json, ativo, criado_em, atualizado_em) VALUES (2, 'agente', 'prompt', 'modelo', "
						+ "'[\"b\", \"a\", \"ação\"]', 1, '2026-11-24T08:00:00', '2026-11-24T08:00:00')");
		banco.sql("INSERT INTO servico (id, nome, webhook_url, headers_json, criado_em, permite_rede_interna) VALUES (1, 'srv', 'http://exemplo.invalido/', "
				+ "'{\"b\": 1.50, \"a\": [1, 2, {\"c\": null}], \"u\": \"\\u00e7\"}', '2026-11-24T08:00:00', 1)");
		banco.sql("INSERT INTO atendimento_config (numero_id, modo, agente_id, limite_diario_usd, atualizado_em, horario_json) VALUES (5, 'sombra', 2, 2.25, "
				+ "'2026-11-24T08:00:00', '{\"seg\": [[\"08:00\", \"18:00\"]]}')");
		banco.sql("INSERT INTO atendimento_conversa (conversa_id, ultimo_cliente_em, responder_em, atualizado_em) VALUES (10, '2026-11-24T09:00:00', "
				+ "'2026-11-24T09:00:08', '2026-11-24T09:00:08')");
		banco.sql(
				"INSERT INTO atendimento_evento (id, conversa_id, tipo, origem, dados_json, criado_em) VALUES (1, 10, 'transferencia', 'ia', '{}', '2026-11-24T09:05:00')");
		banco.sql(
				"INSERT INTO atendimento_comando (id, numero_id, wa_msg_id, jid, remetente, origem, tipo, id_pedido, criado_em) VALUES (1, 5, 'wa-c', 'j', 'r', 'autorizado', "
						+ "'texto', 'cmd-1', '2026-11-24T09:06:00')");
		banco.sql(
				"INSERT INTO atendimento_envio_lote (id, chave, numero_id, texto, intervalo_min_s, intervalo_max_s, janela_inicio, janela_fim, estado, login, aceite_em, "
						+ "criado_em, atualizado_em) VALUES (3, 'lote-1', 5, 'texto do lote', 30, 60, '08:00', '18:00', 'pausado', 'admin', '2026-11-24T09:07:00', "
						+ "'2026-11-24T09:07:00', '2026-11-24T09:07:00')");
		banco.sql(
				"INSERT INTO atendimento_envio_item (id, lote_id, ordem, telefone, mensagem_id, atualizado_em) VALUES (1, 3, 1, '5500000000009', 7, '2026-11-24T09:08:00')");
		banco.sql(
				"INSERT INTO atendimento_envio_painel (chave, conversa_id, numero_id, texto_sha256, login, estado, mensagem_id, criado_em) VALUES ('k1', 10, 5, 'abc', "
						+ "'admin', 'enviado', 20, '2026-11-24T09:09:00')");
		banco.sql("INSERT INTO bloqueio_contato (numero_id, jid, criado_em) VALUES (1, '5500000000004@s.whatsapp.net', '2026-11-24T09:10:00')");
		banco.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (1, 'wa-e', 3, '2026-11-24T09:11:00')");
		banco.sql("INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em) VALUES (1, 'wa-w', '2026-11-24T09:12:00')");
		// sem FK de propósito: custo de uma conversa e de um agente que já não existem; auditoria de usuário que saiu
		banco.sql(
				"INSERT INTO uso (id, jid, agente_id, modelo, tipo, tokens_entrada, custo_usd, criado_em, conversa_id) VALUES (1, 'j', 777, 'm', 'resposta', 10, 0, "
						+ "'2026-11-24T09:13:00', 888)");
		banco.sql("INSERT INTO uso (id, jid, modelo, tipo, custo_usd, criado_em) VALUES (2, 'j', 'm', 'resumo', 0.0123456789, '2026-11-24T09:14:00')");
		banco.sql(
				"INSERT INTO painel_usuario (id, login, nome, senha_hash, ativo, trocar_senha, criado_em, atualizado_em, ultimo_login_em) VALUES (1, 'admin', 'Admin', "
						+ "'hash-sintetico', 1, 0, '2026-11-24T08:00:00', '2026-11-24T08:00:00', '2026-11-24T08:30:00')");
		banco.sql("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (1, 'conversas', 'editar')");
		banco.sql("INSERT INTO painel_passe_usado (jti, usado_em) VALUES ('jti-1', '2026-11-24T08:31:00')");
		banco.sql(
				"INSERT INTO painel_auditoria (id, usuario_id, login, metodo, rota, alvo, status, criado_em) VALUES (1, 4242, 'saiu', 'POST', '/api/x', '{\"id\": 5}', 200, "
						+ "'2026-11-24T08:32:00')");
		banco.sql(
				"INSERT INTO painel_auditoria (id, usuario_id, login, metodo, rota, alvo, status, criado_em) VALUES (2, 1, 'admin', 'GET', '/api/y', NULL, 200, "
						+ "'2026-11-24T08:33:00')");
		banco.sql(
				"INSERT INTO assistente_tecnica_mensagem (id, fio_id, login, papel, texto, fontes_json, criado_em) VALUES (1, 'fio', 'admin', 'user', 'pergunta', "
						+ "'[\"a.md\"]', '2026-11-24T08:34:00')");
		banco.sql(
				"INSERT INTO log_servidor (id, criado_em, nivel, origem, mensagem, traceback) VALUES (1, '2026-11-24T08:35:00', 'ERROR', 'origem', 'mensagem', NULL)");
		banco.sql("INSERT INTO admin (jid, criado_em) VALUES ('5500000000001@s.whatsapp.net', '2026-11-24T08:00:00')");
		banco.sql("INSERT INTO central_lembrete (pendencia_id, lembrar_em, conversa_id, reservado_em, enviado_em) VALUES (12, '2026-12-01T09:00:00-03:00', 3, "
				+ "'2026-11-24T08:00:00', NULL)");
		banco.sql(
				"INSERT INTO central_revisao (competencia, gerada_em, conversa_id, reservado_em) VALUES ('2026-10', '2026-11-01T03:00:00+00:00', 3, '2026-11-24T08:00:00')");
		// meta: uma chave normal e as do v1, que não vão; e o histórico do v1, que também não
		banco.sql("INSERT INTO meta (chave, valor) VALUES ('chave_normal', 'valor-normal')");
		banco.sql("INSERT INTO meta (chave, valor) VALUES ('migracao_v1', '2026-09-01T10:00:00')");
		banco.sql("INSERT INTO meta (chave, valor) VALUES ('migracao_v1_ultimo_id', '5')");
		banco.sql("INSERT INTO historico_migrado (remetente, mensagens, novas) VALUES ('5500000000001', '[{\"role\": \"user\"}]', 0)");
		return banco;
	}

	Path arquivo() {
		return arquivo;
	}

	/** Roda um comando no SQLite (sem FK ligada: o SQLite deixa gravar valor fora do tipo e órfão). */
	void sql(String comando, Object... parametros) throws SQLException {
		try (PreparedStatement ps = conexao.prepareStatement(comando)) {
			for (int i = 0; i < parametros.length; i++) {
				ps.setObject(i + 1, parametros[i]);
			}
			ps.executeUpdate();
		}
	}

	long contar(String tabela) throws SQLException {
		try (Statement s = conexao.createStatement(); var rs = s.executeQuery("SELECT count(*) FROM " + tabela)) {
			rs.next();
			return rs.getLong(1);
		}
	}

	@Override
	public void close() throws SQLException, IOException {
		conexao.close();
		Files.deleteIfExists(arquivo);
	}
}
