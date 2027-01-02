package br.com.confirmia.assistente.agenda.infra;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.Bloqueio;
import br.com.confirmia.assistente.agenda.Compromisso;
import br.com.confirmia.assistente.agenda.EventoDaAgenda;
import br.com.confirmia.assistente.agenda.Conflito;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.Recurso;
import br.com.confirmia.assistente.agenda.RitmoDoEnvio;
import br.com.confirmia.assistente.agenda.RecursoEscolhido;
import br.com.confirmia.assistente.agenda.Servico;
import br.com.confirmia.assistente.agenda.Situacao;
import br.com.confirmia.assistente.agenda.Tipo;
import br.com.confirmia.assistente.agenda.domain.CandidatosDeInicio.Ocupado;
import br.com.confirmia.assistente.agenda.domain.Intervalo;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Todo o SQL da agenda (JdbcClient). O cliente vem da conexão (RLS e DEFAULT da coluna): nenhum SQL daqui cita o cliente. Instantes entram como OffsetDateTime UTC e saem como milissegundos
 * desde a época (a borda do banco devolve data como texto no fuso da instalação, e aqui o fuso não pode importar).
 */
@Component
@NoPerfilAtendimento
public class RepositorioDaAgenda {

	private static final String COLUNAS_AGENDA = "id, nome, fuso, expediente_json::text AS expediente, ativa, modo_ia, antecedencia_min, horizonte_dias, passo_min, ofertas, "
			+ "max_futuros_por_contato, ia_altera_ate_horas, distribuicao, sugerir_apos_faltas, pendente_validade_min, confirmacao_ativa, confirmacao_hora, lembrete_min_antes, "
			+ "lista_de_espera, texto_confirmacao, texto_lembrete, aviso_sem_confirmacao_hora";
	private static final String COLUNAS_COMPROMISSO = "id, agenda_id, servico_id, titulo, conversa_id, contato_nome, contato_telefone, " + ms("inicio")
			+ " AS ini, " + ms("fim")
			+ " AS fim, situacao, origem, encaixe, observacao, " + ms("pendente_ate") + " AS pendente_ate, wa_msg_id, criado_por";

	private final JdbcClient jdbc;

