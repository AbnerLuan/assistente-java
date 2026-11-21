package br.com.confirmia.assistente.nucleo;

import java.time.Clock;
import java.time.Duration;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;

/** STUB da spec 18b (D6): o appender que grava o log_servidor. Ainda nao implementado: nao grava nada. */
public class GravadorDeLogs extends AppenderBase<ILoggingEvent> {

	public static final int FILA_MAX = 10_000;
	public static final int TETO_DIARIO = 50_000;
	public static final int MAX_MENSAGEM = 8 * 1024;
	public static final int MAX_TRACEBACK = 32 * 1024;
	public static final String MARCA_CORTE = "… (cortado)";
	public static final int DIAS_RETENCAO = 7;
	public static final int LOTE = 200;
	public static final int TENTATIVAS_POR_LOTE = 3;
	public static final Duration PRAZO_LOGS_NO_DESLIGAMENTO = Duration.ofSeconds(5);

	/** As pausas e o busy_timeout, para os testes nao esperarem os 0,2 s, 0,5 s e 2 s de producao. */
	public record Config(Duration pausaEntreTentativas, Duration pausaTabelaAusente, Duration busyTimeout) {
		public static final Config PADRAO = new Config(Duration.ofMillis(200), Duration.ofMillis(500), Duration.ofSeconds(2));
	}

	public record Contadores(long descartadosFila, long descartadosTeto, long errosDeGravacao) {
	}

	/** @param urlJdbc o banco (conexao propria da thread de gravacao) */
	public GravadorDeLogs(String urlJdbc, MascaraDoRegistro mascara, Clock relogio, Config config) {
	}

	@Override
	protected void append(ILoggingEvent evento) {
		// STUB: nao grava
	}

	public Contadores contadores() {
		return new Contadores(0, 0, 0);
	}

	/** Chamado depois da conferencia do schema (D4): antes disso os itens ficam na fila. */
	public void liberar() {
		throw new UnsupportedOperationException("spec 18b: liberar ainda nao implementado");
	}

	/** Grava o que esta na fila, por ate o prazo; o que sobrar e descartado. */
	public void encerrar(Duration prazo) {
		throw new UnsupportedOperationException("spec 18b: encerrar ainda nao implementado");
	}
}
