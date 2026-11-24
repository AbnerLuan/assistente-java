package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.LoggerFactory;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import br.com.confirmia.assistente.AssistenteApplication;
import br.com.confirmia.assistente.numeros.EvolutionFalsa;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec 18b, D9 (CA18.17): a drenagem do webhook no desligamento. Anthropic e Evolution falsas, nada de rede; o fechamento e cronometrado
 * pelo relogio real. O timeout da Anthropic sobe para 120 s (o de teste e 1 s), para uma resposta presa na falsa continuar em curso.
 *
 * <p>
 * Cada teste sobe o PROPRIO contexto ({@link SpringApplicationBuilder}, como o {@code TravaDoCerebroTest}) e o fecha: fechar o contexto
 * em cache do Spring Test quebra o proprio Spring Test (o {@code DefaultContextCache} tenta reinicia-lo no afterTestExecution). O
 * webhook e chamado por {@link MockMvc} montado sobre esse contexto (o Tomcat gracioso ja nao aceita conexao nova durante a drenagem; o
 * MockMvc passa direto pelos filtros e pelo controller, como o dos outros testes da spec 08).
 *
 * <p>
 * Interface de producao: {@code webhook/DrenagemDoWebhook} (SmartLifecycle depois do Tomcat) que recusa evento novo, espera as tarefas
 * em curso ate 25 s e depois interrompe o que sobrou, com um WARNING que traz quantas foram interrompidas.
 */
@Timeout(180)
class DrenagemDoWebhookTest {

	private static final String SEGREDO_DO_WEBHOOK = "segredo-webhook-sintetico-dos-testes-0123456789";
	private static final String CLIENTE = "5500000000010@s.whatsapp.net";
	private static final String TERCEIRO = "5500000000011@s.whatsapp.net";
	private static final String TEL1 = "5500000000001";
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final AnthropicFalsa claude = AnthropicFalsa.compartilhada();
	private final EvolutionFalsa evo = EvolutionFalsa.compartilhada();
	private ConfigurableApplicationContext contexto;
	private Connection viva;
	private JdbcClient jdbc;
	private MockMvc mvc;
	private ListAppender<ILoggingEvent> eventos;
	private Logger raiz;
	private Level nivelAntes;
	private int sequencia;

	@BeforeEach
	void subir() throws Exception {
		claude.zerar();
		evo.zerar();
		String urlDoBanco = "jdbc:sqlite:file:drenagem" + System.nanoTime() + "?mode=memory&cache=shared";
		contexto = new SpringApplicationBuilder(AssistenteApplication.class, BaseDoCerebro.Duplos.class).profiles("test")
				.web(WebApplicationType.SERVLET)
				.run("--spring.datasource.url=" + urlDoBanco, "--spring.main.banner-mode=off", "--server.port=0",
						"--assistente.lembretes.tarefas-de-fundo=false", "--assistente.evolution-url=" + evo.url(),
						"--assistente.anthropic.url=" + claude.url(), "--assistente.anthropic-api-key=" + AnthropicFalsa.CHAVE,
						"--assistente.anthropic.timeout=120s");
		// um segundo handle mantem o banco em memoria vivo depois do close (o assert le depois do fechamento)
		viva = DriverManager.getConnection(urlDoBanco);
		new ResourceDatabasePopulator(new ClassPathResource("banco/schema.sql")).execute(contexto.getBean(DataSource.class));
		jdbc = contexto.getBean(JdbcClient.class);
		mvc = MockMvcBuilders.webAppContextSetup((WebApplicationContext) contexto).apply(SecurityMockMvcConfigurers.springSecurity())
				.build();
		evo.instancia("teste", "open", TEL1 + "@s.whatsapp.net");
		jdbc.sql("INSERT INTO numero (instancia, apelido, principal, ativo, status, telefone, criado_em) "
				+ "VALUES ('teste', 'Principal', 1, 1, 'conectado', ?, '2026-10-01T00:00:00')").param(TEL1).update();
		// o Boot reinicia o Logback ao subir o contexto: o appender so entra depois
		eventos = new ListAppender<>();
		eventos.start();
		raiz = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
		nivelAntes = raiz.getLevel();
		raiz.setLevel(Level.INFO);
		raiz.addAppender(eventos);
	}

	@AfterEach
	void soltar() throws Exception {
		claude.liberarTudo();
		raiz.detachAppender(eventos);
		raiz.setLevel(nivelAntes);
		if (contexto.isActive()) {
			contexto.close();
		}
		viva.close();
	}

