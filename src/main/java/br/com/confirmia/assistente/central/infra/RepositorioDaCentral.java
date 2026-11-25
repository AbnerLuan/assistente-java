package br.com.confirmia.assistente.central.infra;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

import org.springframework.context.annotation.Conditional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.SoNoPerfil;

/**
 * As reservas dos envios que a Central dispara (db.py:770-868): {@code central_lembrete} e {@code central_revisao}, tabelas que o
 * Python criou (o Java não cria nem altera tabela). Cada consulta é a do Python, inclusive o {@code ON CONFLICT DO NOTHING}, o
 * {@code DELETE ... AND enviado_em IS NULL} e o {@code coalesce(marcado_em, ?)}. A hora é a do {@link Clock}, em segundos, como o
 * {@code db.agora()}. A reserva guarda o {@code conversa_id}, mas a chave dela não depende da conversa.
 */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
public class RepositorioDaCentral {

	static final int DIAS_CENTRAL_LEMBRETE = 90;
	static final int DIAS_CENTRAL_REVISAO = 400;
	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	/** A linha da reserva: o que o desfecho precisa saber dela. */
	public record Reserva(String reservadoEm, String enviadoEm, String marcadoEm) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;

	public RepositorioDaCentral(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** O {@code db.agora()}: hora local, em segundos. */
	public String agora() {
		return formatar(LocalDateTime.now(relogio));
	}

	/** O {@code _ha}: o instante de {@code segundos} atrás, no mesmo formato (a comparação é de texto, como no Python). */
	public String ha(long segundos) {
		return formatar(LocalDateTime.now(relogio).minusSeconds(segundos));
	}

	private static String formatar(LocalDateTime momento) {
		return momento.truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS);
	}

	// --- lembretes das pendências (spec 19) ---

	public Reserva lembrete(Object pendenciaId, String lembrarEm) {
		return jdbc.sql("SELECT reservado_em, enviado_em, marcado_em FROM central_lembrete WHERE pendencia_id = ? AND lembrar_em = ?")
				.params(pendenciaId, lembrarEm).query((rs, i) -> new Reserva(rs.getString("reservado_em"), rs.getString("enviado_em"),
						rs.getString("marcado_em")))
				.optional().orElse(null);
	}

	/** True se a reserva é nova. Um único INSERT: o mesmo lembrete nunca é reservado duas vezes. */
	public boolean reservarLembrete(long pendenciaId, String lembrarEm, long conversaId) {
		return jdbc.sql("INSERT INTO central_lembrete (pendencia_id, lembrar_em, conversa_id, reservado_em) VALUES (?, ?, ?, ?) "
				+ "ON CONFLICT(tenant_id, pendencia_id, lembrar_em) DO NOTHING")
				.params(pendenciaId, lembrarEm, conversaId, agora()).update() > 0;
	}

	/** Desfaz a reserva de um envio que não saiu, para a próxima volta tentar de novo. */
	public void liberarLembrete(long pendenciaId, String lembrarEm) {
		jdbc.sql("DELETE FROM central_lembrete WHERE pendencia_id = ? AND lembrar_em = ? AND enviado_em IS NULL")
				.params(pendenciaId, lembrarEm).update();
	}

	public void marcarLembreteEnviado(long pendenciaId, String lembrarEm) {
		jdbc.sql("UPDATE central_lembrete SET enviado_em = ? WHERE pendencia_id = ? AND lembrar_em = ?")
				.params(agora(), pendenciaId, lembrarEm).update();
	}

	public void marcarLembreteNaCentral(long pendenciaId, String lembrarEm) {
		jdbc.sql("UPDATE central_lembrete SET marcado_em = coalesce(marcado_em, ?) WHERE pendencia_id = ? AND lembrar_em = ?")
				.params(agora(), pendenciaId, lembrarEm).update();
	}

	public int lembretesReservadosDesde(String desde) {
		return jdbc.sql("SELECT count(*) FROM central_lembrete WHERE reservado_em >= ?").param(desde).query(Integer.class).single();
	}

	/** Apaga as reservas marcadas na Central há mais de 90 dias. Devolve quantas. */
	public int expurgarLembretes() {
		return jdbc.sql("DELETE FROM central_lembrete WHERE marcado_em < ?")
				.param(formatar(LocalDateTime.now(relogio).minusDays(DIAS_CENTRAL_LEMBRETE))).update();
	}

	// --- revisões do mês (spec 34) ---

	public Reserva revisao(String competencia, String geradaEm) {
		return jdbc.sql("SELECT reservado_em, enviado_em, marcado_em FROM central_revisao WHERE competencia = ? AND gerada_em = ?")
				.params(competencia, geradaEm).query((rs, i) -> new Reserva(rs.getString("reservado_em"), rs.getString("enviado_em"),
						rs.getString("marcado_em")))
				.optional().orElse(null);
	}

	/** True se a reserva é nova. Um único INSERT: a mesma geração nunca é reservada duas vezes. */
	public boolean reservarRevisao(String competencia, String geradaEm, long conversaId) {
		return jdbc.sql("INSERT INTO central_revisao (competencia, gerada_em, conversa_id, reservado_em) VALUES (?, ?, ?, ?) "
				+ "ON CONFLICT(tenant_id, competencia, gerada_em) DO NOTHING")
				.params(competencia, geradaEm, conversaId, agora()).update() > 0;
	}

	public void liberarRevisao(String competencia, String geradaEm) {
		jdbc.sql("DELETE FROM central_revisao WHERE competencia = ? AND gerada_em = ? AND enviado_em IS NULL")
				.params(competencia, geradaEm).update();
	}

	public void marcarRevisaoEnviada(String competencia, String geradaEm) {
		jdbc.sql("UPDATE central_revisao SET enviado_em = ? WHERE competencia = ? AND gerada_em = ?")
				.params(agora(), competencia, geradaEm).update();
	}

	public void marcarRevisaoNaCentral(String competencia, String geradaEm) {
		jdbc.sql("UPDATE central_revisao SET marcado_em = coalesce(marcado_em, ?) WHERE competencia = ? AND gerada_em = ?")
				.params(agora(), competencia, geradaEm).update();
	}

	/** Apaga as reservas marcadas na Central há mais de 400 dias. Devolve quantas. */
	public int expurgarRevisoes() {
		return jdbc.sql("DELETE FROM central_revisao WHERE marcado_em < ?")
				.param(formatar(LocalDateTime.now(relogio).minusDays(DIAS_CENTRAL_REVISAO))).update();
	}
}