	public RepositorioDaAgenda(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	private static String ms(String coluna) {
		return String.format("(extract(epoch from %s) * 1000)::bigint", coluna);
	}

	public static OffsetDateTime ts(Instant instante) {
		return OffsetDateTime.ofInstant(instante, ZoneOffset.UTC);
	}

	private static @Nullable Instant instante(ResultSet rs, String coluna) throws SQLException {
		long valor = rs.getLong(coluna);
		return rs.wasNull() ? null : Instant.ofEpochMilli(valor);
	}

	private static @Nullable Long longo(ResultSet rs, String coluna) throws SQLException {
		long valor = rs.getLong(coluna);
		return rs.wasNull() ? null : valor;
	}

	private static @Nullable Integer inteiro(ResultSet rs, String coluna) throws SQLException {
		int valor = rs.getInt(coluna);
		return rs.wasNull() ? null : valor;
	}

	private static String marcas(int n) {
		return String.join(",", java.util.Collections.nCopies(n, "?"));
	}

	// --- agenda ---

	private static Agenda agenda(ResultSet rs) throws SQLException {
		return new Agenda(rs.getLong("id"), rs.getString("nome"), rs.getString("fuso"), rs.getString("expediente"), rs.getBoolean("ativa"),
				rs.getString("modo_ia"),
				rs.getInt("antecedencia_min"), rs.getInt("horizonte_dias"), rs.getInt("passo_min"), rs.getInt("ofertas"), rs.getInt("max_futuros_por_contato"),
				rs.getInt("ia_altera_ate_horas"), rs.getString("distribuicao"), inteiro(rs, "sugerir_apos_faltas"), rs.getInt("pendente_validade_min"),
				rs.getBoolean("confirmacao_ativa"), rs.getString("confirmacao_hora"), inteiro(rs, "lembrete_min_antes"), rs.getBoolean("lista_de_espera"),
				rs.getString("texto_confirmacao"), rs.getString("texto_lembrete"), rs.getString("aviso_sem_confirmacao_hora"));
	}

	public Optional<Agenda> agenda(long id) {
		return jdbc.sql("SELECT " + COLUNAS_AGENDA + " FROM agenda WHERE id = ?").param(id).query((rs, i) -> agenda(rs)).optional();
	}

	public List<Agenda> agendas() {
		return jdbc.sql("SELECT " + COLUNAS_AGENDA + " FROM agenda ORDER BY id").query((rs, i) -> agenda(rs)).list();
	}

	public long inserirAgenda(Agenda a, boolean criadaPeloPadrao, Instant agora) {
		return jdbc.sql(
				"INSERT INTO agenda (nome, fuso, expediente_json, ativa, modo_ia, antecedencia_min, horizonte_dias, passo_min, ofertas, max_futuros_por_contato, "
						+ "ia_altera_ate_horas, distribuicao, sugerir_apos_faltas, pendente_validade_min, confirmacao_ativa, confirmacao_hora, lembrete_min_antes, lista_de_espera, "
						+ "texto_confirmacao, texto_lembrete, aviso_sem_confirmacao_hora, criada_pelo_padrao, criado_em, atualizado_em) VALUES (?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
						+ "RETURNING id")
				.params(Arrays.asList(a.nome(), a.fuso(), a.expedienteJson(), a.ativa(), a.modoIa(), a.antecedenciaMin(), a.horizonteDias(), a.passoMin(),
						a.ofertas(), a.maxFuturosPorContato(), a.iaAlteraAteHoras(), a.distribuicao(), a.sugerirAposFaltas(), a.pendenteValidadeMin(),
						a.confirmacaoAtiva(),
						a.confirmacaoHora(), a.lembreteMinAntes(), a.listaDeEspera(), a.textoConfirmacao(), a.textoLembrete(),
						a.avisoSemConfirmacaoHora(), criadaPeloPadrao, ts(agora),
						ts(agora)))
				.query(Long.class).single();
	}

	/** Cria a agenda padrão se o cliente ainda não tem a criada pelo padrão (o índice único parcial é a idempotência); devolve o id ou vazio se já existia. */
	public Optional<Long> inserirAgendaPadraoSeFaltar(Agenda a, Instant agora) {
		return jdbc.sql(
				"INSERT INTO agenda (nome, fuso, expediente_json, ativa, modo_ia, antecedencia_min, horizonte_dias, passo_min, ofertas, max_futuros_por_contato, "
						+ "ia_altera_ate_horas, distribuicao, sugerir_apos_faltas, pendente_validade_min, confirmacao_ativa, confirmacao_hora, lista_de_espera, aviso_sem_confirmacao_hora, criada_pelo_padrao, "
						+ "criado_em, atualizado_em) VALUES (?, ?, CAST(? AS jsonb), false, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, true, ?, ?) ON CONFLICT DO NOTHING RETURNING id")
				.params(Arrays.asList(a.nome(), a.fuso(), a.expedienteJson(), a.modoIa(), a.antecedenciaMin(), a.horizonteDias(), a.passoMin(), a.ofertas(),
						a.maxFuturosPorContato(), a.iaAlteraAteHoras(), a.distribuicao(), a.sugerirAposFaltas(), a.pendenteValidadeMin(), a.confirmacaoAtiva(),
						a.confirmacaoHora(), a.listaDeEspera(), a.avisoSemConfirmacaoHora(), ts(agora), ts(agora)))
				.query(Long.class).optional();
	}

	public void atualizarAgenda(Agenda a, Instant agora) {
		jdbc.sql(
				"UPDATE agenda SET nome = ?, fuso = ?, expediente_json = CAST(? AS jsonb), modo_ia = ?, antecedencia_min = ?, horizonte_dias = ?, passo_min = ?, ofertas = ?, "
						+ "max_futuros_por_contato = ?, ia_altera_ate_horas = ?, distribuicao = ?, sugerir_apos_faltas = ?, pendente_validade_min = ?, confirmacao_ativa = ?, "
						+ "confirmacao_hora = ?, lembrete_min_antes = ?, lista_de_espera = ?, texto_confirmacao = ?, texto_lembrete = ?, aviso_sem_confirmacao_hora = ?, "
						+ "atualizado_em = ? WHERE id = ?")
				.params(Arrays.asList(a.nome(), a.fuso(), a.expedienteJson(), a.modoIa(), a.antecedenciaMin(), a.horizonteDias(), a.passoMin(), a.ofertas(),
						a.maxFuturosPorContato(), a.iaAlteraAteHoras(), a.distribuicao(), a.sugerirAposFaltas(), a.pendenteValidadeMin(), a.confirmacaoAtiva(),
						a.confirmacaoHora(), a.lembreteMinAntes(), a.listaDeEspera(), a.textoConfirmacao(), a.textoLembrete(), a.avisoSemConfirmacaoHora(),
						ts(agora),
						a.id()))
				.update();
	}

	public void definirAtiva(long agendaId, boolean ativa, Instant agora) {
		jdbc.sql("UPDATE agenda SET ativa = ?, atualizado_em = ? WHERE id = ?").params(ativa, ts(agora), agendaId).update();
	}

	/** A agenda do cliente nas rotas de configurar (DAG2.3): a criada pelo padrão; sem ela, a de menor id. */
	public Optional<Agenda> agendaDoCliente() {
		return jdbc.sql("SELECT " + COLUNAS_AGENDA + " FROM agenda ORDER BY criada_pelo_padrao DESC, id LIMIT 1").query((rs, i) -> agenda(rs)).optional();
	}

	public Optional<Instant> ligadaEm(long agendaId) {
		return jdbc.sql("SELECT " + ms("ligada_em") + " AS ligada FROM agenda WHERE id = ? AND ligada_em IS NOT NULL").param(agendaId)
				.query((rs, i) -> Instant.ofEpochMilli(rs.getLong("ligada"))).optional();
	}

	/** Grava a primeira ativação e nunca a limpa (DAG2.6). */
	public void marcarLigada(long agendaId, Instant agora) {
		jdbc.sql("UPDATE agenda SET ligada_em = COALESCE(ligada_em, ?) WHERE id = ?").params(ts(agora), agendaId).update();
	}

	public long contarAgendas() {
		return jdbc.sql("SELECT count(*) FROM agenda").query(Long.class).single();
	}

	// --- números ---

	public void apontarNumero(long numeroId, long agendaId) {
		jdbc.sql(
				"INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (?, ?) ON CONFLICT(tenant_id, numero_id) DO UPDATE SET agenda_id = EXCLUDED.agenda_id")
				.params(numeroId, agendaId).update();
	}

	/** Aponta o número só se ainda não aponta para nenhuma agenda; devolve se apontou. */
	public boolean apontarNumeroSeLivre(long numeroId, long agendaId) {
		return jdbc.sql("INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (?, ?) ON CONFLICT DO NOTHING").params(numeroId, agendaId).update() > 0;
	}

	public boolean numeroExiste(long numeroId) {
		return jdbc.sql("SELECT count(*) FROM numero WHERE id = ?").param(numeroId).query(Long.class).single() > 0;
	}

	// --- recursos e serviços ---

	private static Recurso recurso(ResultSet rs) throws SQLException {
		return new Recurso(rs.getLong("id"), rs.getLong("agenda_id"), Tipo.de(rs.getString("tipo")), rs.getString("nome"), rs.getString("expediente"),
				rs.getInt("ordem"),
				rs.getBoolean("ativo"));
	}

	private static final String COLUNAS_RECURSO = "id, agenda_id, tipo, nome, expediente_json::text AS expediente, ordem, ativo";

	public Optional<Recurso> recurso(long id) {
		return jdbc.sql("SELECT " + COLUNAS_RECURSO + " FROM agenda_recurso WHERE id = ?").param(id).query((rs, i) -> recurso(rs)).optional();
	}

	public List<Recurso> recursosDaAgenda(long agendaId) {
		return jdbc.sql("SELECT " + COLUNAS_RECURSO + " FROM agenda_recurso WHERE agenda_id = ? ORDER BY ordem, id").param(agendaId)
				.query((rs, i) -> recurso(rs)).list();
	}

	public long inserirRecurso(Recurso r) {
		return jdbc
				.sql("INSERT INTO agenda_recurso (agenda_id, tipo, nome, expediente_json, ordem, ativo) VALUES (?, ?, ?, CAST(? AS jsonb), ?, ?) RETURNING id")
				.params(Arrays.asList(r.agendaId(), r.tipo().valor(), r.nome(), r.expedienteJson(), r.ordem(), r.ativo())).query(Long.class).single();
	}

	public void atualizarRecurso(Recurso r) {
		jdbc.sql("UPDATE agenda_recurso SET tipo = ?, nome = ?, expediente_json = CAST(? AS jsonb), ordem = ?, ativo = ? WHERE id = ? AND agenda_id = ?")
				.params(Arrays.asList(r.tipo().valor(), r.nome(), r.expedienteJson(), r.ordem(), r.ativo(), r.id(), r.agendaId())).update();
	}

	/** Trava a linha da agenda até o fim da transação: quem muda os profissionais ativos se serializa aqui antes de contar (READ COMMITTED não basta). */
	public void travarAgenda(long agendaId) {
		jdbc.sql("SELECT id FROM agenda WHERE id = ? FOR UPDATE").param(agendaId).query(Long.class).optional();
	}

	public long contarProfissionaisAtivos(long agendaId) {
		return jdbc.sql("SELECT count(*) FROM agenda_recurso WHERE agenda_id = ? AND tipo = 'profissional' AND ativo").param(agendaId).query(Long.class)
				.single();
	}

	private Servico servico(ResultSet rs) throws SQLException {
		long id = rs.getLong("id");
		return new Servico(id, rs.getLong("agenda_id"), rs.getString("nome"), rs.getInt("duracao_min"), inteiro(rs, "pausa_inicio_min"),
				inteiro(rs, "pausa_min"),
				rs.getInt("intervalo_depois_min"), rs.getBoolean("ia_pode_marcar"), rs.getString("nota_para_ia"), rs.getBoolean("ativo"),
				recursoIdsDoServico(id));
	}

	private static final String COLUNAS_SERVICO = "id, agenda_id, nome, duracao_min, pausa_inicio_min, pausa_min, intervalo_depois_min, ia_pode_marcar, nota_para_ia, ativo";

	public Optional<Servico> servico(long agendaId, long servicoId) {
		return jdbc.sql("SELECT " + COLUNAS_SERVICO + " FROM agenda_servico WHERE agenda_id = ? AND id = ?").params(agendaId, servicoId)
				.query((rs, i) -> servico(rs))
				.optional();
	}

	public List<Servico> servicosAtivos(long agendaId) {
		return jdbc.sql("SELECT " + COLUNAS_SERVICO + " FROM agenda_servico WHERE agenda_id = ? AND ativo ORDER BY id").param(agendaId)
				.query((rs, i) -> servico(rs)).list();
	}

	/** Todos os serviços da agenda, os desativados também (a tela da configuração). */
	public List<Servico> servicosDaAgenda(long agendaId) {
		return jdbc.sql("SELECT " + COLUNAS_SERVICO + " FROM agenda_servico WHERE agenda_id = ? ORDER BY id").param(agendaId).query((rs, i) -> servico(rs))
				.list();
	}

	/** Compromissos futuros em aberto (pendente, marcado ou confirmado) por serviço. */
	public java.util.Map<Long, Long> futurosPorServico(long agendaId, Instant agora) {
		var mapa = new java.util.HashMap<Long, Long>();
		jdbc.sql("SELECT servico_id, count(*) AS n FROM agenda_compromisso WHERE agenda_id = ? AND servico_id IS NOT NULL AND inicio > ? "
				+ "AND situacao IN ('pendente', 'marcado', 'confirmado') GROUP BY servico_id").params(agendaId, ts(agora))
				.query((rs, i) -> mapa.put(rs.getLong("servico_id"), rs.getLong("n"))).list();
		return mapa;
	}

	/** Compromissos futuros em aberto (pendente, marcado ou confirmado) por recurso ocupado. */
	public java.util.Map<Long, Long> futurosPorRecurso(long agendaId, Instant agora) {
		var mapa = new java.util.HashMap<Long, Long>();
		jdbc.sql(
				"SELECT o.recurso_id, count(DISTINCT c.id) AS n FROM agenda_ocupacao o JOIN agenda_compromisso c ON c.id = o.compromisso_id WHERE c.agenda_id = ? "
						+ "AND c.inicio > ? AND c.situacao IN ('pendente', 'marcado', 'confirmado') GROUP BY o.recurso_id")
				.params(agendaId, ts(agora))
				.query((rs, i) -> mapa.put(rs.getLong("recurso_id"), rs.getLong("n"))).list();
		return mapa;
	}

	public List<Long> recursoIdsDoServico(long servicoId) {
		return jdbc.sql("SELECT recurso_id FROM agenda_servico_recurso WHERE servico_id = ? ORDER BY recurso_id").param(servicoId).query(Long.class).list();
	}

	public long inserirServico(Servico s) {
		return jdbc.sql(
				"INSERT INTO agenda_servico (agenda_id, nome, duracao_min, pausa_inicio_min, pausa_min, intervalo_depois_min, ia_pode_marcar, nota_para_ia, ativo) "
						+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id")
				.params(Arrays.asList(s.agendaId(), s.nome(), s.duracaoMin(), s.pausaInicioMin(), s.pausaMin(), s.intervaloDepoisMin(), s.iaPodeMarcar(),
						s.notaParaIa(),
						s.ativo()))
				.query(Long.class).single();
	}

	public void atualizarServico(Servico s) {
		jdbc.sql(
				"UPDATE agenda_servico SET nome = ?, duracao_min = ?, pausa_inicio_min = ?, pausa_min = ?, intervalo_depois_min = ?, ia_pode_marcar = ?, nota_para_ia = ?, "
						+ "ativo = ? WHERE id = ? AND agenda_id = ?")
				.params(Arrays.asList(s.nome(), s.duracaoMin(), s.pausaInicioMin(), s.pausaMin(), s.intervaloDepoisMin(),
						s.iaPodeMarcar(), s.notaParaIa(), s.ativo(), s.id(), s.agendaId()))
				.update();
	}

	public void trocarRecursosDoServico(long agendaId, long servicoId, Collection<Long> recursoIds) {
		jdbc.sql("DELETE FROM agenda_servico_recurso WHERE servico_id = ?").param(servicoId).update();
		for (Long recursoId : recursoIds) {
			jdbc.sql("INSERT INTO agenda_servico_recurso (agenda_id, servico_id, recurso_id) VALUES (?, ?, ?)").params(agendaId, servicoId, recursoId).update();
		}
	}

	// --- compromissos ---

	private Compromisso compromisso(ResultSet rs) throws SQLException {
		long id = rs.getLong("id");
		return new Compromisso(id, rs.getLong("agenda_id"), longo(rs, "servico_id"), rs.getString("titulo"), longo(rs, "conversa_id"),
				rs.getString("contato_nome"),
				rs.getString("contato_telefone"), Objects.requireNonNull(instante(rs, "ini")), Objects.requireNonNull(instante(rs, "fim")),
				Situacao.de(rs.getString("situacao")),
				Origem.de(rs.getString("origem")),
				rs.getBoolean("encaixe"), rs.getString("observacao"), instante(rs, "pendente_ate"), rs.getString("wa_msg_id"), longo(rs, "criado_por"),
				recursosDoCompromisso(id));
	}

	public Optional<Compromisso> compromisso(long id, boolean travar) {
		return jdbc.sql("SELECT " + COLUNAS_COMPROMISSO + " FROM agenda_compromisso WHERE id = ?" + (travar ? " FOR UPDATE" : "")).param(id)
				.query((rs, i) -> compromisso(rs)).optional();
	}

	public Optional<Compromisso> compromissoPorMensagem(long conversaId, String waMsgId) {
		return jdbc.sql("SELECT " + COLUNAS_COMPROMISSO + " FROM agenda_compromisso WHERE conversa_id = ? AND wa_msg_id = ?").params(conversaId, waMsgId)
				.query((rs, i) -> compromisso(rs)).optional();
	}

	public List<RecursoEscolhido> recursosDoCompromisso(long compromissoId) {
		return jdbc.sql(
				"SELECT DISTINCT r.id, r.tipo, r.nome FROM agenda_ocupacao o JOIN agenda_recurso r ON r.id = o.recurso_id WHERE o.compromisso_id = ? ORDER BY r.tipo, r.id")
				.param(compromissoId).query((rs, i) -> new RecursoEscolhido(rs.getLong("id"), Tipo.de(rs.getString("tipo")), rs.getString("nome"))).list();
	}

	/** Compromissos futuros e em aberto do contato (pendente, marcado ou confirmado) na agenda. */
	public long contarFuturosDaConversa(long agendaId, long conversaId, Instant agora) {
		return jdbc.sql(
				"SELECT count(*) FROM agenda_compromisso WHERE agenda_id = ? AND conversa_id = ? AND situacao IN ('pendente', 'marcado', 'confirmado') AND inicio > ?")
				.params(agendaId, conversaId, ts(agora)).query(Long.class).single();
	}

	public long inserirCompromisso(long agendaId, @Nullable Long servicoId, String titulo, @Nullable Long conversaId, String nome, @Nullable String telefone,
			Instant inicio,
			Instant fim, Situacao situacao, Origem origem, boolean encaixe, String observacao, @Nullable Instant pendenteAte, @Nullable String waMsgId,
			@Nullable Long criadoPor,
			Instant agora) {
		return jdbc.sql(
				"INSERT INTO agenda_compromisso (agenda_id, servico_id, titulo, conversa_id, contato_nome, contato_telefone, inicio, fim, situacao, origem, encaixe, "
						+ "observacao, pendente_ate, wa_msg_id, criado_por, criado_em, atualizado_em) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id")
				.params(Arrays.asList(agendaId, servicoId, titulo, conversaId, nome, telefone, ts(inicio), ts(fim), situacao.valor(), origem.valor(), encaixe,
						observacao,
						pendenteAte == null ? null : ts(pendenteAte), waMsgId, criadoPor, ts(agora), ts(agora)))
				.query(Long.class).single();
	}

	public void atualizarSituacao(long compromissoId, Situacao situacao, @Nullable Instant pendenteAte, Instant agora) {
		jdbc.sql("UPDATE agenda_compromisso SET situacao = ?, pendente_ate = ?, atualizado_em = ? WHERE id = ?")
				.params(Arrays.asList(situacao.valor(), pendenteAte == null ? null : ts(pendenteAte), ts(agora), compromissoId)).update();
	}

	/** Renova o prazo do pendente só se ele ainda é pendente (nunca ressuscita um cancelado ou expirado, que já perdeu a ocupação): falso se a linha não mudou. */
	public boolean renovarPendente(long compromissoId, Instant pendenteAte, Instant agora) {
		return jdbc.sql("UPDATE agenda_compromisso SET pendente_ate = ?, atualizado_em = ? WHERE id = ? AND situacao = 'pendente'")
				.params(ts(pendenteAte), ts(agora), compromissoId).update() > 0;
	}

	public boolean conversaExiste(long conversaId) {
		return jdbc.sql("SELECT count(*) FROM conversa WHERE id = ?").param(conversaId).query(Long.class).single() > 0;
	}

	public void definirEncaixe(long compromissoId, boolean encaixe) {
		jdbc.sql("UPDATE agenda_compromisso SET encaixe = ? WHERE id = ?").params(encaixe, compromissoId).update();
	}

	public void atualizarHorario(long compromissoId, Instant inicio, Instant fim, Situacao situacao, @Nullable Instant pendenteAte, Instant agora) {
		jdbc.sql("UPDATE agenda_compromisso SET inicio = ?, fim = ?, situacao = ?, pendente_ate = ?, atualizado_em = ? WHERE id = ?")
				.params(Arrays.asList(ts(inicio), ts(fim), situacao.valor(), pendenteAte == null ? null : ts(pendenteAte), ts(agora), compromissoId)).update();
	}

	public List<Long> pendentesVencidos(Instant agora) {
		return jdbc.sql("SELECT id FROM agenda_compromisso WHERE situacao = 'pendente' AND pendente_ate < ? ORDER BY id FOR UPDATE SKIP LOCKED")
				.param(ts(agora)).query(Long.class)
				.list();
	}

	// --- leituras do calendário (AG3) ---

	/** Os compromissos que tocam {@code [de, ate)}, por horário; {@code recursoId} limita aos que ocupam o recurso (o cancelado não ocupa: com o filtro ele não aparece). */
	public List<Compromisso> compromissosDoPeriodo(long agendaId, Instant de, Instant ate, @Nullable Long recursoId, boolean comCancelados) {
		var params = new ArrayList<Object>(List.of(agendaId, ts(ate), ts(de)));
		String filtro = comCancelados ? "" : " AND situacao <> 'cancelado'";
		if (recursoId != null) {
			filtro += " AND EXISTS (SELECT 1 FROM agenda_ocupacao o WHERE o.compromisso_id = agenda_compromisso.id AND o.recurso_id = ?)";
			params.add(recursoId);
		}
		return jdbc
				.sql("SELECT " + COLUNAS_COMPROMISSO + " FROM agenda_compromisso WHERE agenda_id = ? AND inicio < ? AND fim > ?" + filtro
						+ " ORDER BY inicio, id")
				.params(params)
				.query((rs, i) -> compromisso(rs)).list();
	}

	/** Os próximos compromissos da conversa: de {@code agora} em diante, não cancelados, até {@code limite}. */
	public List<Compromisso> compromissosFuturosDaConversa(long agendaId, long conversaId, Instant agora, int limite) {
		return jdbc.sql("SELECT " + COLUNAS_COMPROMISSO
				+ " FROM agenda_compromisso WHERE agenda_id = ? AND conversa_id = ? AND inicio >= ? AND situacao <> 'cancelado' "
				+ "ORDER BY inicio, id LIMIT ?").params(agendaId, conversaId, ts(agora), limite).query((rs, i) -> compromisso(rs)).list();
	}

	/** Os compromissos da conversa que viraram falta com início a partir de {@code desde}. */
	public int faltasDaConversa(long conversaId, Instant desde) {
		return jdbc.sql("SELECT count(*) FROM agenda_compromisso WHERE conversa_id = ? AND situacao = 'faltou' AND inicio >= ?").params(conversaId, ts(desde))
				.query(Integer.class).single();
	}

	/** As faltas de cada conversa com início a partir de {@code desde}: só as conversas que têm alguma. */
	public java.util.Map<Long, Integer> faltasPorConversa(Collection<Long> conversaIds, Instant desde) {
		var mapa = new java.util.HashMap<Long, Integer>();
		if (conversaIds.isEmpty()) {
			return mapa;
		}
		var params = new ArrayList<Object>(conversaIds);
		params.add(ts(desde));
		jdbc.sql("SELECT conversa_id, count(*) AS n FROM agenda_compromisso WHERE conversa_id IN (" + marcas(conversaIds.size())
				+ ") AND situacao = 'faltou' AND inicio >= ? "
				+ "GROUP BY conversa_id").params(params).query((rs, i) -> mapa.put(rs.getLong("conversa_id"), rs.getInt("n"))).list();
		return mapa;
	}

	/** O nome de cada serviço da agenda (os desativados também: o compromisso antigo segue com o nome). */
	public java.util.Map<Long, String> nomesDosServicos(long agendaId) {
		var mapa = new java.util.HashMap<Long, String>();
		jdbc.sql("SELECT id, nome FROM agenda_servico WHERE agenda_id = ?").param(agendaId).query((rs, i) -> mapa.put(rs.getLong("id"), rs.getString("nome")))
				.list();
		return mapa;
	}

	/** A conversa existe (o RLS esconde a de outro cliente) e o número dela aponta para a agenda? */
	public boolean conversaDeNumeroDaAgenda(long agendaId, long conversaId) {
		return jdbc.sql("SELECT count(*) FROM conversa c JOIN agenda_numero an ON an.numero_id = c.numero_id WHERE c.id = ? AND an.agenda_id = ?")
				.params(conversaId, agendaId)
				.query(Long.class).single() > 0;
	}

	/** Os compromissos que ocupam um dos recursos em {@code [de, ate)}, sem o {@code excluirCompromissoId}: uma linha por compromisso e recurso. */
	public List<Conflito> conflitos(Collection<Long> recursoIds, Instant de, Instant ate, @Nullable Long excluirCompromissoId) {
		if (recursoIds.isEmpty()) {
			return List.of();
		}
		var params = new ArrayList<Object>(recursoIds);
		params.add(ts(de));
		params.add(ts(ate));
		if (excluirCompromissoId != null) {
			params.add(excluirCompromissoId);
		}
		return jdbc.sql("SELECT DISTINCT c.id, " + ms("c.inicio") + " AS ini, " + ms("c.fim") + " AS fim, c.contato_nome, s.nome AS servico, r.nome AS recurso "
				+ "FROM agenda_ocupacao o JOIN agenda_compromisso c ON c.id = o.compromisso_id JOIN agenda_recurso r ON r.id = o.recurso_id "
				+ "LEFT JOIN agenda_servico s ON s.id = c.servico_id AND s.agenda_id = c.agenda_id WHERE o.recurso_id IN (" + marcas(recursoIds.size())
				+ ") AND o.periodo && tstzrange(?, ?, '[)')" + (excluirCompromissoId == null ? "" : " AND c.id <> ?") + " ORDER BY ini, id, recurso")
				.params(params)
				.query((rs, i) -> new Conflito(rs.getLong("id"), Instant.ofEpochMilli(rs.getLong("ini")), Instant.ofEpochMilli(rs.getLong("fim")),
						rs.getString("contato_nome"), rs.getString("servico"), rs.getString("recurso")))
				.list();
	}

	/** Os recursos desativados com ocupação que termina em {@code desde} ou depois. */
	public List<Long> recursosInativosComOcupacaoDesde(long agendaId, Instant desde) {
		return jdbc.sql(
				"SELECT DISTINCT r.id FROM agenda_ocupacao o JOIN agenda_recurso r ON r.id = o.recurso_id WHERE r.agenda_id = ? AND NOT r.ativo AND upper(o.periodo) >= ?")
				.params(agendaId, ts(desde)).query(Long.class).list();
	}

	/** Os bloqueios que tocam {@code [de, ate)}, por início. */
	public List<Bloqueio> bloqueiosDoPeriodo(long agendaId, Instant de, Instant ate) {
		return jdbc
				.sql("SELECT id, agenda_id, recurso_id, " + ms("lower(periodo)") + " AS ini, " + ms("upper(periodo)")
						+ " AS fim, motivo, origem FROM agenda_bloqueio "
						+ "WHERE agenda_id = ? AND periodo && tstzrange(?, ?, '[)') ORDER BY lower(periodo), id")
				.params(agendaId, ts(de), ts(ate))
				.query((rs, i) -> new Bloqueio(rs.getLong("id"), rs.getLong("agenda_id"), longo(rs, "recurso_id"), Instant.ofEpochMilli(rs.getLong("ini")),
						Instant.ofEpochMilli(rs.getLong("fim")), rs.getString("motivo"), rs.getString("origem")))
				.list();
	}

	/** Os pendentes de aprovação que ainda não começaram (de qualquer dia): os {@code limite} mais próximos. */
	public List<Compromisso> pendentesFuturos(long agendaId, Instant agora, int limite) {
		return jdbc
				.sql("SELECT " + COLUNAS_COMPROMISSO
						+ " FROM agenda_compromisso WHERE agenda_id = ? AND situacao = 'pendente' AND inicio > ? ORDER BY inicio, id LIMIT ?")
				.params(agendaId, ts(agora), limite).query((rs, i) -> compromisso(rs)).list();
	}

	public long contarPendentesFuturos(long agendaId, Instant agora) {
		return jdbc.sql("SELECT count(*) FROM agenda_compromisso WHERE agenda_id = ? AND situacao = 'pendente' AND inicio > ?").params(agendaId, ts(agora))
				.query(Long.class)
				.single();
	}

	/** Os compromissos de origem IA criados de {@code desde} em diante, em qualquer situação. */
	public long contarCriadosPelaIa(long agendaId, Instant desde) {
		return jdbc.sql("SELECT count(*) FROM agenda_compromisso WHERE agenda_id = ? AND origem = 'ia' AND criado_em >= ?").params(agendaId, ts(desde))
				.query(Long.class).single();
	}

	// --- ocupações, bloqueios e eventos ---

	public void inserirOcupacao(long compromissoId, long recursoId, Intervalo periodo, boolean encaixe) {
		jdbc.sql("INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo, encaixe) VALUES (?, ?, tstzrange(?, ?, '[)'), ?)")
				.params(compromissoId, recursoId, ts(periodo.inicio()), ts(periodo.fim()), encaixe).update();
	}

	public void apagarOcupacoes(long compromissoId) {
		jdbc.sql("DELETE FROM agenda_ocupacao WHERE compromisso_id = ?").param(compromissoId).update();
	}

	/** As ocupações dos recursos que tocam a janela, com a folga do serviço do compromisso (só na parte que termina com o compromisso). */
	public List<Ocupado> ocupacoes(Collection<Long> recursoIds, Instant de, Instant ate) {
		return ocupacoes(recursoIds, de, ate, null);
	}

	/** As ocupações da janela sem as de {@code excluirCompromissoId} (a prévia de mover não conflita com o próprio compromisso). */
	public List<Ocupado> ocupacoes(Collection<Long> recursoIds, Instant de, Instant ate, @Nullable Long excluirCompromissoId) {
		if (recursoIds.isEmpty()) {
			return List.of();
		}
		var params = new ArrayList<Object>(recursoIds);
		params.add(ts(de));
		params.add(ts(ate));
		if (excluirCompromissoId != null) {
			params.add(excluirCompromissoId);
		}
		return jdbc.sql("SELECT o.recurso_id, " + ms("lower(o.periodo)") + " AS ini, " + ms("upper(o.periodo)") + " AS fim, " + ms("c.fim") + " AS cfim, "
				+ "COALESCE(s.intervalo_depois_min, 0) AS folga FROM agenda_ocupacao o JOIN agenda_compromisso c ON c.id = o.compromisso_id "
				+ "LEFT JOIN agenda_servico s ON s.id = c.servico_id AND s.agenda_id = c.agenda_id WHERE o.recurso_id IN (" + marcas(recursoIds.size())
				+ ") AND o.periodo && tstzrange(?, ?, '[)')" + (excluirCompromissoId == null ? "" : " AND o.compromisso_id <> ?"))
				.params(params).query((rs, i) -> {
					Instant fim = Instant.ofEpochMilli(rs.getLong("fim"));
					boolean ultima = fim.equals(Instant.ofEpochMilli(rs.getLong("cfim")));
					return new Ocupado(rs.getLong("recurso_id"), new Intervalo(Instant.ofEpochMilli(rs.getLong("ini")), fim), ultima ? rs.getInt("folga") : 0);
				}).list();
	}

	public record BloqueioLido(@Nullable Long recursoId, Intervalo periodo) {
	}

	public List<BloqueioLido> bloqueios(long agendaId, Instant de, Instant ate) {
		return jdbc.sql("SELECT recurso_id, " + ms("lower(periodo)") + " AS ini, " + ms("upper(periodo)") + " AS fim FROM agenda_bloqueio WHERE agenda_id = ? "
				+ "AND periodo && tstzrange(?, ?, '[)')").params(agendaId, ts(de), ts(ate))
				.query((rs, i) -> new BloqueioLido(longo(rs, "recurso_id"),
						new Intervalo(Instant.ofEpochMilli(rs.getLong("ini")), Instant.ofEpochMilli(rs.getLong("fim")))))
				.list();
	}

	public Bloqueio inserirBloqueio(long agendaId, @Nullable Long recursoId, Intervalo periodo, String motivo, String origem, @Nullable Long criadoPor,
			Instant agora) {
		long id = jdbc.sql(
				"INSERT INTO agenda_bloqueio (agenda_id, recurso_id, periodo, motivo, origem, criado_por, criado_em) VALUES (?, ?, tstzrange(?, ?, '[)'), ?, ?, ?, ?) "
						+ "RETURNING id")
				.params(Arrays.asList(agendaId, recursoId, ts(periodo.inicio()), ts(periodo.fim()), motivo, origem, criadoPor, ts(agora))).query(Long.class)
				.single();
		return new Bloqueio(id, agendaId, recursoId, periodo.inicio(), periodo.fim(), motivo, origem);
	}

	public boolean apagarBloqueio(long id) {
		return jdbc.sql("DELETE FROM agenda_bloqueio WHERE id = ?").param(id).update() > 0;
	}

	/**
	 * Grava na fila a vaga que o compromisso deixa ao liberar o horário (AG6, DG6.2), na mesma transação de quem o libera e antes de as ocupações saírem (os recursos vêm delas). Só se a agenda
	 * tem lista de espera e existe entrada ativa; o encaixe não ocupava nada e não gera vaga.
	 */
	public void registrarVagaDoCompromisso(long compromissoId, String motivo, Instant agora) {
		jdbc.sql("INSERT INTO agenda_vaga (agenda_id, recurso_ids, periodo, motivo, criada_em) "
				+ "SELECT c.agenda_id, ARRAY(SELECT DISTINCT o.recurso_id FROM agenda_ocupacao o WHERE o.compromisso_id = c.id ORDER BY 1), tstzrange(c.inicio, c.fim, '[)'), ?, ? "
				+ "FROM agenda_compromisso c JOIN agenda a ON a.id = c.agenda_id WHERE c.id = ? AND NOT c.encaixe AND a.lista_de_espera "
				+ "AND EXISTS (SELECT 1 FROM agenda_ocupacao o WHERE o.compromisso_id = c.id) "
				+ "AND EXISTS (SELECT 1 FROM agenda_espera e WHERE e.agenda_id = c.agenda_id AND e.situacao = 'ativa')")
				.params(motivo, ts(agora), compromissoId).update();
	}

	/** O mesmo para o bloqueio que sai (AG6, DG6.2): o período e os recursos dele (todos os ativos da agenda, se o bloqueio era geral); antes de apagar o bloqueio. */
	public void registrarVagaDoBloqueio(long bloqueioId, Instant agora) {
		jdbc.sql("INSERT INTO agenda_vaga (agenda_id, recurso_ids, periodo, motivo, criada_em) "
				+ "SELECT b.agenda_id, CASE WHEN b.recurso_id IS NULL THEN ARRAY(SELECT r.id FROM agenda_recurso r WHERE r.agenda_id = b.agenda_id AND r.ativo ORDER BY r.id) "
				+ "ELSE ARRAY[b.recurso_id] END, b.periodo, 'bloqueio_removido', ? FROM agenda_bloqueio b JOIN agenda a ON a.id = b.agenda_id "
				+ "WHERE b.id = ? AND a.lista_de_espera AND EXISTS (SELECT 1 FROM agenda_espera e WHERE e.agenda_id = b.agenda_id AND e.situacao = 'ativa')")
				.params(ts(agora), bloqueioId).update();
	}

	/** A retenção das vagas da lista de espera (AG6, DG6.11): as processadas antes do limite. */
	public long apagarVagasProcessadasAte(Instant limite) {
		return jdbc.sql("DELETE FROM agenda_vaga WHERE processada_em IS NOT NULL AND processada_em < ?").param(ts(limite)).update();
	}

	/** Grava o evento e devolve o id dele (o {@link br.com.confirmia.assistente.agenda.CompromissoMudou} leva esse id). */
	public long inserirEvento(long compromissoId, String tipo, Origem origem, @Nullable Instant de, @Nullable Instant para, @Nullable Long por, Instant agora) {
		return jdbc.sql("INSERT INTO agenda_evento (compromisso_id, tipo, origem, de_inicio, para_inicio, por, em) VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id")
				.params(Arrays.asList(compromissoId, tipo, origem.valor(), de == null ? null : ts(de), para == null ? null : ts(para), por, ts(agora)))
				.query(Long.class).single();
	}

	// --- a caixa de saída dos efeitos (AG4) ---

	/** Reserva {@code (evento, tipo)}: o id se esta chamada reservou, vazio se o índice único já tinha a reserva. */
	public Optional<Long> reservarEnvio(long eventoId, long numeroId, String tipo, Instant agora) {
		return jdbc.sql("INSERT INTO agenda_envio (numero_id, compromisso_id, evento_id, tipo, referencia_inicio, reservada_em, estado) "
				+ "SELECT ?, e.compromisso_id, e.id, ?, c.inicio, ?, 'reservada' FROM agenda_evento e JOIN agenda_compromisso c ON c.id = e.compromisso_id WHERE e.id = ? "
				+ "ON CONFLICT DO NOTHING RETURNING id").params(numeroId, tipo, ts(agora), eventoId).query(Long.class).optional();
	}

	public void concluirEnvio(long reservaId, String estado, @Nullable String waMsgId, Instant agora) {
		jdbc.sql(
				"UPDATE agenda_envio SET estado = ?, enviada_em = CASE WHEN ? = 'enviada' THEN CAST(? AS timestamptz) ELSE NULL END, wa_msg_id = ? WHERE id = ?")
				.params(Arrays.asList(estado, estado, ts(agora), waMsgId, reservaId)).update();
	}

	public Optional<EventoDaAgenda> evento(long eventoId) {
		var linha = jdbc
				.sql("SELECT compromisso_id, tipo, origem, " + ms("de_inicio") + " AS de, " + ms("para_inicio") + " AS para FROM agenda_evento WHERE id = ?")
				.param(eventoId).query((rs, i) -> new Object[]{rs.getLong("compromisso_id"), rs.getString("tipo"), rs.getString("origem"), instante(rs, "de"),
						instante(rs, "para")})
				.optional();
		if (linha.isEmpty()) {
			return Optional.empty();
		}
		Object[] l = linha.get();
		return compromisso((Long) l[0], false)
				.map(c -> new EventoDaAgenda(eventoId, c, (String) l[1], Origem.de((String) l[2]), (Instant) l[3], (Instant) l[4]));
	}

	public Optional<Long> ultimoEventoDoCompromisso(long compromissoId) {
		// Os eventos do sistema (confirmação pedida, lembrete enviado) não mudam o compromisso: o efeito é do último que mudou
		return jdbc.sql(
				"SELECT id FROM agenda_evento WHERE compromisso_id = ? AND tipo NOT IN ('confirmacao_pedida', 'lembrete_enviado') ORDER BY id DESC LIMIT 1")
				.param(compromissoId).query(Long.class).optional();
	}

	public int mensagensAoContatoDesde(long numeroId, Instant desde) {
		// O recado e o aviso do agente (spec AGD) contam no mesmo teto: são mensagem ativa ao contato
		return jdbc.sql(
				"SELECT (SELECT count(*) FROM agenda_envio WHERE numero_id = ? AND reservada_em >= ? AND estado IN ('reservada', 'enviada', 'incerta') "
						+ "AND tipo IN ('confirmacao', 'lembrete', 'oferta_da_espera', 'aprovado', 'expirado')) "
						+ "+ (SELECT count(DISTINCT (i.recado_id, i.conversa_id)) FROM agenda_recado_item i JOIN conversa c ON c.id = i.conversa_id "
						+ "WHERE c.numero_id = ? AND i.reservada_em >= ? AND i.estado IN ('enviando', 'enviada', 'incerta'))")
				.params(numeroId, ts(desde), numeroId, ts(desde)).query(Integer.class).single();
	}

	/** O evento {@code criado} da marcação da conversa com a chave dada, se foi gravado a partir de {@code desde}. */
	public Optional<Long> eventoDeCriacaoDaMarcacao(long conversaId, String waMsgId, Instant desde) {
		return jdbc
				.sql("SELECT max(e.id) FROM agenda_compromisso c JOIN agenda_evento e ON e.compromisso_id = c.id WHERE c.conversa_id = ? AND c.wa_msg_id = ? "
						+ "AND e.tipo = 'criado' AND e.em >= ?")
				.params(conversaId, waMsgId, ts(desde)).query(Long.class).optional();
	}

	public List<Long> eventosSemEfeitos(Instant desde, long depoisDe, int limite) {
		return jdbc.sql(
				"SELECT e.id FROM agenda_evento e JOIN agenda_compromisso c ON c.id = e.compromisso_id WHERE e.em >= ? AND e.id > ? AND c.conversa_id IS NOT NULL "
						+ "AND e.tipo IN ('criado', 'aprovado', 'remarcado', 'cancelado', 'expirado') "
						+ "AND NOT EXISTS (SELECT 1 FROM agenda_envio v WHERE v.evento_id = e.id AND v.tipo = 'efeitos_aplicados') ORDER BY e.id LIMIT ?")
				.params(ts(desde), depoisDe, limite).query(Long.class).list();
	}

	// --- confirmação, lembrete e faltas (AG5) ---

	/** Os números que apontam para a agenda, por id. */
	public List<Long> numerosDaAgenda(long agendaId) {
		return jdbc.sql("SELECT numero_id FROM agenda_numero WHERE agenda_id = ? ORDER BY numero_id").param(agendaId).query(Long.class).list();
	}

	/**
	 * Os compromissos {@code marcado} que começam em {@code [de, ate)} e ainda não têm confirmação reservada para o início atual, sem os criados ou remarcados a menos de 24 h do início
	 * (DG5.4), pelo início. A reserva velha de outro início (remarcado depois) não conta: a chave leva {@code referencia_inicio}.
	 */
	public List<Compromisso> paraConfirmar(long agendaId, Instant de, Instant ate) {
		return jdbc.sql("SELECT " + COLUNAS_COMPROMISSO
				+ " FROM agenda_compromisso c WHERE c.agenda_id = ? AND c.situacao = 'marcado' AND c.inicio >= ? AND c.inicio < ? "
				+ "AND NOT EXISTS (SELECT 1 FROM agenda_envio v WHERE v.compromisso_id = c.id AND v.tipo = 'confirmacao' AND v.referencia_inicio = c.inicio AND v.evento_id IS NULL) "
				+ "AND c.inicio - COALESCE((SELECT max(e.em) FROM agenda_evento e WHERE e.compromisso_id = c.id AND e.tipo IN ('criado', 'remarcado')), c.criado_em) >= interval '24 hours' "
				+ "ORDER BY c.inicio, c.id").params(agendaId, ts(de), ts(ate)).query((rs, i) -> compromisso(rs)).list();
	}

	/** Os compromissos {@code marcado} ou {@code confirmado} que começam em {@code (de, ate]} e ainda não têm lembrete reservado para o início atual, pelo início. */
	public List<Compromisso> paraLembrar(long agendaId, Instant de, Instant ate) {
		return jdbc.sql("SELECT " + COLUNAS_COMPROMISSO
				+ " FROM agenda_compromisso c WHERE c.agenda_id = ? AND c.situacao IN ('marcado', 'confirmado') AND c.inicio > ? AND c.inicio <= ? "
				+ "AND NOT EXISTS (SELECT 1 FROM agenda_envio v WHERE v.compromisso_id = c.id AND v.tipo = 'lembrete' AND v.referencia_inicio = c.inicio AND v.evento_id IS NULL) "
				+ "ORDER BY c.inicio, c.id").params(agendaId, ts(de), ts(ate)).query((rs, i) -> compromisso(rs)).list();
	}

	/** Uma confirmação pulada no fechamento da janela e o motivo. */
	public record PuladaDaConfirmacao(Compromisso compromisso, String motivo) {
	}

	/**
	 * Os compromissos {@code marcado}, ainda por começar depois de {@code inicioApos}, cuja confirmação do início atual foi pulada pelo número com motivo de fechamento da janela
	 * ({@code teto}, {@code janela}, {@code numero_parado}) em {@code [de, ate)}; pelo início.
	 */
	public List<PuladaDaConfirmacao> confirmacoesPuladas(long agendaId, long numeroId, Instant de, Instant ate, Instant inicioApos) {
		var motivos = new java.util.HashMap<Long, String>();
		jdbc.sql("SELECT compromisso_id, motivo FROM agenda_envio WHERE numero_id = ? AND tipo = 'confirmacao' AND evento_id IS NULL AND estado = 'pulada' "
				+ "AND motivo IN ('teto', 'janela', 'numero_parado') AND reservada_em >= ? AND reservada_em < ? AND compromisso_id IS NOT NULL")
				.params(numeroId, ts(de), ts(ate)).query((rs, i) -> motivos.put(rs.getLong("compromisso_id"), rs.getString("motivo"))).list();
		if (motivos.isEmpty()) {
			return List.of();
		}
		var params = new ArrayList<Object>();
		params.add(agendaId);
		params.add(ts(inicioApos));
		params.addAll(motivos.keySet());
		return jdbc.sql("SELECT " + COLUNAS_COMPROMISSO
				+ " FROM agenda_compromisso c WHERE c.agenda_id = ? AND c.situacao = 'marcado' AND c.inicio > ? AND c.id IN ("
				+ marcas(motivos.size())
				+ ") AND EXISTS (SELECT 1 FROM agenda_envio v WHERE v.compromisso_id = c.id AND v.tipo = 'confirmacao' AND v.referencia_inicio = c.inicio "
				+ "AND v.evento_id IS NULL AND v.estado = 'pulada') ORDER BY c.inicio, c.id").params(params).query((rs, i) -> compromisso(rs)).list().stream()
				.map(c -> new PuladaDaConfirmacao(c, motivos.getOrDefault(c.id(), ""))).toList();
	}

	/** Os {@code marcado} que começam em {@code [de, ate)} e receberam a confirmação do início atual (enviada, que pode ter saído ou que falhou: a equipe precisa saber de quem ficou sem) e não confirmaram (DG5.8), pelo início. */
	public List<Compromisso> semConfirmacao(long agendaId, Instant de, Instant ate) {
		return jdbc.sql("SELECT " + COLUNAS_COMPROMISSO
				+ " FROM agenda_compromisso c WHERE c.agenda_id = ? AND c.situacao = 'marcado' AND c.inicio >= ? AND c.inicio < ? "
				+ "AND EXISTS (SELECT 1 FROM agenda_envio v WHERE v.compromisso_id = c.id AND v.tipo = 'confirmacao' AND v.referencia_inicio = c.inicio AND v.evento_id IS NULL "
				+ "AND v.estado IN ('enviada', 'incerta', 'falhou')) ORDER BY c.inicio, c.id").params(agendaId, ts(de), ts(ate))
				.query((rs, i) -> compromisso(rs)).list();
	}

	/** Quando a confirmação do início atual de cada compromisso foi pedida (o último evento {@code confirmacao_pedida} daquele início). */
	public java.util.Map<Long, Instant> confirmacoesPedidas(Collection<Long> compromissoIds) {
		var mapa = new java.util.HashMap<Long, Instant>();
		if (compromissoIds.isEmpty()) {
			return mapa;
		}
		jdbc.sql("SELECT e.compromisso_id AS id, " + ms("max(e.em)") + " AS em FROM agenda_evento e JOIN agenda_compromisso c ON c.id = e.compromisso_id "
				+ "WHERE e.compromisso_id IN (" + marcas(compromissoIds.size())
				+ ") AND e.tipo = 'confirmacao_pedida' AND e.para_inicio = c.inicio GROUP BY e.compromisso_id")
				.params(new ArrayList<Object>(compromissoIds)).query((rs, i) -> mapa.put(rs.getLong("id"), Instant.ofEpochMilli(rs.getLong("em")))).list();
		return mapa;
	}

	/** Grava o evento do sistema ({@code confirmacao_pedida} ou {@code lembrete_enviado}) com o início atual do compromisso; vazio se o compromisso não existe. */
	public Optional<Long> inserirEventoDoSistema(long compromissoId, String tipo, Instant agora) {
		return jdbc.sql(
				"INSERT INTO agenda_evento (compromisso_id, tipo, origem, de_inicio, para_inicio, em) SELECT c.id, ?, 'sistema', NULL, c.inicio, ? FROM agenda_compromisso c "
						+ "WHERE c.id = ? RETURNING id")
				.params(tipo, ts(agora), compromissoId).query(Long.class).optional();
	}

	/** Liga o compromisso à conversa, só se ele ainda não tem uma. */
	public void ligarAConversa(long compromissoId, long conversaId) {
		jdbc.sql("UPDATE agenda_compromisso SET conversa_id = ? WHERE id = ? AND conversa_id IS NULL").params(conversaId, compromissoId).update();
	}

	/** Uma linha do agrupamento do relatório de faltas. */
	public record LinhaDeFaltas(@Nullable Long servicoId, String situacao, int quantos) {
	}

	/** Os compromissos que começam em {@code [de, ate)} e já passaram ({@code agora}), por serviço (nulo = sem serviço) e situação; sem cancelados nem pendentes. */
	public List<LinhaDeFaltas> faltasPorServico(long agendaId, Instant de, Instant ate, Instant agora) {
		return jdbc.sql("SELECT servico_id, situacao, count(*) AS n FROM agenda_compromisso WHERE agenda_id = ? AND inicio >= ? AND inicio < ? AND inicio < ? "
				+ "AND situacao IN ('marcado', 'confirmado', 'atendido', 'faltou') GROUP BY servico_id, situacao")
				.params(agendaId, ts(de), ts(ate), ts(agora))
				.query((rs, i) -> new LinhaDeFaltas(longo(rs, "servico_id"), rs.getString("situacao"), rs.getInt("n"))).list();
	}

	/** Reserva a mensagem do compromisso para o início dado: o id se esta chamada reservou, vazio se a chave {@code (compromisso, tipo, início)} já estava (ninguém reenvia). */
	public Optional<Long> reservarEnvioDoCompromisso(long compromissoId, long numeroId, String tipo, Instant referenciaInicio, Instant agora) {
		return jdbc
				.sql("INSERT INTO agenda_envio (numero_id, compromisso_id, tipo, referencia_inicio, reservada_em, estado) VALUES (?, ?, ?, ?, ?, 'reservada') "
						+ "ON CONFLICT DO NOTHING RETURNING id")
				.params(numeroId, compromissoId, tipo, ts(referenciaInicio), ts(agora)).query(Long.class).optional();
	}

	/** Registra a mensagem do compromisso como pulada, com o motivo em código (a chave única impede que volte); vazio se já havia linha. */
	public boolean registrarEnvioPulado(long compromissoId, long numeroId, String tipo, Instant referenciaInicio, String motivo, Instant agora) {
		return jdbc.sql(
				"INSERT INTO agenda_envio (numero_id, compromisso_id, tipo, referencia_inicio, reservada_em, estado, motivo) VALUES (?, ?, ?, ?, ?, 'pulada', ?) "
						+ "ON CONFLICT DO NOTHING")
				.params(numeroId, compromissoId, tipo, ts(referenciaInicio), ts(agora), motivo).update() > 0;
	}

	/** Fecha uma reserva da confirmação ou do lembrete: o desfecho, o id do WhatsApp e, se pulou, o motivo. */
	public void concluirEnvioDoCompromisso(long reservaId, String estado, @Nullable String waMsgId, @Nullable String motivo, Instant agora) {
		jdbc.sql(
				"UPDATE agenda_envio SET estado = ?, enviada_em = CASE WHEN ? = 'enviada' THEN CAST(? AS timestamptz) ELSE NULL END, wa_msg_id = ?, motivo = ? WHERE id = ?")
				.params(Arrays.asList(estado, estado, ts(agora), waMsgId, motivo, reservaId)).update();
	}

	/** As reservas {@code reservada} da confirmação e do lembrete (as mais velhas que {@code antes}, ou todas, com {@code null}) viram {@code incerta}: o processo caiu depois da reserva, pode ter saído. */
	public int marcarEnviosIncertos(@Nullable Instant antes) {
		String filtro = antes == null ? "" : " AND reservada_em < ?";
		var consulta = jdbc.sql(
				"UPDATE agenda_envio SET estado = 'incerta' WHERE estado = 'reservada' AND evento_id IS NULL AND tipo IN ('confirmacao', 'lembrete')" + filtro);
		return (antes == null ? consulta : consulta.param(ts(antes))).update();
	}

	/** Alguma mensagem ao contato deste número foi reservada, e não falhou, desde {@code desde}? (o espaçamento entre duas mensagens ativas) */
	public boolean enviouDesde(long numeroId, Instant desde) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM agenda_envio WHERE numero_id = ? AND reservada_em >= ? AND estado IN ('reservada', 'enviada', 'incerta') "
				+ "AND tipo IN ('confirmacao', 'lembrete', 'oferta_da_espera', 'aprovado', 'expirado'))").params(numeroId, ts(desde)).query(Boolean.class)
				.single();
	}