	private void autorizada(String jid) {
		jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, ativo, criado_em, atualizado_em) "
				+ "VALUES (?, 'prompt sintetico', 'modelo-falso', 1, '2026-10-01T00:00:00', '2026-10-01T00:00:00')")
				.param("agente-" + System.nanoTime()).update();
		long agente = jdbc.sql("SELECT max(id) FROM agente").query(Long.class).single();
		long numero = jdbc.sql("SELECT id FROM numero WHERE instancia = 'teste'").query(Long.class).single();
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_id, autorizada, responder_sempre, "
				+ "limite_diario_usd, criada_em) VALUES (?, ?, 'individual', 'AGENTE', ?, 1, 0, NULL, '2026-10-01T00:00:00')")
				.params(numero, jid, agente).update();
	}

	private static String token(String instancia) throws Exception {
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(SEGREDO_DO_WEBHOOK.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(instancia.getBytes(StandardCharsets.UTF_8)));
	}

	private int postarTexto(String jid, String texto) throws Exception {
		var key = new LinkedHashMap<String, Object>();
		key.put("remoteJid", jid);
		key.put("fromMe", false);
		key.put("id", "WA" + (++sequencia) + "-" + Long.toHexString(System.nanoTime()));
		var data = new LinkedHashMap<String, Object>();
		data.put("key", key);
		data.put("pushName", "Fulano");
		data.put("message", Map.of("conversation", texto));
		data.put("messageType", "conversation");
		data.put("messageTimestamp", 1_700_000_000);
		var corpo = Map.of("event", "messages.upsert", "data", data);
		var r = mvc.perform(MockMvcRequestBuilders.post("/webhook/evolution/teste/" + token("teste")).contentType(MediaType.APPLICATION_JSON)
				.content(JSON.writeValueAsString(corpo).getBytes(StandardCharsets.UTF_8))).andReturn();
		assertThat(r.getResponse().getContentAsString().replace(" ", "")).isEqualTo("{\"ok\":true}");
		return r.getResponse().getStatus();
	}

	private List<String> textosEnviados() {
		return evo.chamadas("sendtext").stream().map(p -> p.json().path("text").asString()).toList();
	}

	private long contar(String tabela) throws Exception {
		try (var s = viva.createStatement(); var r = s.executeQuery("SELECT count(*) FROM " + tabela)) {
			r.next();
			return r.getLong(1);
		}
	}

	/** Os WARN da drenagem: os do TabelaDePrecos ("Modelo 'modelo-falso' sem preco") sao do custo, nao do desligamento. */
	private List<String> avisosDaDrenagem() {
		return eventos.list.stream()
				.filter(e -> e.getLevel() == Level.WARN && !e.getLoggerName().endsWith("TabelaDePrecos"))
				.map(ILoggingEvent::getFormattedMessage)
				.toList();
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
	void ca18_17_o_fechamento_espera_a_resposta_em_curso_terminar_o_sendtext_sai_e_a_mensagem_enviada_e_gravada() throws Exception {
		autorizada(CLIENTE);
		var retencao = claude.segurar(p -> true);
		assertThat(postarTexto(CLIENTE, "pergunta")).isEqualTo(200);
		assertThat(retencao.aguardarEntradas(1)).as("a resposta ficou em curso na Anthropic falsa").isTrue();
		liberarDepois(retencao, 5_000);
		long inicio = System.nanoTime();
		contexto.close();
		Duration demorou = Duration.ofNanos(System.nanoTime() - inicio);
		assertThat(demorou).as("esperou a resposta de ~5 s").isGreaterThanOrEqualTo(Duration.ofSeconds(4)).isLessThan(Duration.ofSeconds(25));
		assertThat(textosEnviados()).as("o sendText saiu antes de o contexto fechar").hasSize(1);
		assertThat(contar("mensagem_enviada")).as("a mensagem_enviada foi gravada").isEqualTo(1);
		assertThat(contar("mensagem")).as("o par user/assistant foi gravado").isEqualTo(2);
		assertThat(avisosDaDrenagem()).as("nada foi interrompido: nenhum WARN da drenagem").isEmpty();
	}

	@Test
	void ca18_17_com_a_falsa_atrasando_60_s_o_fechamento_termina_em_ate_26_s_com_um_warning_de_1_tarefa_interrompida() throws Exception {
		autorizada(CLIENTE);
		var retencao = claude.segurar(p -> true);
		assertThat(postarTexto(CLIENTE, "pergunta")).isEqualTo(200);
		assertThat(retencao.aguardarEntradas(1)).isTrue();
		long inicio = System.nanoTime();
		contexto.close();
		Duration demorou = Duration.ofNanos(System.nanoTime() - inicio);
		assertThat(demorou).isLessThanOrEqualTo(Duration.ofSeconds(26)).isGreaterThanOrEqualTo(Duration.ofSeconds(24));
		assertThat(avisosDaDrenagem()).as("um WARNING com a contagem de tarefas interrompidas")
				.anyMatch(m -> m.toLowerCase().contains("interromp") && m.matches("(?s).*\\b1\\b.*"));
	}

	@Test
	void ca18_17_evento_que_chega_durante_a_drenagem_nao_comeca_tratamento_novo() throws Exception {
		autorizada(CLIENTE);
		autorizada(TERCEIRO);
		var retencao = claude.segurar(p -> true);
		assertThat(postarTexto(CLIENTE, "primeira")).isEqualTo(200);
		assertThat(retencao.aguardarEntradas(1)).isTrue();
		var fechou = new AtomicLong();
		var fechamento = new Thread(() -> {
			long inicio = System.nanoTime();
			contexto.close();
			fechou.set(System.nanoTime() - inicio);
		});
		fechamento.start();
		Thread.sleep(1_500);
		assertThat(postarTexto(TERCEIRO, "segunda, durante a drenagem")).as("o webhook continua 200 para a Evolution").isEqualTo(200);
		Thread.sleep(500);
		retencao.liberar();
		fechamento.join(30_000);
		assertThat(fechamento.isAlive()).isFalse();
		assertThat(claude.pedidos()).as("so a primeira chegou ao LLM").hasSize(1);
		assertThat(textosEnviados()).as("so a primeira foi respondida").hasSize(1);
		assertThat(Duration.ofNanos(fechou.get())).isLessThan(Duration.ofSeconds(26));
	}
}
