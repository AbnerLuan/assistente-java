package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.TesteBase;
import br.com.confirmia.assistente.numeros.evolution.WebhookDosNumeros;
import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * Base dos testes do receptor do webhook (spec 03), de caixa-preta: HTTP por MockMvc, o banco por SQL, o tratamento
 * da mensagem por dois dobles {@code @Primary} que gravam o que receberam e podem bloquear. O perfil vem do contexto
 * (PESSOAL por padrão; o ATENDIMENTO por {@code @TestPropertySource}). Dado sintético: instâncias teste/atend-teste.
 */
@Import(BaseDoReceptor.Dobles.class)
public abstract class BaseDoReceptor extends TesteBase {

	public static final String JID = "5500000000001@s.whatsapp.net";
	public static final String OUTRO_JID = "5500000000002@s.whatsapp.net";

	/** Grava o que recebeu; pode bloquear num portão (latch) e pode explodir. */
	public static class Gravador {

		public final List<MensagemRecebida> recebidas = new CopyOnWriteArrayList<>();
		public final List<Thread> threads = new CopyOnWriteArrayList<>();
		public volatile CountDownLatch portao;
		public volatile CountDownLatch entrou;
		public volatile RuntimeException explosao;

		void registrar(MensagemRecebida m) {
			recebidas.add(m);
			threads.add(Thread.currentThread());
			CountDownLatch e = entrou;
			if (e != null) {
				e.countDown();
			}
			CountDownLatch p = portao;
			if (p != null) {
				try {
					p.await(60, TimeUnit.SECONDS);
				}
				catch (InterruptedException erro) {
					Thread.currentThread().interrupt();
				}
			}
			RuntimeException x = explosao;
			if (x != null) {
				throw x;
			}
		}

		/** A partir daqui, cada entrega bloqueia até {@link #liberar()}; {@code entrou} conta as entradas. */
		public void bloquear(int esperadas) {
			portao = new CountDownLatch(1);
			entrou = new CountDownLatch(esperadas);
		}

		public void liberar() {
			CountDownLatch p = portao;
			if (p != null) {
				p.countDown();
			}
		}

		public void zerar() {
			liberar();
			portao = null;
			entrou = null;
			explosao = null;
			recebidas.clear();
			threads.clear();
		}
	}

	public static class TratadorFalso extends Gravador implements TratadorDeMensagem {

		@Override
		public void tratar(MensagemRecebida m) {
			registrar(m);
		}
	}

	public static class AtendimentoFalso extends Gravador implements ProcessadorDoAtendimento {

		@Override
		public void processar(MensagemRecebida m) {
			registrar(m);
		}
	}

	@TestConfiguration
	static class Dobles {

		@Bean
		@Primary
		TratadorFalso tratadorFalso() {
			return new TratadorFalso();
		}

		@Bean
		@Primary
		AtendimentoFalso atendimentoFalso() {
			return new AtendimentoFalso();
		}
	}

	@Autowired
	protected Environment env;
	@Autowired
	protected WebhookDosNumeros webhook;
	@Autowired
	protected TratadorFalso tratador;
	@Autowired
	protected AtendimentoFalso atendimento;
	protected long numeroId;

	@BeforeEach
	void prepararReceptor() {
		tratador.zerar();
		atendimento.zerar();
		numeroId = semearNumero(principal(), 1);
	}

	@AfterEach
	void soltarDobles() {
		tratador.liberar();
		atendimento.liberar();
	}

	// --- perfil ---

	protected boolean ehAtendimento() {
		return "ATENDIMENTO".equals(env.getProperty("assistente.perfil"));
	}

	/** O nome da instância no perfil do contexto: "b" no PESSOAL, "atend-b" no ATENDIMENTO. */
	protected String inst(String nome) {
		return ehAtendimento() ? "atend-" + nome : nome;
	}

	protected String principal() {
		return inst("teste");
	}

	/** Uma instância válida, mas do outro perfil. */
	protected String doOutroPerfil() {
		return ehAtendimento() ? "teste" : "atend-teste";
	}

	/** Quem recebe a mensagem neste perfil: o processador do atendimento ou o tratador do pessoal. */
	protected Gravador destino() {
		return ehAtendimento() ? atendimento : tratador;
	}

	/** O que o perfil NÃO usa. */
	protected Gravador outroDestino() {
		return ehAtendimento() ? tratador : atendimento;
	}

	// --- dados ---