	public RitmoDoEnvio ritmoDoNumero(long numeroId) {
		return jdbc.sql("SELECT " + ms("proximo_envio_em") + " AS proximo, " + ms("pausado_ate") + " AS pausa FROM agenda_envio_numero WHERE numero_id = ?")
				.param(numeroId)
				.query((rs, i) -> new RitmoDoEnvio(instante(rs, "proximo"), instante(rs, "pausa"))).optional().orElse(new RitmoDoEnvio(null, null));
	}

	/**
	 * Reivindica a vez do número, de uma vez só no banco: grava {@code proximo} como o próximo envio se o número não tinha um marcado para depois de {@code agora}. Verdadeiro só para um dos laços
	 * que chegam juntos; quem perde não envia nada na volta.
	 */
	public boolean reivindicarVezDoNumero(long numeroId, Instant agora, Instant proximo) {
		return jdbc.sql(
				"INSERT INTO agenda_envio_numero (numero_id, proximo_envio_em) VALUES (?, ?) ON CONFLICT(tenant_id, numero_id) DO UPDATE SET proximo_envio_em = EXCLUDED.proximo_envio_em "
						+ "WHERE agenda_envio_numero.proximo_envio_em IS NULL OR agenda_envio_numero.proximo_envio_em <= ? RETURNING numero_id")
				.params(numeroId, ts(proximo), ts(agora)).query(Long.class).optional().isPresent();
	}

