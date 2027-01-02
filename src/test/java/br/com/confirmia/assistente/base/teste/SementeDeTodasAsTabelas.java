package br.com.confirmia.assistente.base.teste;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Uma linha sintética em cada uma das 27 tabelas de negócio, para os testes de isolamento e de migração (spec F2a). O SQL não escreve
 * {@code tenant_id}: vale o DEFAULT da coluna (V4) ou, no schema da V3, a ausência dela. {@code n} é o "dono" da linha (a base dos ids e o sufixo
 * dos textos únicos), {@code p} o dono dos pais a que ela aponta (as chaves estrangeiras), {@code v} desloca os ids explícitos e os textos únicos
 * (a linha da semente é a 0). Nenhum dado real: tudo sintético.
 */
public final class SementeDeTodasAsTabelas {

	private record Modelo(String tabela, Function<Argumentos, String> sql, boolean temFkDeNegocio) {
	}

	private record Argumentos(long n, long p, int v) {

		long id() {
			return n * 100 + 1 + v * 10L;
		}

		long pai() {
			return p * 100 + 1;
		}

		String sufixo() {
			return n + "-" + v;
		}
	}

	private static final Map<String, Modelo> MODELOS = new LinkedHashMap<>();

	private static void modelo(String tabela, boolean temFk, Function<Argumentos, String> sql) {
		MODELOS.put(tabela, new Modelo(tabela, sql, temFk));
	}

