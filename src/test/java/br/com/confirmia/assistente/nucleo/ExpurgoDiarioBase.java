package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import br.com.confirmia.assistente.base.teste.TesteBase;
import br.com.confirmia.assistente.logs.infra.RepositorioDeLogs;
import br.com.confirmia.assistente.webhook.infra.BancoDoWebhook;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Base dos testes do expurgo diario (spec 18b, D7). O {@code RelogioDeTeste} fica em 2026-11-21 12:00 e o ciclo e chamado direto
 * ({@code ExpurgoDiario#ciclo}); as linhas sao semeadas por SQL, com a idade em dias contada do relogio de teste.
 *
 * <p>
 * Interfaces de producao esperadas: {@code nucleo/ExpurgoDiario#ciclo()} (publico), {@code BancoDoWebhook#expurgarDedupe()}
 * (publico, devolve {@code Expurgados(eventos, envios)}), {@code logs/RepositorioDeLogs#expurgar()} (devolve quantos) e, no PESSOAL,
 * {@code RepositorioDaCentral#expurgarLembretes()/expurgarRevisoes()}.
 */
abstract class ExpurgoDiarioBase extends TesteBase {

	protected static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	protected static final DateTimeFormatter MILIS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS");

	@Autowired
	protected ExpurgoDiario expurgo;
	@MockitoSpyBean
	protected BancoDoWebhook bancoDoWebhook;
	@MockitoSpyBean
	protected RepositorioDeLogs repositorioDeLogs;

	protected ListAppender<ILoggingEvent> eventos;
	private Logger raiz;
	private Level nivelAntes;

	@BeforeEach
	void prepararOExpurgo() {
		relogio.definir(LocalDateTime.of(2026, 11, 21, 12, 0));
		jdbc.sql("INSERT INTO numero (instancia, apelido, status, principal, ativo, criado_em) VALUES ('teste', 'Principal', "
				+ "'conectado', 1, 1, '2026-10-01T00:00:00')").update();
		eventos = new ListAppender<>();
		eventos.start();
		raiz = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
		nivelAntes = raiz.getLevel();
		raiz.setLevel(Level.INFO);
		raiz.addAppender(eventos);
	}

	@AfterEach
	void soltarOLog() {
		raiz.detachAppender(eventos);
		raiz.setLevel(nivelAntes);
	}

	protected String ha(long dias, DateTimeFormatter formato) {
		return LocalDateTime.now(relogio).minusDays(dias).format(formato);
	}

	protected long numeroId() {
		return jdbc.sql("SELECT id FROM numero WHERE instancia = 'teste'").query(Long.class).single();
	}

	protected void evento(String waMsgId, long dias) {
		jdbc.sql("INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em) VALUES (?, ?, ?)")
				.params(numeroId(), waMsgId, ha(dias, SEGUNDOS)).update();
	}

	protected void enviada(String waMsgId, long dias) {
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, ?, NULL, ?)")
				.params(numeroId(), waMsgId, ha(dias, SEGUNDOS)).update();
	}

	protected void logAntigo(String mensagem, long dias) {
		semear(ha(dias, MILIS), "INFO", "assistente", mensagem);
	}

	protected void lembreteDaCentral(long pendenciaId, long diasMarcado) {
		jdbc.sql("INSERT INTO central_lembrete (pendencia_id, lembrar_em, conversa_id, reservado_em, enviado_em, marcado_em) "
				+ "VALUES (?, 'A', NULL, ?, ?, ?)").params(pendenciaId, ha(diasMarcado, SEGUNDOS), ha(diasMarcado, SEGUNDOS),
						ha(diasMarcado, SEGUNDOS))
				.update();
	}

	protected void revisaoDaCentral(String competencia, long diasMarcado) {
		jdbc.sql("INSERT INTO central_revisao (competencia, gerada_em, conversa_id, reservado_em, enviado_em, marcado_em) "
				+ "VALUES (?, 'G', NULL, ?, ?, ?)").params(competencia, ha(diasMarcado, SEGUNDOS), ha(diasMarcado, SEGUNDOS),
						ha(diasMarcado, SEGUNDOS))
				.update();
	}

	protected List<String> ids(String sql) {
		return jdbc.sql(sql).query(String.class).list();
	}

	protected long contar(String tabela) {
		return jdbc.sql("SELECT count(*) FROM " + tabela).query(Long.class).single();
	}

	/** As mensagens ja formatadas do nivel dado, na ordem. */
	protected List<String> mensagensDoLog(Level nivel) {
		return eventos.list.stream().filter(e -> e.getLevel() == nivel).map(ILoggingEvent::getFormattedMessage).toList();
	}

	protected void assertSemExpurgoDeLixo() {
		assertThat(mensagensDoLog(Level.ERROR)).noneMatch(m -> m.startsWith("Falha no expurgo"));
	}
}