	/** Devolve a vez reivindicada que não foi usada (nada saiu): só se o próximo envio ainda é o que esta volta marcou. */
	public void devolverVezDoNumero(long numeroId, Instant proximo) {
		jdbc.sql("UPDATE agenda_envio_numero SET proximo_envio_em = NULL WHERE numero_id = ? AND proximo_envio_em = ?").params(numeroId, ts(proximo)).update();
	}

	/** O desfecho de um envio do número: o próximo envio só depois de {@code proximo}; falha soma, sucesso zera, e {@code pausaApos} falhas seguidas pausam até {@code pausadoAte}. */
	public void registrarDesfechoDoNumero(long numeroId, boolean ok, Instant proximo, int pausaApos, Instant pausadoAte) {
		// Sem linha prévia a mesma regra vale: uma falha com limite de 1 já pausa (e zera a conta)
		boolean pausaJa = !ok && pausaApos <= 1;
		jdbc.sql("INSERT INTO agenda_envio_numero (numero_id, proximo_envio_em, falhas_seguidas, pausado_ate) VALUES (?, ?, ?, ?) "
				+ "ON CONFLICT(tenant_id, numero_id) DO UPDATE SET proximo_envio_em = EXCLUDED.proximo_envio_em, "
				+ "falhas_seguidas = CASE WHEN ? OR agenda_envio_numero.falhas_seguidas + 1 >= ? THEN 0 ELSE agenda_envio_numero.falhas_seguidas + 1 END, "
				+ "pausado_ate = CASE WHEN ? THEN NULL WHEN agenda_envio_numero.falhas_seguidas + 1 >= ? THEN CAST(? AS timestamptz) ELSE agenda_envio_numero.pausado_ate END")
				.params(java.util.Arrays.asList(numeroId, ts(proximo), ok || pausaJa ? 0 : 1, pausaJa ? ts(pausadoAte) : null, ok, pausaApos, ok, pausaApos,
						ts(pausadoAte)))
				.update();
	}

