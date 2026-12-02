package br.com.confirmia.assistente.agenda.infra;

import static br.com.confirmia.assistente.agenda.infra.RepositorioDaAgenda.ts;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.Entrada;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.SituacaoDaEspera;
import br.com.confirmia.assistente.agenda.Vaga;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Todo o SQL da lista de espera (AG6): as entradas, a fila de vagas e a reserva do envio da oferta. O cliente vem da conexão (RLS e DEFAULT da coluna): nenhum SQL daqui cita o cliente. Instantes
 * entram como OffsetDateTime UTC e saem como milissegundos desde a época, como no {@link RepositorioDaAgenda}.
 */
@Component
@NoPerfilAtendimento
public class RepositorioDaEspera {

	/** O prefixo da chave de idempotência do pendente de uma oferta: {@code espera:<espera_id>:<início>}. */
	public static final String PREFIXO_DA_OFERTA = br.com.confirmia.assistente.agenda.ListaDeEspera.PREFIXO_DA_OFERTA;

	private static final String ENTRADA = "SELECT e.id, e.agenda_id, e.conversa_id, COALESCE(NULLIF(btrim(c.apelido), ''), substring(c.jid from '^[0-9]+'), 'Contato') AS contato, "
			+ "e.servico_id, s.nome AS servico, e.recurso_id, r.nome AS recurso, e.preferencia_json::text AS preferencia, to_char(e.valido_ate, 'YYYY-MM-DD') AS valido_ate, e.situacao, "
			+ ms("e.ofertado_inicio") + " AS of_ini, " + ms("e.ofertado_ate") + " AS of_ate, e.compromisso_id, e.origem, " + ms("e.criado_em") + " AS criado "
			+ "FROM agenda_espera e JOIN conversa c ON c.id = e.conversa_id JOIN agenda_servico s ON s.id = e.servico_id AND s.agenda_id = e.agenda_id "
			+ "LEFT JOIN agenda_recurso r ON r.id = e.recurso_id AND r.agenda_id = e.agenda_id ";

	private final JdbcClient jdbc;

