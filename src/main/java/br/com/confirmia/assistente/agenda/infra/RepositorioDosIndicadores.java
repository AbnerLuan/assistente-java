package br.com.confirmia.assistente.agenda.infra;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.Indicadores.PorOrigem;
import br.com.confirmia.assistente.agenda.Recurso;
import br.com.confirmia.assistente.agenda.domain.Intervalo;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O SQL dos indicadores da agenda (AG8): só leitura de {@code agenda_evento}, {@code agenda_compromisso}, {@code agenda_ocupacao} e dos recursos, no período dado em instantes {@code [de, ate)}.
 * O cliente vem da conexão (RLS), como no {@link RepositorioDaAgenda}.
 */
@Component
@NoPerfilAtendimento
public class RepositorioDosIndicadores {

	/** Um marcado pela IA: o número da conversa (nulo se o compromisso perdeu a conversa) e o momento em que a IA marcou (o {@code criado}, ou o {@code aprovado} do pendente). */
	public record MarcadoPelaIa(@Nullable Long numeroId, Instant em) {
	}

	/** Quantos compromissos pedidos e quantos confirmados antes do início. */
	public record Confirmacoes(long pedidas, long confirmadas) {
	}

	/** Atendidos, faltas e passados sem registro. */
	public record SituacoesDosPassados(long atendidos, long faltas, long semRegistro) {
	}

	private final JdbcClient jdbc;

