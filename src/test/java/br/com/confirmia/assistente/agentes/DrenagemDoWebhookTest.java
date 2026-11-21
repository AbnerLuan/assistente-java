package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.canal.BaseComEvolution;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Spec 18b, D9 (CA18.17): a drenagem do webhook no desligamento. O contexto de teste (Anthropic e Evolution falsas, nada de rede) e
 * fechado com {@code context.close()} no meio de uma resposta, cronometrado pelo relogio real. O timeout da Anthropic sobe para 120 s
 * (o de teste e 1 s), para uma resposta presa na falsa continuar em curso. Cada teste suja o contexto.
 *
 * <p>
 * Interface de producao esperada: {@code webhook/DrenagemDoWebhook} (SmartLifecycle depois do Tomcat) que recusa evento novo,
 * espera as tarefas em curso ate 25 s e depois interrompe o que sobrou, com um WARNING que traz quantas foram interrompidas; o
 * {@code ExecutorDoWebhook} deixa o {@code shutdownNow} para ela. O pacote e o do {@code AnthropicFalsa} (de pacote), por isso o teste
 * mora em {@code agentes/}.
 */
@Timeout(180)
@Import(BaseDoCerebro.Duplos.class)
class DrenagemDoWebhookTest extends BaseComEvolution {

	@DynamicPropertySource
	static void anthropicLenta(DynamicPropertyRegistry registro) {
		registro.add("assistente.anthropic.url", () -> AnthropicFalsa.compartilhada().url());
		registro.add("assistente.anthropic-api-key", () -> AnthropicFalsa.CHAVE);
		registro.add("assistente.anthropic.timeout", () -> "120s");
	}

	@Autowired
	private ConfigurableApplicationContext contexto;
	private final AnthropicFalsa claude = AnthropicFalsa.compartilhada();
	private ListAppender<ILoggingEvent> eventos;
	private Logger raiz;
	private Level nivelAntes;

	@BeforeEach
	void preparar() {
		claude.zerar();
		eventos = new ListAppender<>();
		eventos.start();
		raiz = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
		nivelAntes = raiz.getLevel();
		raiz.setLevel(Level.INFO);
		raiz.addAppender(eventos);
	}

	@AfterEach
	void soltar() {
		claude.liberarTudo();
		raiz.detachAppender(eventos);
		raiz.setLevel(nivelAntes);
	}

	private Connection manterOBancoVivo() throws Exception {
		return DriverManager.getConnection(env.getProperty("spring.datasource.url"));
	}

	private static long contar(Connection c, String tabela) throws Exception {
		try (var s = c.createStatement(); var r = s.executeQuery("SELECT count(*) FROM " + tabela)) {
			r.next();
			return r.getLong(1);
		}
	}

	private static Thread liberarDepois(AnthropicFalsa.Retencao retencao, long ms) {
		var t = new Thread(() -> {
			try {
				Thread.sleep(ms);
			}
			catch (InterruptedException erro) {
				return;
			}
			retencao.liberar();
		});
		t.setDaemon(true);
		t.start();
		return t;
	}

	@Test
	@DirtiesContext(methodMode = DirtiesContext.MethodMode.AFTER_METHOD)
	void ca18_17_o_fechamento_espera_a_resposta_em_curso_terminar_o_sendtext_sai_e_a_mensagem_enviada_e_gravada() throws Exception {
		autorizada(CLIENTE);
		var retencao = claude.segurar(p -> true);
		postar(msg(CLIENTE).texto("pergunta"));
		assertThat(retencao.aguardarEntradas(1)).as("a resposta ficou em curso na Anthropic falsa").isTrue();
		try (Connection viva = manterOBancoVivo()) {
			liberarDepois(retencao, 5_000);
			long inicio = System.nanoTime();
			contexto.close();
			Duration demorou = Duration.ofNanos(System.nanoTime() - inicio);
			assertThat(demorou).as("esperou a resposta de ~5 s").isGreaterThanOrEqualTo(Duration.ofSeconds(4)).isLessThan(Duration.ofSeconds(25));
			assertThat(textosEnviados()).as("o sendText saiu antes de o contexto fechar").hasSize(1);
			assertThat(contar(viva, "mensagem_enviada")).as("a mensagem_enviada foi gravada").isEqualTo(1);
			assertThat(contar(viva, "mensagem")).as("o par user/assistant foi gravado").isEqualTo(2);
		}
		assertThat(eventos.list).extracting(ILoggingEvent::getLevel).as("nada foi interrompido").doesNotContain(Level.WARN);
	}

	@Test
	@DirtiesContext(methodMode = DirtiesContext.MethodMode.AFTER_METHOD)
	void ca18_17_com_a_falsa_atrasando_60_s_o_fechamento_termina_em_ate_26_s_com_um_warning_de_1_tarefa_interrompida() throws Exception {
		autorizada(CLIENTE);
		var retencao = claude.segurar(p -> true);
		postar(msg(CLIENTE).texto("pergunta"));
		assertThat(retencao.aguardarEntradas(1)).isTrue();
		long inicio = System.nanoTime();
		contexto.close();
		Duration demorou = Duration.ofNanos(System.nanoTime() - inicio);
		assertThat(demorou).isLessThanOrEqualTo(Duration.ofSeconds(26)).isGreaterThanOrEqualTo(Duration.ofSeconds(24));
		List<String> avisos = eventos.list.stream().filter(e -> e.getLevel() == Level.WARN).map(ILoggingEvent::getFormattedMessage).toList();
		assertThat(avisos).as("um WARNING com a contagem de tarefas interrompidas")
			.anyMatch(m -> m.toLowerCase().contains("interromp") && m.matches("(?s).*\\b1\\b.*"));
	}

	@Test
	@DirtiesContext(methodMode = DirtiesContext.MethodMode.AFTER_METHOD)
	void ca18_17_evento_que_chega_durante_a_drenagem_nao_comeca_tratamento_novo() throws Exception {
		autorizada(CLIENTE);
		autorizada(TERCEIRO);
		var retencao = claude.segurar(p -> true);
		postar(msg(CLIENTE).texto("primeira"));
		assertThat(retencao.aguardarEntradas(1)).isTrue();
		var fechou = new AtomicLong();
		var fechamento = new Thread(() -> {
			long inicio = System.nanoTime();
			contexto.close();
			fechou.set(System.nanoTime() - inicio);
		});
		fechamento.start();
		Thread.sleep(1_500);
		var segunda = postar(msg(TERCEIRO).texto("segunda, durante a drenagem"));
		assertThat(segunda.getResponse().getStatus()).as("o webhook continua 200 para a Evolution").isEqualTo(200);
		Thread.sleep(500);
		retencao.liberar();
		fechamento.join(30_000);
		assertThat(fechamento.isAlive()).isFalse();
		assertThat(claude.pedidos()).as("so a primeira chegou ao LLM").hasSize(1);
		assertThat(textosEnviados()).as("so a primeira foi respondida").hasSize(1);
		assertThat(Duration.ofNanos(fechou.get())).isLessThan(Duration.ofSeconds(26));
	}
}