	public RepositorioDaEspera(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	private static String ms(String coluna) {
		return String.format("(extract(epoch from %s) * 1000)::bigint", coluna);
	}

	private static @Nullable Instant instante(ResultSet rs, String coluna) throws SQLException {
		long valor = rs.getLong(coluna);
		return rs.wasNull() ? null : Instant.ofEpochMilli(valor);
	}

	private static @Nullable Long longo(ResultSet rs, String coluna) throws SQLException {
		long valor = rs.getLong(coluna);
		return rs.wasNull() ? null : valor;
	}

	private static Entrada entrada(ResultSet rs) throws SQLException {
		var preferencia = PreferenciaEmJson.ler(rs.getString("preferencia"));
		return new Entrada(rs.getLong("id"), rs.getLong("agenda_id"), rs.getLong("conversa_id"), rs.getString("contato"), rs.getLong("servico_id"),
				rs.getString("servico"), longo(rs, "recurso_id"), rs.getString("recurso"), preferencia.dias(), preferencia.periodos(), preferencia.descricao(),
				LocalDate.parse(rs.getString("valido_ate")), SituacaoDaEspera.de(rs.getString("situacao")), instante(rs, "of_ini"), instante(rs, "of_ate"),
				longo(rs, "compromisso_id"), Origem.de(rs.getString("origem")), Instant.ofEpochMilli(rs.getLong("criado")));
	}

	// --- as entradas ---

	public long inserirEntrada(long agendaId, long conversaId, long servicoId, @Nullable Long recursoId, String preferenciaJson, LocalDate validoAte,
			Origem origem,
			Instant agora) {
		return jdbc.sql("INSERT INTO agenda_espera (agenda_id, conversa_id, servico_id, recurso_id, preferencia_json, valido_ate, origem, criado_em) "
				+ "VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?) RETURNING id")
				.params(Arrays.asList(agendaId, conversaId, servicoId, recursoId, preferenciaJson, validoAte, origem.valor(), ts(agora))).query(Long.class)
				.single();
	}

	public Optional<Entrada> entrada(long id) {
		return jdbc.sql(ENTRADA + "WHERE e.id = ?").param(id).query((rs, i) -> entrada(rs)).optional();
	}

	public Optional<Entrada> entradaAbertaDaConversa(long conversaId, long servicoId) {
		return jdbc.sql(ENTRADA + "WHERE e.conversa_id = ? AND e.servico_id = ? AND e.situacao IN ('ativa', 'ofertada')").params(conversaId, servicoId)
				.query((rs, i) -> entrada(rs)).optional();
	}

	/** As entradas ativas e ofertadas da agenda, na ordem de chegada. */
	public List<Entrada> entradasAbertas(long agendaId) {
		return jdbc.sql(ENTRADA + "WHERE e.agenda_id = ? AND e.situacao IN ('ativa', 'ofertada') ORDER BY e.criado_em, e.id").param(agendaId)
				.query((rs, i) -> entrada(rs)).list();
	}

	/** As candidatas a uma oferta: ativas e dentro da validade, na ordem de chegada (DG6.3). */
	public List<Entrada> candidatas(long agendaId, LocalDate hoje) {
		return jdbc.sql(ENTRADA + "WHERE e.agenda_id = ? AND e.situacao = 'ativa' AND e.valido_ate >= ? ORDER BY e.criado_em, e.id").params(agendaId, hoje)
				.query((rs, i) -> entrada(rs)).list();
	}

	/** A conversa já tem compromisso futuro (não cancelado) do serviço? */
	public boolean temFuturoDoServico(long conversaId, long servicoId, Instant agora) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM agenda_compromisso WHERE conversa_id = ? AND servico_id = ? AND inicio > ? AND situacao <> 'cancelado')")
				.params(conversaId, servicoId, ts(agora)).query(Boolean.class).single();
	}

	/** Encerra a entrada aberta com a situação dada ({@code atendida}, {@code expirada} ou {@code saiu}); falso se já estava encerrada. */
	public boolean encerrar(long esperaId, SituacaoDaEspera situacao) {
		return jdbc.sql("UPDATE agenda_espera SET situacao = ?, ofertado_inicio = NULL, ofertado_ate = NULL WHERE id = ? AND situacao IN ('ativa', 'ofertada')")
				.params(situacao.valor(), esperaId).update() > 0;
	}

	/** Reivindica a entrada para a oferta (ativa para ofertada): só uma chamada leva, a que o banco atender primeiro. */
	public boolean reivindicar(long esperaId, Instant inicio, Instant ate) {
		return jdbc.sql(
				"UPDATE agenda_espera SET situacao = 'ofertada', ofertado_inicio = ?, ofertado_ate = ?, compromisso_id = NULL WHERE id = ? AND situacao = 'ativa'")
				.params(ts(inicio), ts(ate), esperaId).update() > 0;
	}

	/** Desfaz a reivindicação que não chegou a gerar o pendente. */
	public void liberarReivindicacao(long esperaId) {
		jdbc.sql(
				"UPDATE agenda_espera SET situacao = 'ativa', ofertado_inicio = NULL, ofertado_ate = NULL WHERE id = ? AND situacao = 'ofertada' AND compromisso_id IS NULL")
				.param(esperaId).update();
	}

	public void ligarOferta(long esperaId, long compromissoId) {
		jdbc.sql("UPDATE agenda_espera SET compromisso_id = ? WHERE id = ? AND situacao = 'ofertada'").params(compromissoId, esperaId).update();
	}

	/** O "sim" em modo sugere: o pendente passa a valer pelo prazo da agenda e a entrada acompanha. */
	public void prolongarOferta(long esperaId, Instant ate) {
		jdbc.sql("UPDATE agenda_espera SET ofertado_ate = ? WHERE id = ? AND situacao = 'ofertada'").params(ts(ate), esperaId).update();
	}

	/** A oferta acabou sem virar marcado: a entrada volta a ativa. */
	public boolean voltarAAtiva(long esperaId) {
		return jdbc.sql(
				"UPDATE agenda_espera SET situacao = 'ativa', ofertado_inicio = NULL, ofertado_ate = NULL, compromisso_id = NULL WHERE id = ? AND situacao = 'ofertada'")
				.param(esperaId).update() > 0;
	}

	public int vencer(LocalDate hoje) {
		return jdbc.sql("UPDATE agenda_espera SET situacao = 'expirada' WHERE situacao = 'ativa' AND valido_ate < ?").param(hoje).update();
	}

	/** Há entrada ativa ou ofertada? Uma tabela só: a pergunta barata que decide se vale conferir as entradas depois de um evento. */
	public boolean haEntradaAberta() {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM agenda_espera WHERE situacao IN ('ativa', 'ofertada'))").query(Boolean.class).single();
	}

	// --- a conferência (reconciliação) ---

	/** Ofertadas cujo pendente foi cancelado ou expirou (recusa, vencimento): voltam a ativa. */
	public int voltarAsComOfertaCancelada() {
		return jdbc.sql(
				"UPDATE agenda_espera e SET situacao = 'ativa', ofertado_inicio = NULL, ofertado_ate = NULL, compromisso_id = NULL WHERE e.situacao = 'ofertada' "
						+ "AND e.compromisso_id IS NOT NULL AND EXISTS (SELECT 1 FROM agenda_compromisso c WHERE c.id = e.compromisso_id AND c.situacao IN ('cancelado', 'expirado'))")
				.update();
	}

	/** Ofertadas cujo compromisso já foi marcado (aprovado, confirmado, atendido ou faltou): atendidas. */
	public int atenderAsComOfertaMarcada() {
		return jdbc.sql("UPDATE agenda_espera e SET situacao = 'atendida', ofertado_inicio = NULL, ofertado_ate = NULL WHERE e.situacao = 'ofertada' "
				+ "AND e.compromisso_id IS NOT NULL AND EXISTS (SELECT 1 FROM agenda_compromisso c WHERE c.id = e.compromisso_id "
				+ "AND c.situacao IN ('marcado', 'confirmado', 'atendido', 'faltou'))").update();
	}

	/** Ofertadas sem pendente (a queda entre a reivindicação e a marcação) cuja oferta já venceu: voltam a ativa. */
	public int voltarAsSemPendenteVencidas(Instant agora) {
		return jdbc.sql(
				"UPDATE agenda_espera SET situacao = 'ativa', ofertado_inicio = NULL, ofertado_ate = NULL WHERE situacao = 'ofertada' AND compromisso_id IS NULL "
						+ "AND ofertado_ate < ?")
				.param(ts(agora)).update();
	}

	/**
	 * Entradas abertas que a conversa atendeu por outro caminho: compromisso do mesmo serviço, não cancelado, que não é a própria oferta, criado depois de a entrada entrar e ainda marcado,
	 * confirmado ou atendido.
	 */
	public int atenderAsMarcadasPorOutroCaminho() {
		return jdbc
				.sql("UPDATE agenda_espera e SET situacao = 'atendida', ofertado_inicio = NULL, ofertado_ate = NULL WHERE e.situacao IN ('ativa', 'ofertada') "
						+ "AND EXISTS (SELECT 1 FROM agenda_compromisso c WHERE c.conversa_id = e.conversa_id AND c.servico_id = e.servico_id "
						+ "AND c.situacao IN ('marcado', 'confirmado', 'atendido') AND c.criado_em >= e.criado_em AND c.id IS DISTINCT FROM e.compromisso_id)")
				.update();
	}

	/** As ofertas cujo envio nunca foi reservado e que nasceram antes de {@code antes}: o pendente segura o horário sem mensagem. Devolve {@code (espera, compromisso)}. */
	public List<long[]> ofertasSemEnvio(Instant antes) {
		return jdbc.sql("SELECT e.id, e.compromisso_id FROM agenda_espera e WHERE e.situacao = 'ofertada' AND e.compromisso_id IS NOT NULL "
				+ "AND EXISTS (SELECT 1 FROM agenda_compromisso c WHERE c.id = e.compromisso_id AND c.situacao = 'pendente' AND c.criado_em < ?) "
				+ "AND NOT EXISTS (SELECT 1 FROM agenda_envio v WHERE v.espera_id = e.id AND v.tipo = 'oferta_da_espera' AND v.referencia_inicio = e.ofertado_inicio)")
				.param(ts(antes)).query((rs, i) -> new long[]{rs.getLong(1), rs.getLong(2)}).list();
	}

	// --- as vagas ---

	/** Grava a vaga (a abertura de um horário) na fila. */
	public long inserirVaga(long agendaId, List<Long> recursoIds, Instant inicio, Instant fim, String motivo, Instant agora) {
		return jdbc.sql(
				"INSERT INTO agenda_vaga (agenda_id, recurso_ids, periodo, motivo, criada_em) VALUES (?, CAST(? AS bigint[]), tstzrange(?, ?, '[)'), ?, ?) RETURNING id")
				.params(agendaId, "{" + String.join(",", recursoIds.stream().map(String::valueOf).toList()) + "}", ts(inicio), ts(fim), motivo, ts(agora))
				.query(Long.class).single();
	}

	private static Vaga vaga(ResultSet rs) throws SQLException {
		Long[] recursos = (Long[]) rs.getArray("recurso_ids").getArray();
		return new Vaga(rs.getLong("id"), rs.getLong("agenda_id"), Arrays.asList(recursos), Instant.ofEpochMilli(rs.getLong("ini")),
				Instant.ofEpochMilli(rs.getLong("fim")), rs.getString("motivo"));
	}

	private static final String VAGA = "SELECT id, agenda_id, recurso_ids, " + ms("lower(periodo)") + " AS ini, " + ms("upper(periodo)")
			+ " AS fim, motivo FROM agenda_vaga ";

	public List<Vaga> vagasPendentes(int limite) {
		return jdbc.sql(VAGA + "WHERE processada_em IS NULL ORDER BY id LIMIT ?").param(limite).query((rs, i) -> vaga(rs)).list();
	}

	/** A vaga se ainda não foi processada. */
	public Optional<Vaga> vagaPendente(long id) {
		return jdbc.sql(VAGA + "WHERE id = ? AND processada_em IS NULL").param(id).query((rs, i) -> vaga(rs)).optional();
	}

	public void marcarVagaProcessada(long id, Instant agora) {
		jdbc.sql("UPDATE agenda_vaga SET processada_em = ? WHERE id = ? AND processada_em IS NULL").params(ts(agora), id).update();
	}

	/** As vagas pendentes viram processadas (a lista foi desligada: ninguém mais as oferta), para a retenção limpar. */
	public int descartarVagasPendentes(Instant agora) {
		return jdbc.sql("UPDATE agenda_vaga SET processada_em = ? WHERE processada_em IS NULL").param(ts(agora)).update();
	}

	// --- o envio da oferta (agenda_envio) ---

	/** Reserva a mensagem da oferta {@code (entrada, 'oferta_da_espera', início)}: o id se foi esta chamada, vazio se já estava (nunca se reenvia, garantia 6). */
	public Optional<Long> reservarEnvioDaOferta(long esperaId, long numeroId, Instant inicio, Instant agora) {
		return jdbc.sql(
				"INSERT INTO agenda_envio (numero_id, espera_id, tipo, referencia_inicio, reservada_em, estado) VALUES (?, ?, 'oferta_da_espera', ?, ?, 'reservada') "
						+ "ON CONFLICT DO NOTHING RETURNING id")
				.params(numeroId, esperaId, ts(inicio), ts(agora)).query(Long.class).optional();
	}

	/** A oferta para este início já foi reservada (enviada, incerta ou o que for)? A pessoa que não respondeu não recebe o mesmo início de novo. */
	public boolean ofertaJaReservada(long esperaId, Instant inicio) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM agenda_envio WHERE espera_id = ? AND tipo = 'oferta_da_espera' AND referencia_inicio = ?)")
				.params(esperaId, ts(inicio)).query(Boolean.class).single();
	}

	public void concluirEnvioDaOferta(long reservaId, String estado, @Nullable String waMsgId, Instant agora) {
		jdbc.sql(
				"UPDATE agenda_envio SET estado = ?, enviada_em = CASE WHEN ? = 'enviada' THEN CAST(? AS timestamptz) ELSE NULL END, wa_msg_id = ? WHERE id = ?")
				.params(Arrays.asList(estado, estado, ts(agora), waMsgId, reservaId)).update();
	}

	/** As reservas da oferta ainda {@code reservada} e mais velhas que {@code antes} (o processo caiu depois da reserva) viram {@code incerta}: nunca se reenvia. */
	public int marcarOfertasIncertas(@Nullable Instant antes) {
		var consulta = jdbc.sql("UPDATE agenda_envio SET estado = 'incerta' WHERE estado = 'reservada' AND tipo = 'oferta_da_espera'"
				+ (antes == null ? "" : " AND reservada_em < ?"));
		return (antes == null ? consulta : consulta.param(ts(antes))).update();
	}

	// --- o indicador (DG6.10) ---

	/** Os compromissos que nasceram da oferta da lista de espera e viraram marcado (evento {@code aprovado} depois do {@code oferta_da_espera}) no período, e ainda valem. */
	public int recuperadosPelaEspera(Instant de, Instant ate) {
		return jdbc.sql("SELECT count(DISTINCT c.id) FROM agenda_compromisso c JOIN agenda_evento o ON o.compromisso_id = c.id AND o.tipo = 'oferta_da_espera' "
				+ "JOIN agenda_evento a ON a.compromisso_id = c.id AND a.tipo = 'aprovado' AND a.id > o.id "
				+ "WHERE c.situacao IN ('marcado', 'confirmado', 'atendido', 'faltou') AND a.em >= ? AND a.em < ?").params(ts(de), ts(ate)).query(Integer.class)
				.single();
	}

	/** As ofertas da conversa e até quando cada pendente vale (ofertado_ate da entrada). */
	public Map<Long, Instant> ofertasDaConversa(long conversaId) {
		var mapa = new java.util.HashMap<Long, Instant>();
		jdbc.sql("SELECT e.compromisso_id AS id, " + ms("e.ofertado_ate") + " AS ate FROM agenda_espera e JOIN agenda_compromisso c ON c.id = e.compromisso_id "
				+ "WHERE e.conversa_id = ? AND e.situacao = 'ofertada' AND c.situacao = 'pendente'").param(conversaId)
				.query((rs, i) -> mapa.put(rs.getLong("id"), Instant.ofEpochMilli(rs.getLong("ate")))).list();
		return mapa;
	}
}