	static {
		modelo("admin", false, a -> "INSERT INTO admin (jid, criado_em) VALUES ('admin-" + a.sufixo() + "', now())");
		modelo("agente", false, a -> "INSERT INTO agente (id, nome, system_prompt, modelo, criado_em, atualizado_em) VALUES (" + a.id() + ", 'ag-" + a.sufixo()
				+ "', 'p', 'm', now(), now())");
		modelo("numero", false, a -> "INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (" + a.id() + ", 'inst-" + a.sufixo() + "', 'n', now())");
		modelo("conversa", true, a -> "INSERT INTO conversa (id, numero_id, jid, tipo_jid, criada_em) VALUES (" + a.id() + ", " + a.pai() + ", 'j-" + a.sufixo()
				+ "', 'individual', now())");
		modelo("atendimento_pedido", true, a -> "INSERT INTO atendimento_pedido (id, pedido_id, conversa_id, modo, iniciado_em, concluido_em) VALUES (" + a.id()
				+ ", 'ped-" + a.sufixo() + "', " + a.pai() + ", 'real', now(), now())");
		modelo("mensagem", true,
				a -> "INSERT INTO mensagem (id, conversa_id, jid, papel, conteudo) VALUES (" + a.id() + ", " + a.pai() + ", 'j', 'user', 'c')");
		modelo("fato", true,
				a -> "INSERT INTO fato (conversa_id, jid, texto, origem, criado_em) VALUES (" + a.pai() + ", 'j', 't-" + a.sufixo() + "', 'auto', now())");
		modelo("perfil", true, a -> "INSERT INTO perfil (conversa_id, jid, conteudo_md, atualizado_em) VALUES (" + a.pai() + ", 'j', 'm', now())");
		modelo("lembrete", true,
				a -> "INSERT INTO lembrete (conversa_id, jid, texto, disparar_em) VALUES (" + a.pai() + ", 'j', 't-" + a.sufixo() + "', now())");
		modelo("servico", false, a -> "INSERT INTO servico (nome, webhook_url, criado_em) VALUES ('sv-" + a.sufixo() + "', 'http://x', now())");
		modelo("uso", false, a -> "INSERT INTO uso (jid, modelo, tipo, custo_usd, criado_em) VALUES ('j-" + a.sufixo() + "', 'm', 'resposta', 0.5, now())");
		modelo("mensagem_enviada", true,
				a -> "INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (" + a.pai() + ", 'w-" + a.sufixo() + "', now())");
		modelo("webhook_evento", true,
				a -> "INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em) VALUES (" + a.pai() + ", 'w-" + a.sufixo() + "', now())");
		modelo("bloqueio_contato", true,
				a -> "INSERT INTO bloqueio_contato (numero_id, jid, criado_em) VALUES (" + a.pai() + ", 'j-" + a.sufixo() + "', now())");
		modelo("central_lembrete", false,
				a -> "INSERT INTO central_lembrete (pendencia_id, lembrar_em, reservado_em) VALUES (" + a.id() + ", '2026-11-25T10:00:00+00:00', now())");
		modelo("central_revisao", false,
				a -> "INSERT INTO central_revisao (competencia, gerada_em, reservado_em) VALUES ('c-" + a.sufixo() + "', '2026-11-25T10:00:00Z', now())");
		modelo("painel_usuario", false,
				a -> "INSERT INTO painel_usuario (id, login, nome, senha_hash, criado_em, atualizado_em) VALUES (" + a.id() + ", 'login-"
						+ a.sufixo() + "', 'n', 'h', now(), now())");
		modelo("painel_permissao", true, a -> "INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + a.pai() + ", 'logs', 'ver')");
		// V17 (C2, cadastro por e-mail): a identidade de e-mail verificada do usuário; (tipo, valor) é único no banco todo, então o valor leva o sufixo do cliente e da linha
		modelo("identidade_do_usuario", true, a -> "INSERT INTO identidade_do_usuario (usuario_id, tipo, valor, verificado_em, criado_em) VALUES (" + a.pai()
				+ ", 'email', 'id-" + a.sufixo() + "@exemplo.test', now(), now())");
		modelo("painel_auditoria", false, a -> "INSERT INTO painel_auditoria (login, metodo, rota, status, criado_em) VALUES ('l-" + a.sufixo()
				+ "', 'GET', '/r', 200, now())");
		modelo("assistente_tecnica_mensagem", false, a -> "INSERT INTO assistente_tecnica_mensagem (fio_id, login, papel, texto, criado_em) VALUES ('f-"
				+ a.sufixo() + "', 'l', 'user', 't', now())");
		modelo("atendimento_config", true, a -> "INSERT INTO atendimento_config (numero_id, atualizado_em) VALUES (" + a.pai() + ", now())");
		modelo("atendimento_conversa", true, a -> "INSERT INTO atendimento_conversa (conversa_id, atualizado_em) VALUES (" + a.pai() + ", now())");
		modelo("atendimento_evento", true,
				a -> "INSERT INTO atendimento_evento (conversa_id, tipo, origem, criado_em) VALUES (" + a.pai() + ", 't-" + a.sufixo()
						+ "', 'o', now())");
		modelo("atendimento_comando", true,
				a -> "INSERT INTO atendimento_comando (numero_id, wa_msg_id, jid, remetente, origem, tipo, id_pedido, criado_em) VALUES ("
						+ a.pai() + ", 'w-" + a.sufixo() + "', 'j', 'r', 'corporativo', 'texto', 'cmd-" + a.sufixo() + "', now())");
		modelo("atendimento_envio_lote", true,
				a -> "INSERT INTO atendimento_envio_lote (id, chave, numero_id, texto, intervalo_min_s, intervalo_max_s, janela_inicio, "
						+ "janela_fim, estado, login, aceite_em, criado_em, atualizado_em) VALUES (" + a.id() + ", 'lote-" + a.sufixo() + "', " + a.pai()
						+ ", 't', 1, 2, '08:00', '18:00', 'pausado', 'l', now(), now(), now())");
		modelo("atendimento_envio_item", true,
				a -> "INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, atualizado_em) VALUES (" + a.pai() + ", 1, 't-"
						+ a.sufixo() + "', now())");
		modelo("atendimento_envio_painel", true,
				a -> "INSERT INTO atendimento_envio_painel (chave, conversa_id, numero_id, texto_sha256, login, estado, criado_em) "
						+ "VALUES ('painel-" + a.sufixo() + "', " + a.pai() + ", 1, 's', 'l', 'enviando', now())");
		// V13 (VR, retomada): a config é uma por número; a reserva é única por (conversa, início, tentativa), então o v desloca o início
		modelo("retomada_config", true, a -> "INSERT INTO retomada_config (numero_id, atualizado_em) VALUES (" + a.pai() + ", now())");
		modelo("retomada_envio", true,
				a -> "INSERT INTO retomada_envio (conversa_id, inicio_da_sequencia, tentativa, estado, reservada_em) VALUES (" + a.pai()
						+ ", '2026-11-25T10:00:00+00:00'::timestamptz + interval '" + a.v() + " day', 1, 'enviando', now())");
		modelo("contato_sem_retomada", true,
				a -> "INSERT INTO contato_sem_retomada (numero_id, jid, origem, criado_em) VALUES (" + a.pai() + ", 'j-" + a.sufixo() + "', 'palavra', now())");
		// V16 (VP, próximo passo): a chave única (conversa, wa_msg_id) pede o wa_msg_id por linha; o v já desloca o sufixo
		modelo("proximo_passo", true,
				a -> "INSERT INTO proximo_passo (conversa_id, numero_id, wa_msg_id, nome, procedimento, preferencia_horario, situacao, criado_em, atualizado_em) "
						+ "VALUES (" + a.pai() + ", " + a.pai() + ", 'w-" + a.sufixo() + "', 'n', 'p', 'h', 'pre_agendado', now(), now())");
		// V37 (M, memória do contato): a opção do número, o sobre/resumo da conversa e os fatos
		modelo("memoria_numero", true, a -> "INSERT INTO memoria_numero (numero_id, lembrar, atualizado_em) VALUES (" + a.pai() + ", true, now())");
		modelo("memoria_contato", true,
				a -> "INSERT INTO memoria_contato (conversa_id, sobre, atualizado_em) VALUES (" + a.pai() + ", 's-" + a.sufixo() + "', now())");
		modelo("memoria_fato", true,
				a -> "INSERT INTO memoria_fato (conversa_id, texto, origem, criado_em, atualizado_em) VALUES (" + a.pai() + ", 'f-" + a.sufixo()
						+ "', 'auto', now(), now())");
		// V43 (U5 lote 6): até onde cada usuário já leu a conversa; o usuário é o de mesmo n (a semente dá o mesmo id ao pai e ao usuário)
		modelo("conversa_leitura", true,
				a -> "INSERT INTO conversa_leitura (conversa_id, usuario_id, lida_ate_mensagem_id, lida_em) VALUES (" + a.pai() + ", " + a.pai()
						+ ", 0, now())");
		// V58 (META, lote 1): as credenciais do número na Meta (token só cifrado, sintético) e as três tabelas de estado/status/custo
		modelo("numero_meta", true,
				a -> "INSERT INTO numero_meta (numero_id, phone_number_id, waba_id, token_cifrado, criado_em, atualizado_em) VALUES (" + a.pai()
						+ ", 'pn-" + a.sufixo() + "', 'waba-" + a.sufixo() + "', 'cifrado-sintetico', now(), now())");
		modelo("meta_template_estado", true,
				a -> "INSERT INTO meta_template_estado (numero_id, template, estado, atualizado_em) VALUES (" + a.pai() + ", 't-" + a.sufixo()
						+ "', 'PENDING', now())");
		modelo("meta_status_mensagem", true,
				a -> "INSERT INTO meta_status_mensagem (numero_id, wa_msg_id, status, recebido_em) VALUES (" + a.pai() + ", 'wamid-"
						+ a.sufixo() + "', 'sent', now())");
		modelo("meta_custo_diario", true,
				a -> "INSERT INTO meta_custo_diario (numero_id, dia, categoria, quantidade) VALUES (" + a.pai() + ", current_date, 'utility', 1)");
		// V44 (AG1, agenda): o expediente vazio e o fuso padrão; o serviço, o recurso e o compromisso de mesmo n (a semente dá o mesmo id ao pai e à linha); a ocupação e o
		// envio deslocam o período e a referência pelo v (a restrição de exclusão e o único não deixam repetir)
		modelo("agenda", false, a -> "INSERT INTO agenda (id, nome, fuso, criado_em, atualizado_em) VALUES (" + a.id() + ", 'ag-" + a.sufixo()
				+ "', 'America/Sao_Paulo', now(), now())");
		modelo("agenda_numero", true, a -> "INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (" + a.pai() + ", " + a.pai() + ")");
		modelo("agenda_recurso", true,
				a -> "INSERT INTO agenda_recurso (id, agenda_id, tipo, nome) VALUES (" + a.id() + ", " + a.pai() + ", 'profissional', 'r-"
						+ a.sufixo() + "')");
		modelo("agenda_servico", true,
				a -> "INSERT INTO agenda_servico (id, agenda_id, nome, duracao_min) VALUES (" + a.id() + ", " + a.pai() + ", 's-" + a.sufixo() + "', 30)");
		modelo("agenda_servico_recurso", true,
				a -> "INSERT INTO agenda_servico_recurso (agenda_id, servico_id, recurso_id) VALUES (" + a.pai() + ", " + a.pai() + ", " + a.pai() + ")");
		modelo("agenda_compromisso", true,
				a -> "INSERT INTO agenda_compromisso (id, agenda_id, servico_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) VALUES ("
						+ a.id() + ", " + a.pai() + ", " + a.pai() + ", 'c-" + a.sufixo()
						+ "', now(), now() + interval '30 minutes', 'marcado', 'painel', now(), now())");
		modelo("agenda_ocupacao", true,
				a -> "INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo) VALUES (" + a.pai() + ", " + a.pai()
						+ ", tstzrange('2026-12-10T10:00:00Z'::timestamptz + interval '"
						+ a.v() + " hour', '2026-12-10T10:30:00Z'::timestamptz + interval '" + a.v() + " hour'))");
		modelo("agenda_bloqueio", true,
				a -> "INSERT INTO agenda_bloqueio (id, agenda_id, periodo, origem, criado_em) VALUES (" + a.id() + ", " + a.pai()
						+ ", tstzrange('2026-12-11T10:00:00Z', '2026-12-11T12:00:00Z'), 'painel', now())");
		modelo("agenda_evento", true,
				a -> "INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) VALUES (" + a.pai() + ", 'criado', 'painel', now())");
		modelo("agenda_espera", true,
				a -> "INSERT INTO agenda_espera (id, agenda_id, conversa_id, servico_id, valido_ate, situacao, criado_em) VALUES (" + a.id() + ", " + a.pai()
						+ ", "
						+ a.pai() + ", "
						+ a.pai() + ", '2026-12-31', '" + (a.v() == 0 ? "ativa" : "saiu") + "', now())");
		modelo("agenda_envio", true,
				a -> "INSERT INTO agenda_envio (numero_id, compromisso_id, tipo, referencia_inicio, reservada_em) VALUES (" + a.pai() + ", " + a.pai()
						+ ", 'confirmacao', '2026-12-10T10:00:00Z'::timestamptz + interval '" + a.v() + " day', now())");
		// V48 (AG5): o espaçamento por número (um por número) e o aviso do dia (o dia desloca pelo v)
		modelo("agenda_envio_numero", true, a -> "INSERT INTO agenda_envio_numero (numero_id) VALUES (" + a.pai() + ")");
		modelo("agenda_aviso_do_dia", true,
				a -> "INSERT INTO agenda_aviso_do_dia (numero_id, dia, tipo, enviado_em) VALUES (" + a.pai() + ", date '2026-12-10' + " + a.v()
						+ ", 'teto', now())");
		// V59 (AGD): a proposta de recado e o item dela (o compromisso e a conversa de mesmo n; o v desloca o compromisso pela chave única)
		modelo("agenda_recado", true,
				a -> "INSERT INTO agenda_recado (id, numero_id, canal_jid, tipo, criado_em, expira_em) VALUES (" + a.id() + ", " + a.pai()
						+ ", 'j-" + a.sufixo() + "', 'recado', now(), now())");
		modelo("agenda_recado_item", true,
				a -> "INSERT INTO agenda_recado_item (recado_id, compromisso_id, conversa_id, inicio) VALUES (" + a.pai() + ", " + a.pai() + ", " + a.pai()
						+ ", now())");
		// V49 (AG6): a fila de horários que abriram (o período desloca pelo v)
		modelo("agenda_vaga", true,
				a -> "INSERT INTO agenda_vaga (agenda_id, recurso_ids, periodo, motivo, criada_em) VALUES (" + a.pai()
						+ ", '{}', tstzrange('2026-12-11T10:00:00Z'::timestamptz + interval '" + a.v()
						+ " day', '2026-12-11T11:00:00Z'::timestamptz + interval '" + a.v()
						+ " day'), 'cancelado', now())");
		// V50 (AG7): o registro dos comandos do grupo (o wa_msg_id desloca pelo v) e os telefones do dono (o telefone desloca pelo v)
		modelo("agenda_comando", true,
				a -> "INSERT INTO agenda_comando (numero_id, grupo_jid, wa_msg_id, criado_em) VALUES (" + a.pai() + ", '1203630@g.us', 'cmd-" + a.v()
						+ "', now())");
		modelo("agenda_aviso_telefone", true,
				a -> "INSERT INTO agenda_aviso_telefone (agenda_id, telefone, criado_em) VALUES (" + a.pai() + ", '551199990" + (100 + a.v()) + "', now())");
		// V51 (X, lote 2): as etapas da ativação feitas pela equipe; a chave é (cliente, etapa), então o v alterna a etapa
		modelo("ativacao_etapa", false, a -> "INSERT INTO ativacao_etapa (etapa, estado, atualizado_em) VALUES ('"
				+ (a.v() % 2 == 0 ? "servicos_conferidos" : "conversa_de_ativacao") + "', 'andamento', now())");
	}

