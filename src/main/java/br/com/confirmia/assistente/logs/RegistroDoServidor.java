package br.com.confirmia.assistente.logs;

import java.time.Clock;

import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.banco.ConfiguracaoDoBanco;
import br.com.confirmia.assistente.base.cliente.ClienteDaInstalacao;
import br.com.confirmia.assistente.base.cliente.ClienteNaConexao;
import br.com.confirmia.assistente.base.banco.FusoDaInstalacao;
import br.com.confirmia.assistente.base.config.PrazosDoDesligamento;
import br.com.confirmia.assistente.base.seguranca.TokensDoWebhook;
import br.com.confirmia.assistente.base.tempo.Monotonico;
import com.zaxxer.hikari.HikariDataSource;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;

/**
 * Liga o {@link GravadorDeLogs} no logger raiz (spec 18b, D6) e o desliga por último no desligamento, com até 5 s para esvaziar a
 * fila (D9). Só existe com {@code assistente.registro.gravar=true}, que o application.properties de produção traz e os testes não.
 * O Flyway já rodou (um BeanFactoryPostProcessor), então o gravador sai liberado. Os tokens de webhook dos números e a gravação usam um
 * pool próprio de uma conexão (o mesmo usuário e a mesma configuração do pool da aplicação, F1c D6), nunca o pool de uma conexão só da
 * aplicação: logar dentro de uma transação não pode esperá-lo.
 */
@Component
@ConditionalOnProperty(name = "assistente.registro.gravar", havingValue = "true")
class RegistroDoServidor implements SmartLifecycle {

	private final GravadorDeLogs gravador;
	private final HikariDataSource dados;
	private final HikariDataSource dadosDosTokens;
	private final Logger raiz;
	private volatile boolean ligado;

	RegistroDoServidor(Environment ambiente, TokensDoWebhook webhook, Clock relogio, Monotonico monotonico) {
		dados = pool(ambiente, "registro-logs");
		// A recarga dos tokens roda na thread de quem loga e não pode esperar a conexão que o gravador segura: pool próprio, aberto sob demanda
		dadosDosTokens = pool(ambiente, "registro-logs-tokens");
		dadosDosTokens.setMinimumIdle(0);
		// Sem contexto nesta thread, o pool nasce no cliente da instalação (a conexão sem cliente falha fechada); os tokens de todos os clientes vêm
		// da função instancias_do_webhook() (V7), que atravessa o RLS só para devolver os nomes das instâncias (spec F3, D5)
		ClienteNaConexao.fixarNoPool(dadosDosTokens, new ClienteDaInstalacao(ambiente).id());
		var mascara = new MascaraDoRegistro(System.getenv(), webhook::token, monotonico);
		mascara.recarregarTokens(JdbcClient.create(dadosDosTokens));
		this.gravador = new GravadorDeLogs(dados, mascara, relogio, GravadorDeLogs.Config.PADRAO);
		this.raiz = ((LoggerContext) LoggerFactory.getILoggerFactory()).getLogger(Logger.ROOT_LOGGER_NAME);
		gravador.setContext(raiz.getLoggerContext());
		gravador.setName("LOGS_SERVIDOR");
		gravador.start();
		raiz.addAppender(gravador);
		gravador.liberar();
		ligado = true;
	}

	private static HikariDataSource pool(Environment ambiente, String nome) {
		var pool = new HikariDataSource();
		pool.setPoolName(nome);
		pool.setJdbcUrl(ambiente.getRequiredProperty("spring.datasource.url"));
		pool.setUsername(ambiente.getRequiredProperty("spring.datasource.username"));
		pool.setPassword(ambiente.getRequiredProperty("spring.datasource.password"));
		ConfiguracaoDoBanco.configurar(pool, FusoDaInstalacao.de(ambiente));
		return pool;
	}

	@Override
	public void start() {
	}

	@Override
	public void stop() {
		ligado = false;
		raiz.detachAppender(gravador);
		gravador.encerrar(PrazosDoDesligamento.PRAZO_LOGS);
		dados.close();
		dadosDosTokens.close();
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
