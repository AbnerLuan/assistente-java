package br.com.confirmia.assistente.nucleo;

import java.time.Clock;

import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.sqlite.SQLiteDataSource;

import br.com.confirmia.assistente.base.config.PrazosDoDesligamento;
import br.com.confirmia.assistente.base.tempo.Monotonico;
import br.com.confirmia.assistente.numeros.evolution.WebhookDosNumeros;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;

/**
 * Liga o {@link GravadorDeLogs} no logger raiz (spec 18b, D6) e o desliga por último no desligamento, com até 5 s para esvaziar a
 * fila (D9). Só existe com {@code assistente.registro.gravar=true}, que o application.properties de produção traz e os testes não.
 * A conferência do schema já rodou (um BeanFactoryPostProcessor), então o gravador sai liberado. Os tokens de webhook dos números
 * são recarregados por uma conexão própria, nunca pelo pool de uma conexão só: logar dentro de uma transação não pode esperá-lo.
 */
@Component
@ConditionalOnProperty(name = "assistente.registro.gravar", havingValue = "true")
class RegistroDoServidor implements SmartLifecycle {

	private final GravadorDeLogs gravador;
	private final Logger raiz;
	private volatile boolean ligado;

	RegistroDoServidor(Environment ambiente, WebhookDosNumeros webhook, Clock relogio, Monotonico monotonico) {
		String url = ambiente.getRequiredProperty("spring.datasource.url");
		var dados = new SQLiteDataSource();
		dados.setUrl(url);
		dados.setReadOnly(true);
		var mascara = new MascaraDoRegistro(System.getenv(), webhook::token, monotonico);
		mascara.recarregarTokens(JdbcClient.create(dados));
		this.gravador = new GravadorDeLogs(url, mascara, relogio, GravadorDeLogs.Config.PADRAO);
		this.raiz = ((LoggerContext) LoggerFactory.getILoggerFactory()).getLogger(Logger.ROOT_LOGGER_NAME);
		gravador.setContext(raiz.getLoggerContext());
		gravador.setName("LOGS_SERVIDOR");
		gravador.start();
		raiz.addAppender(gravador);
		gravador.liberar();
		ligado = true;
	}

	@Override
	public void start() {
	}

	@Override
	public void stop() {
		ligado = false;
		raiz.detachAppender(gravador);
		gravador.encerrar(PrazosDoDesligamento.PRAZO_LOGS);
	}

	@Override
	public boolean isRunning() {
		return ligado;
	}

	/** A última fase a parar: o que os outros logaram ao desligar ainda é gravado. */
	@Override
	public int getPhase() {
		return Integer.MIN_VALUE;
	}
}
