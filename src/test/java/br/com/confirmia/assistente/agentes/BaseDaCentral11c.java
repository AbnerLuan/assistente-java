package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import br.com.confirmia.assistente.central.CentralFalsa.Pedido;
import br.com.confirmia.assistente.central.CentralFalsa.Resp;
import br.com.confirmia.assistente.base.teste.Propaga;
import tools.jackson.databind.JsonNode;

/**
 * Base dos testes da spec 11c (gastos fixos, edições e investimentos da Central): os ajudantes do {@code rodar}, do
 * {@code corpo}, do {@code resposta_escrita} e do {@code central_http.handler} dos testes do Python (test_spec46/47/48 e
 * test_qa_spec46/47/48), sobre a {@link br.com.confirmia.assistente.central.CentralFalsa} no loopback. O relógio de teste é o
 * mesmo da fixture {@code relogio} do Python: 2026-10-12 10:00 em Brasília (MES_ATUAL 2026-10, HOJE 2026-10-12).
 *
 * <p>
 * Nenhuma espera girando em laço (D17): as threads são reais, com {@link CountDownLatch} e {@code Future.get} com prazo.
 */
abstract class BaseDaCentral11c extends BaseDaCentral {

	protected static final String HOJE = "2026-10-12";
	protected static final String MES_ATUAL = "2026-10";
	protected static final String CONTAS = PREFIXO + "/contas-orcamento";
	protected static final String AJUSTAR = CONTAS + "/ajustar";
	protected static final String ENCERRAR = CONTAS + "/encerrar";
	protected static final String LANCAMENTO = PREFIXO + "/lancamentos/12";
	protected static final String PENDENCIA = PREFIXO + "/pendencias/7";
	protected static final String COMPRA = PREFIXO + "/compras/3/comprar";
	protected static final String MOVIMENTACOES = PREFIXO + "/movimentacoes";
	protected static final String MOVIMENTACAO = PREFIXO + "/movimentacoes/31";
	protected static final String SALDOS = PREFIXO + "/saldos-manuais";
	protected static final String SNAPSHOTS = PREFIXO + "/snapshots";

	/** O mensagemId padrão dos testes do Python que não conferem a chave: único por teste. */
	protected String idPadrao() {
		return mid("M11C");
	}

	// --- execução no turno (o rodar() dos testes do Python) ---

	/** Roda o executor num turno com o id da mensagem, na conversa do jid; lança o que ele lançar. */
	protected String rodarEm(String jid, String mensagemId, String nome, Map<String, Object> args) throws Exception {
		Object turno = centralDoCerebro.iniciarTurno(mensagemId);
		try {
			return exec(nome, conv(jid), args);
		}
		finally {
			centralDoCerebro.encerrarTurno(turno);
		}
	}

	protected String rodarComId(String mensagemId, String nome, Map<String, Object> args) throws Exception {
		return rodarEm(DONO, mensagemId, nome, args);
	}

	protected String rodar(String nome, Map<String, Object> args) throws Exception {
		return rodarEm(DONO, idPadrao(), nome, args);
	}

	/** {@code rodar(nome, k1, v1, k2, v2...)}: os pares chave/valor viram os argumentos do modelo, na ordem. */
	protected String rodar(String nome, Object... pares) throws Exception {
		return rodar(nome, entrada(pares));
	}

	protected String rodarComId(String mensagemId, String nome, Object... pares) throws Exception {
		return rodarComId(mensagemId, nome, entrada(pares));
	}

	/** O que o executor lança num turno (o teste falha se ele devolver). */
	protected Exception recusa(String nome, Map<String, Object> args) {
		return recusaEm(DONO, nome, args);
	}

	protected Exception recusa(String nome, Object... pares) {
		return recusa(nome, entrada(pares));
	}

	protected Exception recusaEm(String jid, String nome, Map<String, Object> args) {
		try {
			String saida = rodarEm(jid, idPadrao(), nome, args);
			throw new AssertionError(nome + " devolveu " + abreviar(saida) + " em vez de falhar");
		}
		catch (AssertionError erro) {
			throw erro;
		}
		catch (Exception esperada) {
			return esperada;
		}
	}

	/** Recusa local: ErroCentral que não é ErroIncerto, com o trecho (sem diferenciar maiúsculas) e nenhum pedido à Central. */
	protected Exception recusaLocal(String nome, String trecho, Map<String, Object> args) {
		Exception e = recusa(nome, args);
		assertThat(ehErroCentral(e)).as("ErroCentral: " + e).isTrue();
		assertThat(ehIncerto(e)).as("local nao e incerto").isFalse();
		assertThat(e.getMessage().toLowerCase()).contains(trecho.toLowerCase());
		semPedidos();
		return e;
	}

