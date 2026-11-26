package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.RelogioDeTeste;

/**
 * Base da QA da F3c (webhook "pelo menos uma vez", spec F3, CAF3.25 a CAF3.36): chegada pelo MockMvc numa thread sem cliente (como o Tomcat), o ciclo do
 * reprocesso chamado direto numa thread sem cliente (como o laço), o relógio de teste para vencer o prazo sem esperar, e a leitura da caixa. O tratamento é
 * o dos dobles do {@link BaseDoReceptor}. Cada teste cria os próprios clientes (a limpeza do banco os leva) e nunca conta o total de clientes.
 */
abstract class BaseDaCaixa extends BaseDoReceptor {

	static final String TEXTO_SECRETO = "TEXTO-SECRETO-DO-QA-F3C";
	static final long CLIENTE_B = 2;
	static final long NUMERO_DE_B = 201;
	private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

	@Autowired
	protected ReprocessoDoWebhook reprocesso;
	@Autowired
	protected LocksDeConversa locks;

	// --- chegada e ciclo ---

	/** A chegada como o Tomcat a entrega: sem cliente na thread. */
	protected MvcResult chegar(String instancia, Map<String, Object> corpo) {
		return ForaDoContexto.chamar(() -> postarMensagem(instancia, corpo));
	}

	protected MvcResult chegarCru(String instancia, String corpo) {
		return ForaDoContexto.chamar(() -> postar(url(instancia), corpo));
	}

	protected void chegou(String instancia, Map<String, Object> corpo) {
		assertThat(ok(chegar(instancia, corpo), true)).as("200 {\"ok\": true}").isTrue();
	}

	/** Uma volta do reprocesso, numa thread sem cliente (o laço não tem cliente: o percurso o liga). */
	protected int ciclo() {
		return ForaDoContexto.chamar(reprocesso::ciclo);
	}

	/** Passa do prazo de 10 min (o relógio é o de teste: nada espera). */
	protected void vencer() {
		relogio.avancar(Duration.ofMinutes(11));
	}

	protected static String antes(int minutos) {
		return RelogioDeTeste.INICIO.minusMinutes(minutos).format(ISO);
	}

	// --- leitura da caixa ---

	protected Map<String, Object> linha(String waMsgId) {
		var bruta = jdbc
				.sql("SELECT estado, corpo IS NULL AS sem_corpo, CAST(corpo AS text) AS corpo_texto, tentativas, tentativa_em, tenant_id FROM webhook_evento "
						+ "WHERE wa_msg_id = ?")
				.param(waMsgId).query().listOfRows().stream().findFirst().orElse(null);
		if (bruta == null) {
			return null;
		}
		// a borda devolve boolean como 0/1 (herança do SQLite): aqui é Boolean de verdade
		var linha = new java.util.LinkedHashMap<String, Object>(bruta);
		Object semCorpo = linha.get("sem_corpo");
		linha.put("sem_corpo", semCorpo instanceof Number n ? n.intValue() != 0 : semCorpo);
		return linha;
	}

	protected String estadoDe(String waMsgId) {
		var linha = linha(waMsgId);
		return linha == null ? null : (String) linha.get("estado");
	}

	protected int tentativasDe(String waMsgId) {
		return ((Number) linha(waMsgId).get("tentativas")).intValue();
	}

	protected boolean esperarEstado(String waMsgId, String estado) {
		return aguardar(() -> estado.equals(estadoDe(waMsgId)), 30_000);
	}

	protected long entregas(String waMsgId) {
		return destino().recebidas.stream().filter(m -> waMsgId.equals(m.waMsgId())).count();
	}

	protected boolean esperarEntregas(String waMsgId, int n) {
		return aguardar(() -> entregas(waMsgId) >= n, 30_000);
	}

	protected int linhasNaCaixa() {
		return contar("webhook_evento");
	}

	/** Conta como superusuário (passa pelo RLS), em todos os clientes. */
	protected static long contarEmTodos(String sql) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getLong(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	// --- semente ---

	/** Uma linha {@code recebido} no cliente 1, como o processo que caiu a deixou. */
	protected void semearRecebido(long numero, String waMsgId, int tentativas, String tentativaEm, String corpoJson) {
		jdbc.sql("INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em, estado, corpo, tentativas, tentativa_em) "
				+ "VALUES (?, ?, ?, 'recebido', CAST(? AS jsonb), ?, ?)").params(numero, waMsgId, tentativaEm, corpoJson, tentativas, tentativaEm).update();
	}

	protected String corpoDe(String jid, String waMsgId, String texto) {
		return json(payload(jid, waMsgId, texto));
	}

	/** O cliente B (id 2) com um número ativo e, no PESSOAL, a conversa do {@link BaseDoReceptor#JID} cadastrada. */
	protected void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(CLIENTE_B, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(CLIENTE_B,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (" + NUMERO_DE_B + ", '" + inst("b")
						+ "', 'B', false, true, 'desconhecido', now())");
		if (!ehAtendimento()) {
			banco.semearComoDono(CLIENTE_B, "INSERT INTO conversa (id, numero_id, jid, tipo_jid, criada_em) VALUES (201, " + NUMERO_DE_B + ", '" + JID
					+ "', 'individual', now())");
		}
	}

	protected void semearRecebidoDeB(String waMsgId, int tentativas, String tentativaEm) {
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE_B,
				"INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em, estado, corpo, tentativas, tentativa_em) VALUES (" + NUMERO_DE_B + ", '"
						+ waMsgId
						+ "', '" + tentativaEm + "', 'recebido', CAST('" + corpoDe(JID, waMsgId, "oi de B").replace("'", "''") + "' AS jsonb), " + tentativas
						+ ", '"
						+ tentativaEm + "')");
	}

	/**
	 * Solta as tarefas ao mesmo tempo, cada uma numa thread SEM cliente (como o Tomcat e o laço); o {@link BaseDoReceptor#emParalelo} propaga o cliente do
	 * teste e o percurso do ciclo, ao ligar o cliente B, esbarraria nele.
	 */
	protected static <T> List<T> emParaleloSemCliente(List<Callable<T>> tarefas) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(tarefas.size());
		var prontos = new CountDownLatch(tarefas.size());
		var largada = new CountDownLatch(1);
		var futuros = new ArrayList<Future<T>>();
		try {
			for (var tarefa : tarefas) {
				futuros.add(pool.submit(() -> {
					prontos.countDown();
					largada.await();
					return ForaDoContexto.chamar(tarefa);
				}));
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

	@SuppressWarnings("unchecked")
	protected static Map<String, Object> chaveDe(Map<String, Object> evento) {
		return (Map<String, Object>) ((Map<String, Object>) evento.get("data")).get("key");
	}
}