	private SementeDeTodasAsTabelas() {
	}

	/** As tabelas que a semente cobre, na ordem das dependências. */
	public static List<String> tabelas() {
		return new ArrayList<>(MODELOS.keySet());
	}

	/** A tabela tem chave estrangeira para outra tabela de negócio (a linha pode apontar para um pai de outro cliente). */
	public static boolean temFkDeNegocio(String tabela) {
		return MODELOS.get(tabela).temFkDeNegocio();
	}

	/** Todas as linhas do dono {@code n}, apontando para os próprios pais: a semente de um cliente. */
	public static String[] doCliente(long n) {
		return MODELOS.values().stream().map(m -> m.sql().apply(new Argumentos(n, n, 0))).toArray(String[]::new);
	}

	/** As tabelas da V13 (retomada, três) e da V16 (próximo passo, uma): quem semeia um banco que ainda não chegou a elas não as tem. */
	private static final java.util.Set<String> DA_V13 = java.util.Set.of("retomada_config", "retomada_envio", "contato_sem_retomada", "proximo_passo",
			"identidade_do_usuario", "memoria_numero", "memoria_contato", "memoria_fato", "conversa_leitura", "agenda", "agenda_numero", "agenda_recurso",
			"agenda_servico", "agenda_servico_recurso", "agenda_compromisso", "agenda_ocupacao", "agenda_bloqueio", "agenda_evento", "agenda_espera",
			"agenda_envio", "agenda_envio_numero", "agenda_aviso_do_dia", "agenda_vaga", "agenda_comando", "agenda_aviso_telefone", "ativacao_etapa",
			"numero_meta", "meta_template_estado", "meta_status_mensagem", "meta_custo_diario", "agenda_recado", "agenda_recado_item");

	/** As tabelas que existem até a V10 (todas menos as da V13 em diante). */
	public static List<String> tabelasAteAV10() {
		return tabelas().stream().filter(t -> !DA_V13.contains(t)).toList();
	}

	/** A semente de um banco que ainda não tem a V13 nem a V16 (as migrações de versões anteriores semeiam antes de migrar). */
	public static String[] doClienteAteAV10(long n) {
		return MODELOS.values().stream().filter(m -> !DA_V13.contains(m.tabela())).map(m -> m.sql().apply(new Argumentos(n, n, 0))).toArray(String[]::new);
	}

	/** Uma linha nova da tabela de {@code n}, com os pais de {@code p} e deslocamento {@code v}. */
	public static String linha(String tabela, long n, long p, int v) {
		return MODELOS.get(tabela).sql().apply(new Argumentos(n, p, v));
	}
}