	/** Reserva o aviso do dia ({@code sem_confirmacao}, {@code teto}): verdadeiro se foi esta chamada, falso se o dia já tinha o aviso deste tipo para o número. */
	public boolean reservarAvisoDoDia(long numeroId, java.time.LocalDate dia, String tipo, Instant agora) {
		return jdbc.sql("INSERT INTO agenda_aviso_do_dia (numero_id, dia, tipo, enviado_em) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING")
				.params(numeroId, dia, tipo, ts(agora))
				.update() > 0;
	}

	/** Solta a reserva do aviso do dia (o envio falhou de vez): a próxima volta pode tentar de novo. */
	public void liberarAvisoDoDia(long numeroId, java.time.LocalDate dia, String tipo) {
		jdbc.sql("DELETE FROM agenda_aviso_do_dia WHERE numero_id = ? AND dia = ? AND tipo = ?").params(numeroId, dia, tipo).update();
	}

	// --- retenção e anonimização ---

	public long apagarCompromissosAte(Instant limite) {
		return jdbc.sql("DELETE FROM agenda_compromisso WHERE fim < ?").param(ts(limite)).update();
	}

	public long apagarBloqueiosAte(Instant limite) {
		return jdbc.sql("DELETE FROM agenda_bloqueio WHERE upper(periodo) < ?").param(ts(limite)).update();
	}