	protected long semearNumero(String instancia, int ativo) {
		jdbc.sql("INSERT INTO numero (instancia, apelido, principal, ativo, status, criado_em) "
				+ "VALUES (?, ?, ?, ?, 'desconhecido', '2026-10-01T00:00:00')")
				.params(instancia, instancia.toUpperCase(), instancia.equals(principal()) ? 1 : 0, ativo)
				.update();
		return jdbc.sql("SELECT id FROM numero WHERE instancia = ?").param(instancia).query(Long.class).single();
	}

	protected long semearConversa(long numero, String jid) {
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, criada_em) "
				+ "VALUES (?, ?, 'individual', '2026-10-01T00:00:00')")
				.params(numero, jid)
				.update();
		return jdbc.sql("SELECT max(id) FROM conversa").query(Long.class).single();
	}

	/** Deixa o jid pronto para a mensagem chegar ao destino (no PESSOAL, uma conversa cadastrada). */
	protected void prepararEntrega(String jid) {
		if (!ehAtendimento()) {
			semearConversa(numeroId, jid);
		}
	}

	protected int contar(String tabela) {
		return jdbc.sql("SELECT count(*) FROM " + tabela).query(Integer.class).single();
	}

	// --- pedidos ---

	protected String token(String instancia) {
		return webhook.token(instancia);
	}

	protected String url(String instancia) {
		return "/webhook/evolution/" + instancia + "/" + token(instancia);
	}

	protected static Map<String, Object> payload(String jid, String id, String texto) {
		var key = new LinkedHashMap<String, Object>();
		key.put("remoteJid", jid);
		key.put("fromMe", false);
		key.put("id", id);
		var data = new LinkedHashMap<String, Object>();
		data.put("key", key);
		data.put("pushName", "Fulano");
		data.put("message", Map.of("conversation", texto));
		data.put("messageType", "conversation");
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("event", "messages.upsert");
		corpo.put("data", data);
		return corpo;
	}

	protected static String json(Object o) {
		return JSON.writeValueAsString(o);
	}

	protected static MockHttpServletRequestBuilder post(String caminho, byte[] corpo, String contentType) {
		var b = MockMvcRequestBuilders.post(URI.create(caminho));
		if (contentType != null) {
			b.contentType(contentType);
		}
		return b.content(corpo);
	}

	protected MvcResult postar(String caminho, byte[] corpo, String contentType) {
		return chamar(post(caminho, corpo, contentType));
	}

	protected MvcResult postar(String caminho, String corpo) {
		return postar(caminho, corpo.getBytes(StandardCharsets.UTF_8), "application/json");
	}

	protected MvcResult postarMensagem(String instancia, Map<String, Object> corpo) {
		return postar(url(instancia), json(corpo));
	}

	protected static boolean ok(MvcResult r, boolean valor) {
		return status(r) == (valor ? 200 : 401) && corpo(r).path("ok").asBoolean(!valor) == valor
				&& corpo(r).size() == 1;
	}

	// --- espera ---

	protected static boolean aguardar(BooleanSupplier condicao, long milissegundos) {
		long limite = System.nanoTime() + milissegundos * 1_000_000;
		while (System.nanoTime() < limite) {
			if (condicao.getAsBoolean()) {
				return true;
			}
			try {
				Thread.sleep(15);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
				return false;
			}
		}
		return condicao.getAsBoolean();
	}

	/** Dá tempo ao processamento em segundo plano para provar que NÃO aconteceu nada. */
	protected static void assentar() {
		try {
			Thread.sleep(350);
		}
		catch (InterruptedException erro) {
			Thread.currentThread().interrupt();
		}
	}

	protected void nadaProcessado() {
		assentar();
		assertThat(tratador.recebidas).as("tratador").isEmpty();
		assertThat(atendimento.recebidas).as("processador do atendimento").isEmpty();
	}

	/** Solta as tarefas ao mesmo tempo (uma thread cada) e devolve os resultados na ordem. */
	protected static <T> List<T> emParalelo(List<Supplier<T>> tarefas) throws Exception {
		var pool = Executors.newFixedThreadPool(tarefas.size());
		var prontos = new CountDownLatch(tarefas.size());
		var largada = new CountDownLatch(1);
		var futuros = new ArrayList<Future<T>>();
		try {
			for (var tarefa : tarefas) {
				futuros.add(pool.submit(Propaga.call(() -> {
					prontos.countDown();
					largada.await();
					return tarefa.get();
				})));
			}
			assertThat(prontos.await(10, TimeUnit.SECONDS)).isTrue();
			largada.countDown();
			var saida = new ArrayList<T>();
			for (var f : futuros) {
				saida.add(f.get(60, TimeUnit.SECONDS));
			}
			return saida;
		}
		finally {
			pool.shutdownNow();
		}
	}
}