	/** Recusa local sem trecho: só o tipo e nenhum pedido. */
	protected Exception recusaLocal(String nome, Map<String, Object> args) {
		Exception e = recusa(nome, args);
		assertThat(ehErroCentral(e)).as("ErroCentral: " + e).isTrue();
		assertThat(ehIncerto(e)).isFalse();
		semPedidos();
		return e;
	}

	// --- o central_http.handler ---

	protected static Resp escrita(Pedido p, String descricao) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("id", 5);
		corpo.put("operacao", "CONTA_AJUSTE_MES");
		corpo.put("descricao", descricao);
		corpo.put("chave", p.chave());
		corpo.put("dryRun", false);
		return Resp.json(200, corpo);
	}

	/** A resposta de escrita da Central (200 com descrição e a chave que veio no pedido), para todo pedido. */
	protected void responderEscrita(String descricao) {
		central.regra(p -> escrita(p, descricao));
	}

	/** O primeiro pedido dá timeout; os seguintes são a resposta de escrita (o estado["n"] dos testes do Python). */
	protected void timeoutNaPrimeira(String descricao) {
		var n = new AtomicInteger();
		central.regra(p -> n.incrementAndGet() == 1 ? Resp.silencio() : escrita(p, descricao));
	}

	protected void responderSempre(Resp resposta) {
		central.regra(p -> resposta);
	}

	protected void responderJson(int status, Object json) {
		central.regra(p -> Resp.json(status, json));
	}

	protected static JsonNode corpo(Pedido p) {
		return p.json();
	}

	protected static List<String> nomesDoCorpo(Pedido p) {
		var nomes = new ArrayList<String>();
		p.json().propertyNames().forEach(nomes::add);
		return nomes;
	}

	// --- pelo laço ---

	protected boolean recusadaSemOferecer(JsonNode resultado) {
		return ehErro(resultado) && conteudo(resultado).contains("não está habilitada")
				&& oferecidas().stream().noneMatch(NOMES::contains);
	}

	/** O i-ésimo pedido que a Central recebeu ao final, já com a checagem de que existe. */
	protected Pedido unicoPedido() {
		assertThat(central.pedidos()).as("um pedido na Central").hasSize(1);
		return central.pedidos().getFirst();
	}

	// --- threads reais (D17) ---

	@SafeVarargs
	protected static List<Object> paralelo(Callable<Object>... tarefas) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(tarefas.length);
		var largada = new CountDownLatch(1);
		try {
			var futuros = new ArrayList<Future<Object>>();
			for (var t : tarefas) {
				futuros.add(pool.submit(Propaga.call(() -> {
					largada.await();
					return t.call();
				})));
			}
			largada.countDown();
			var saidas = new ArrayList<Object>();
			for (var f : futuros) {
				saidas.add(f.get(60, TimeUnit.SECONDS));
			}
			return saidas;
		}
		finally {
			pool.shutdownNow();
		}
	}

	/** Um turno completo numa thread: inicia, roda, encerra. */
	protected Callable<Object> turnoEm(String mensagemId, String nome, Map<String, Object> args) {
		return () -> {
			Object marcador = centralDoCerebro.iniciarTurno(mensagemId);
			try {
				return exec(nome, convDoDono(), args);
			}
			finally {
				centralDoCerebro.encerrarTurno(marcador);
			}
		};
	}

	// --- pequenos ajudantes ---

	/** JSON compacto escrito com aspas simples (o texto exato que o Python manda: sem espaço, ensure_ascii=False). */
	protected static String j(String comAspasSimples) {
		return comAspasSimples.replace('\'', '"');
	}

	/** A ferramenta do recurso do bean pelo nome. */
	protected JsonNode ferramenta(String nome) {
		return centralDoCerebro.ferramentas().stream().filter(f -> nome.equals(f.path("name").asString())).findFirst()
				.orElseThrow(() -> new AssertionError("ferramenta ausente do recurso: " + nome));
	}

	protected JsonNode propriedade(String nome, String campo) {
		return ferramenta(nome).path("input_schema").path("properties").path(campo);
	}

	protected static List<String> chavesDe(List<Pedido> pedidos) {
		return pedidos.stream().map(Pedido::chave).toList();
	}

	/** Um mapa de uma linha para o Resp.json. */
	protected static Map<String, Object> mapa(Object... pares) {
		return entrada(pares);
	}

	/** O agente sem o grupo central, na conversa do dono: nenhuma ferramenta central é oferecida. */
	protected List<String> oferecidasSemCentral() {
		long agente = agenteCom(SONNET, "[\"historico\"]");
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agente, 0, null);
		falar(DONO, "oi");
		return oferecidas();
	}

	/** O agente com central na conversa do dono: as ferramentas oferecidas (o laço faz a primeira volta). */
	protected List<String> oferecidasDoDono() {
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agenteCentral(), 0, null);
		falar(DONO, "oi");
		return oferecidas();
	}
}