	public long apagarEsperasEncerradasAte(Instant limite) {
		return jdbc.sql("DELETE FROM agenda_espera WHERE situacao IN ('atendida', 'expirada', 'saiu') AND criado_em < ?").param(ts(limite)).update();
	}

	public long apagarEnviosSemCompromissoAte(Instant limite) {
		return jdbc.sql("DELETE FROM agenda_envio WHERE compromisso_id IS NULL AND reservada_em < ?").param(ts(limite)).update();
	}

	public int anonimizarCompromissos(long numeroId, @Nullable Long conversaId, List<String> formas) {
		var params = new ArrayList<Object>();
		String filtro = "";
		if (conversaId != null) {
			filtro = "conversa_id = ?";
			params.add(conversaId);
		}
		if (!formas.isEmpty()) {
			String sem = "(conversa_id IS NULL AND contato_telefone IN (" + marcas(formas.size())
					+ ") AND agenda_id IN (SELECT agenda_id FROM agenda_numero WHERE numero_id = ?))";
			filtro = filtro.isEmpty() ? sem : filtro + " OR " + sem;
			params.addAll(formas);
			params.add(numeroId);
		}
		if (filtro.isEmpty()) {
			return 0;
		}
		return jdbc.sql("UPDATE agenda_compromisso SET contato_nome = '(apagado)', contato_telefone = NULL, observacao = '', "
				+ "titulo = CASE WHEN servico_id IS NULL THEN '(apagado)' ELSE titulo END, conversa_id = NULL WHERE " + filtro).params(params).update();
	}
}
