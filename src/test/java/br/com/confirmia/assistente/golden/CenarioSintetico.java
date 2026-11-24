package br.com.confirmia.assistente.golden;

import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Spec 22c: o cenário fixo do golden. Tudo sintético (JIDs 5500000000001..., nomes inventados), ids explícitos e datas
 * em cima do {@code RelogioDeTeste.INICIO} (2026-10-12T10:00), para o corpo de cada resposta ser o mesmo em toda
 * execução. Serve aos dois perfis (o PESSOAL ignora as tabelas do ATENDIMENTO).
 */
final class CenarioSintetico {

	static final String DONO = "5500000000001@s.whatsapp.net";
	static final String CLIENTE = "5500000000002@s.whatsapp.net";
	static final String GRUPO = "5500000000003-1600000000@g.us";

	private CenarioSintetico() {
	}

	static void semear(JdbcClient jdbc, String prefixoDaInstancia) {
		String t0 = "2026-10-12T09:00:00";
		String t1 = "2026-10-12T09:30:00";
		String t2 = "2026-10-12T09:45:00";
		sql(jdbc, "INSERT INTO numero (id, instancia, apelido, telefone, bot_lid, status, status_em, principal, ativo, criado_em) VALUES "
				+ "(1, '" + prefixoDaInstancia + "-1', 'Principal', '5500000000001', 'lid-sintetico-1', 'conectado', '" + t1 + "', 1, 1, '" + t0 + "'), "
				+ "(2, '" + prefixoDaInstancia + "-2', 'Secundário', '5500000000009', NULL, 'desconectado', '" + t1 + "', 0, 1, '" + t0 + "')");
		sql(jdbc, "INSERT INTO agente (id, nome, system_prompt, modelo, ferramentas_json, ativo, criado_em, atualizado_em) VALUES "
				+ "(1, 'Agente Sintético', 'Você é um agente de teste.', 'modelo-sintetico', '[]', 1, '" + t0 + "', '" + t1 + "'), "
				+ "(2, 'Agente Inativo', 'Outro prompt de teste.', 'modelo-sintetico', '[]', 0, '" + t0 + "', '" + t0 + "')");
		sql(jdbc, "INSERT INTO servico (id, nome, webhook_url, headers_json, ativo, criado_em, permite_rede_interna) VALUES "
				+ "(1, 'Serviço Sintético', 'http://127.0.0.1:1/hook', '{\"X-Teste\":\"valor-sintetico\"}', 1, '" + t0 + "', 0)");
		sql(jdbc, "INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, "
				+ "responder_sempre, criada_em, ultima_mensagem_em, limite_diario_usd, resumo, resumo_atualizado_em, resumo_versao) VALUES "
				+ "(1, 1, '" + CLIENTE + "', 'Cliente Um', 'individual', 'AGENTE', 1, NULL, 1, 0, '" + t0 + "', '" + t2 + "', 2.5, "
				+ "'Resumo sintético da conversa.', '" + t1 + "', 1), "
				+ "(2, 1, '" + GRUPO + "', 'Grupo Sintético', 'grupo', NULL, NULL, NULL, 0, 0, '" + t0 + "', '" + t1 + "', NULL, NULL, NULL, 0), "
				+ "(3, 2, '5500000000004@s.whatsapp.net', NULL, 'individual', 'MODULO', NULL, 'central', 1, 1, '" + t0 + "', NULL, NULL, NULL, NULL, 0)");
		sql(jdbc, "INSERT INTO mensagem (id, conversa_id, jid, papel, autor_jid, autor_nome, conteudo, criado_em, wa_msg_id) VALUES "
				+ "(1, 1, '" + CLIENTE + "', 'user', '" + CLIENTE + "', 'Cliente Um', 'Olá, preciso de ajuda.', '" + t0 + "', 'WA-SINT-0001'), "
				+ "(2, 1, '" + CLIENTE + "', 'assistant', NULL, NULL, 'Claro, como posso ajudar?', '" + t1 + "', 'WA-SINT-0002'), "
				+ "(3, 1, '" + CLIENTE + "', 'user', '" + CLIENTE + "', 'Cliente Um', 'Quero saber o horário.', '" + t2 + "', 'WA-SINT-0003'), "
				+ "(4, 2, '" + GRUPO + "', 'user', '" + CLIENTE + "', 'Cliente Um', 'Mensagem no grupo.', '" + t1 + "', 'WA-SINT-0004')");
		sql(jdbc, "INSERT INTO fato (id, conversa_id, jid, texto, origem, criado_em) VALUES "
				+ "(1, 1, '" + CLIENTE + "', 'Prefere atendimento pela manhã.', 'manual', '" + t1 + "'), "
				+ "(2, 1, '" + CLIENTE + "', 'Mora em cidade sintética.', 'auto', '" + t2 + "')");
		sql(jdbc, "INSERT INTO perfil (conversa_id, jid, conteudo_md, atualizado_em) VALUES (1, '" + CLIENTE + "', '# Perfil sintético', '" + t1 + "')");
		sql(jdbc, "INSERT INTO lembrete (id, conversa_id, jid, texto, disparar_em, disparado_em, cancelado) VALUES "
				+ "(1, 1, '" + CLIENTE + "', 'Ligar de volta', '2026-10-13T09:00:00', NULL, 0)");
		sql(jdbc, "INSERT INTO uso (id, jid, agente_id, modelo, tipo, tokens_entrada, tokens_cache_lido, tokens_cache_gravado, "
				+ "tokens_saida, buscas_web, custo_usd, criado_em, conversa_id) VALUES "
				+ "(1, '" + CLIENTE + "', 1, 'modelo-sintetico', 'resposta', 1000, 200, 100, 300, 0, 0.0125, '" + t1 + "', 1), "
				+ "(2, '" + CLIENTE + "', 1, 'modelo-sintetico', 'extracao', 500, 0, 0, 80, 1, 0.004, '" + t2 + "', 1), "
				+ "(3, '" + CLIENTE + "', 1, 'modelo-sintetico', 'atendimento_resposta', 700, 0, 0, 150, 0, 0.0075, '" + t2 + "', 1)");
		sql(jdbc, "INSERT INTO admin (jid, criado_em) VALUES ('" + DONO + "', '" + t0 + "'), ('5500000000005@s.whatsapp.net', '" + t1 + "')");
		sql(jdbc, "INSERT INTO log_servidor (id, criado_em, nivel, origem, mensagem, traceback) VALUES "
				+ "(1, '" + t0 + "', 'INFO', 'br.sintetico.Um', 'Subiu o serviço sintético.', NULL), "
				+ "(2, '" + t1 + "', 'WARNING', 'br.sintetico.Dois', 'Aviso sintético.', NULL), "
				+ "(3, '" + t2 + "', 'ERROR', 'br.sintetico.Um', 'Erro sintético.', 'trace sintético linha 1\ntrace sintético linha 2')");
		sql(jdbc, "INSERT INTO painel_usuario (id, login, nome, senha_hash, ativo, versao_sessao, trocar_senha, criado_em, atualizado_em, ultimo_login_em) VALUES "
				+ "(1, 'ana', 'Ana Sintética', 'x', 1, 1, 0, '" + t0 + "', '" + t1 + "', '" + t2 + "'), "
				+ "(2, 'beto', 'Beto Sintético', 'x', 0, 3, 1, '" + t0 + "', '" + t0 + "', NULL)");
		sql(jdbc, "INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (1, 'logs', 'ver'), (1, 'agentes', 'editar'), (2, 'conversas', 'ver')");
		sql(jdbc, "INSERT INTO painel_auditoria (id, usuario_id, login, metodo, rota, alvo, status, criado_em) VALUES "
				+ "(1, 1, 'ana', 'GET', '/api/logs', NULL, 200, '" + t1 + "'), "
				+ "(2, 1, 'ana', 'PUT', '/api/agentes/{id}', '1', 200, '" + t2 + "')");
		sql(jdbc, "INSERT INTO assistente_tecnica_mensagem (id, fio_id, usuario_id, login, papel, texto, fontes_json, tokens_entrada, tokens_saida, modelo, criado_em) VALUES "
				+ "(1, 'fio-sintetico-1', NULL, 'master', 'user', 'Pergunta sintética?', NULL, 0, 0, NULL, '" + t1 + "'), "
				+ "(2, 'fio-sintetico-1', NULL, 'master', 'assistant', 'Resposta sintética.', '[\"guia.md\"]', 120, 40, 'modelo-sintetico', '" + t2 + "'), "
				+ "(3, 'fio-sintetico-2', 1, 'ana', 'user', 'Pergunta da Ana?', NULL, 0, 0, NULL, '" + t2 + "')");
		// ATENDIMENTO
		sql(jdbc, "INSERT INTO atendimento_config (numero_id, modo, agente_id, limite_diario_usd, horario_json, atualizado_em) VALUES "
				+ "(1, 'ia_primeiro', 1, 1.5, '{}', '" + t1 + "')");
		sql(jdbc, "INSERT INTO atendimento_conversa (conversa_id, estado, ultimo_cliente_em, ultima_ia_em, aguardando_humano_desde, "
				+ "alertas_enviados, motivo_transferencia, atualizado_em) VALUES "
				+ "(1, 'humano', '" + t2 + "', '" + t1 + "', '" + t2 + "', 1, 'pediu atendente', '" + t2 + "')");
		sql(jdbc, "INSERT INTO atendimento_pedido (id, pedido_id, conversa_id, modo, ultima_msg_cliente_id, iniciado_em, concluido_em, "
				+ "duracao_ms, http_status, acao, mensagens_json, motivo, mensagem_cliente, enviadas, avaliacao, avaliacao_nota) VALUES "
				+ "(1, 'ped-sintetico-0001', 1, 'sombra', 3, '" + t2 + "', '" + t2 + "', 850, 200, 'responder', '[\"Das 9h às 18h.\"]', "
				+ "'pergunta de horário', 'Quero saber o horário.', 0, 'boa', 'ótima')");
		sql(jdbc, "INSERT INTO atendimento_evento (id, conversa_id, tipo, de, para, origem, dados_json, criado_em) VALUES "
				+ "(1, 1, 'estado', 'ia', 'humano', 'ia', '{}', '" + t2 + "')");
		sql(jdbc, "INSERT INTO atendimento_comando (id, numero_id, wa_msg_id, jid, remetente, origem, tipo, id_pedido, desfecho, criado_em) VALUES "
				+ "(1, 1, 'WA-SINT-CMD-1', '" + CLIENTE + "', '" + CLIENTE + "', 'autorizado', 'texto', NULL, 'aceito', '" + t1 + "')");
		sql(jdbc, "INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (1, '5500000000006@s.whatsapp.net', 'spam sintético', '" + t1 + "')");
		sql(jdbc, "INSERT INTO atendimento_envio_lote (id, chave, numero_id, nome, texto, intervalo_min_s, intervalo_max_s, janela_inicio, janela_fim, "
				+ "estado, proximo_envio_em, usuario_id, login, aceite_em, criado_em, atualizado_em) VALUES "
				+ "(1, 'lote-sintetico-0001', 1, 'Lote sintético', 'Olá, mensagem sintética.', 30, 60, '09:00', '18:00', 'pausado', NULL, 1, 'ana', "
				+ "'" + t1 + "', '" + t1 + "', '" + t2 + "')");
		sql(jdbc, "INSERT INTO atendimento_envio_item (id, lote_id, ordem, telefone, jid, estado, tentativas, atualizado_em) VALUES "
				+ "(1, 1, 1, '5500000000007', '5500000000007@s.whatsapp.net', 'pendente', 0, '" + t1 + "'), "
				+ "(2, 1, 2, '5500000000008', NULL, 'pendente', 0, '" + t1 + "')");
	}

	private static void sql(JdbcClient jdbc, String comando) {
		jdbc.sql(comando).update();
	}
}