	public RepositorioDosIndicadores(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	private static java.time.OffsetDateTime ts(Instant instante) {
		return RepositorioDaAgenda.ts(instante);
	}

	private static String ms(String coluna) {
		return String.format("(extract(epoch from %s) * 1000)::bigint", coluna);
	}

	/** Os eventos de um tipo no período, por quem fez (a origem do evento). */
	public PorOrigem eventosPorOrigem(long agendaId, String tipo, Instant de, Instant ate) {
		long[] contagem = new long[3];
		jdbc.sql("SELECT e.origem, count(*) AS quantos FROM agenda_evento e JOIN agenda_compromisso c ON c.id = e.compromisso_id "
				+ "WHERE c.agenda_id = ? AND e.tipo = ? AND e.em >= ? AND e.em < ? GROUP BY e.origem").params(agendaId, tipo, ts(de), ts(ate)).query(rs -> {
					switch (rs.getString("origem")) {
						case "ia" -> contagem[0] = rs.getLong("quantos");
						case "painel" -> contagem[1] = rs.getLong("quantos");
						case "grupo" -> contagem[2] = rs.getLong("quantos");
						default -> {
							// 'sistema' não é quem marca, remarca nem cancela: fica fora das três origens
						}
					}
				});
		return new PorOrigem(contagem[0], contagem[1], contagem[2]);
	}

	/** Quantos eventos de um tipo houve no período, de qualquer origem. */
	public long eventos(long agendaId, String tipo, Instant de, Instant ate) {
		return jdbc.sql(
				"SELECT count(*) FROM agenda_evento e JOIN agenda_compromisso c ON c.id = e.compromisso_id WHERE c.agenda_id = ? AND e.tipo = ? AND e.em >= ? AND e.em < ?")
				.params(agendaId, tipo, ts(de), ts(ate)).query(Long.class).single();
	}

	/**
	 * Os compromissos que a IA marcou no período: o {@code criado} dela (menos o do que nasceu pendente: o que depois foi aprovado ou expirou, e o que ainda está pendente) e o
	 * {@code aprovado} de compromisso da IA (pelo momento da aprovação, de quem for). O que nasceu pendente (o {@code criado} leva {@code de_inicio}) só conta pelo {@code aprovado}: o pendente recusado pela equipe não conta.
	 */
	public List<MarcadoPelaIa> marcadosPelaIa(long agendaId, Instant de, Instant ate) {
		return jdbc
				.sql("""
						SELECT cv.numero_id, %s AS em_ms FROM (
						  SELECT e.compromisso_id, e.em FROM agenda_evento e JOIN agenda_compromisso c ON c.id = e.compromisso_id
						   WHERE c.agenda_id = ? AND e.tipo = 'criado' AND e.origem = 'ia' AND c.origem = 'ia' AND e.em >= ? AND e.em < ? AND c.situacao <> 'pendente' AND e.de_inicio IS NULL
						     AND NOT EXISTS (SELECT 1 FROM agenda_evento x WHERE x.compromisso_id = c.id AND x.tipo IN ('aprovado', 'expirado'))
						  UNION ALL
						  SELECT e.compromisso_id, e.em FROM agenda_evento e JOIN agenda_compromisso c ON c.id = e.compromisso_id
						   WHERE c.agenda_id = ? AND e.tipo = 'aprovado' AND c.origem = 'ia' AND e.em >= ? AND e.em < ?
						) t JOIN agenda_compromisso c ON c.id = t.compromisso_id LEFT JOIN conversa cv ON cv.id = c.conversa_id
						"""
						.formatted(ms("t.em")))
				.params(agendaId, ts(de), ts(ate), agendaId, ts(de), ts(ate)).query((rs, i) -> {
					long numero = rs.getLong("numero_id");
					return new MarcadoPelaIa(rs.wasNull() ? null : numero, Instant.ofEpochMilli(rs.getLong("em_ms")));
				}).list();
	}

	/** Os marcados de painel e de grupo no período: o {@code criado} deles. */
	public PorOrigem marcadosDaEquipe(long agendaId, Instant de, Instant ate) {
		PorOrigem todos = eventosPorOrigem(agendaId, "criado", de, ate);
		return new PorOrigem(0, todos.painel(), todos.grupo());
	}

	/** Os compromissos com início no período que receberam a confirmação, e os que confirmaram antes do início. */
	public Confirmacoes confirmacoes(long agendaId, Instant de, Instant ate) {
		return jdbc
				.sql("""
						SELECT count(*) AS pedidas,
						       count(*) FILTER (WHERE EXISTS (SELECT 1 FROM agenda_evento k WHERE k.compromisso_id = c.id AND k.tipo = 'confirmado' AND k.em < c.inicio)) AS confirmadas
						  FROM agenda_compromisso c
						 WHERE c.agenda_id = ? AND c.inicio >= ? AND c.inicio < ?
						   AND EXISTS (SELECT 1 FROM agenda_evento p WHERE p.compromisso_id = c.id AND p.tipo = 'confirmacao_pedida')
						""")
				.params(agendaId, ts(de), ts(ate)).query((rs, i) -> new Confirmacoes(rs.getLong("pedidas"), rs.getLong("confirmadas"))).single();
	}

	/** Os atendidos e as faltas dos compromissos com início no período, e os já terminados que seguem marcados ou confirmados (nem um nem outro). */
	public SituacoesDosPassados situacoesDosPassados(long agendaId, Instant de, Instant ate, Instant agora) {
		return jdbc.sql("""
				SELECT count(*) FILTER (WHERE situacao = 'atendido') AS atendidos,
				       count(*) FILTER (WHERE situacao = 'faltou') AS faltas,
				       count(*) FILTER (WHERE situacao IN ('marcado', 'confirmado') AND fim <= ?) AS sem_registro
				  FROM agenda_compromisso WHERE agenda_id = ? AND inicio >= ? AND inicio < ?
				""").params(ts(agora), agendaId, ts(de), ts(ate))
				.query((rs, i) -> new SituacoesDosPassados(rs.getLong("atendidos"), rs.getLong("faltas"), rs.getLong("sem_registro"))).single();
	}

	/** Alinhado ao indicador da AG6 ({@code RepositorioDaEspera.recuperadosPelaEspera}): só a oferta que virou marcado (evento {@code aprovado} depois, por id, do {@code oferta_da_espera}) e ainda de pé. */
	public long recuperadosPelaEspera(long agendaId, Instant de, Instant ate) {
		return jdbc.sql("""
				SELECT count(DISTINCT c.id) FROM agenda_evento a JOIN agenda_compromisso c ON c.id = a.compromisso_id
				 WHERE c.agenda_id = ? AND a.tipo = 'aprovado' AND a.em >= ? AND a.em < ? AND c.situacao IN ('marcado', 'confirmado', 'atendido', 'faltou')
				   AND EXISTS (SELECT 1 FROM agenda_evento o WHERE o.compromisso_id = c.id AND o.tipo = 'oferta_da_espera' AND a.id > o.id)
				""").params(agendaId, ts(de), ts(ate)).query(Long.class).single();
	}

	/** Os profissionais da agenda (ativos ou não), por ordem. */
	public List<Recurso> profissionais(long agendaId) {
		return jdbc.sql(
				"SELECT id, nome, expediente_json::text AS expediente, ordem, ativo FROM agenda_recurso WHERE agenda_id = ? AND tipo = 'profissional' ORDER BY ordem, id")
				.param(agendaId)
				.query((rs, i) -> new Recurso(rs.getLong("id"), agendaId, br.com.confirmia.assistente.agenda.Tipo.PROFISSIONAL, rs.getString("nome"),
						rs.getString("expediente"), rs.getInt("ordem"), rs.getBoolean("ativo")))
				.list();
	}

	/** As ocupações dos compromissos não cancelados que tocam o período, de cada profissional da agenda, no mesmo recurso (o corte ao período é de quem calcula). */
	public java.util.Map<Long, List<Intervalo>> ocupacoesDosProfissionais(long agendaId, Instant de, Instant ate) {
		var porRecurso = new java.util.LinkedHashMap<Long, List<Intervalo>>();
		jdbc.sql("SELECT o.recurso_id, " + ms("lower(o.periodo)") + " AS ini, " + ms("upper(o.periodo)") + " AS fim FROM agenda_ocupacao o "
				+ "JOIN agenda_compromisso c ON c.id = o.compromisso_id JOIN agenda_recurso r ON r.id = o.recurso_id "
				+ "WHERE c.agenda_id = ? AND r.tipo = 'profissional' AND c.situacao <> 'cancelado' AND o.periodo && tstzrange(?, ?, '[)')")
				.params(agendaId, ts(de), ts(ate)).query(rs -> {
					porRecurso.computeIfAbsent(rs.getLong("recurso_id"), k -> new ArrayList<>())
							.add(new Intervalo(Instant.ofEpochMilli(rs.getLong("ini")), Instant.ofEpochMilli(rs.getLong("fim"))));
				});
		return porRecurso;
	}

	/** Algum evento da agenda no período? */
	public boolean temEvento(long agendaId, Instant de, Instant ate) {
		return jdbc.sql(
				"SELECT EXISTS (SELECT 1 FROM agenda_evento e JOIN agenda_compromisso c ON c.id = e.compromisso_id WHERE c.agenda_id = ? AND e.em >= ? AND e.em < ?)")
				.params(agendaId, ts(de), ts(ate)).query(Boolean.class).single();
	}

	/** Os envios ativos reservados no período, por tipo e estado (fora a resposta à mensagem do contato e o marcador de efeitos aplicados). */
	public List<br.com.confirmia.assistente.agenda.IndicadoresDaAgenda.EnvioDoPeriodo> enviosAtivos(Instant de, Instant ate) {
		return jdbc.sql("SELECT tipo, estado, count(*) AS quantos FROM agenda_envio WHERE reservada_em >= ? AND reservada_em < ? "
				+ "AND tipo NOT IN ('resposta_da_agenda', 'efeitos_aplicados') GROUP BY tipo, estado ORDER BY tipo, estado").params(ts(de), ts(ate))
				.query((rs, i) -> new br.com.confirmia.assistente.agenda.IndicadoresDaAgenda.EnvioDoPeriodo(rs.getString("tipo"), rs.getString("estado"),
						rs.getLong("quantos")))
				.list();
	}
}
