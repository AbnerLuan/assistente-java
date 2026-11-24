package br.com.confirmia.assistente.atendimento.assistente;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agentes.ClienteAnthropic;
import br.com.confirmia.assistente.agentes.Espera;
import br.com.confirmia.assistente.agentes.OpcoesDoCliente;
import br.com.confirmia.assistente.custos.ContagensDeUso;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.tempo.PrazoTotal;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.json.ReprDeFloat;
import br.com.confirmia.assistente.base.config.Segredos;
import jakarta.annotation.PreDestroy;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * O laço da assistente (at.py:621-686), que não é o do cérebro (spec 17, D4): corpo só com {@code model}, {@code max_tokens},
 * {@code system}, {@code tools} e {@code messages}; até 9 chamadas (8 rodadas de ferramenta e uma última que só pode fechar a
 * resposta); o eco do {@code assistant} reconstruído só com {@code text} e {@code tool_use}; {@code pause_turn} é fim. O prazo total
 * (90 s) cobre as chamadas, as esperas e as ferramentas. Cliente próprio, com as {@link OpcoesDoCliente#DA_ASSISTENTE}.
 */
@Component
@NoPerfilAtendimento
public class LacoDaAssistente {

	public static final int MAX_RODADAS = 8;
	public static final int MAX_TOKENS = 2048;
	public static final int MENSAGENS_DE_CONTEXTO = 10;
	public static final Duration PRAZO_TOTAL_PADRAO = Duration.ofSeconds(90);
	static final String PREFIXO_FALHA = "Não consegui terminar a análise: ";

	private static final JsonMapper JSON = JsonMapper.builder().build();

	/** O que a assistente gastou: a soma de todas as chamadas do laço. */
	static final class Uso {

		private BigInteger entrada = BigInteger.ZERO;
		private BigInteger saida = BigInteger.ZERO;

		synchronized void somar(ContagensDeUso n) {
			entrada = entrada.add(n.tokensEntrada()).add(n.tokensCacheLido()).add(n.tokensCacheGravado());
			saida = saida.add(n.tokensSaida());
		}

		synchronized long entrada() {
			return entrada.longValueExact();
		}

		synchronized long saida() {
			return saida.longValueExact();
		}
	}

	private final ClienteAnthropic cliente;
	private final Duration prazoTotal;
	private final FerramentasDaAssistente ferramentas;
	private final PromptDaAssistente prompt;
	private final MascaraDaAssistente mascara;
	private final boolean noTeste;
	private final AtomicReference<RuntimeException> falhaInjetada = new AtomicReference<>();

	LacoDaAssistente(@Value("${assistente.anthropic.url:https://api.anthropic.com}") String url, Segredos segredos, Espera espera, Clock relogio,
			Environment ambiente, FerramentasDaAssistente ferramentas, PromptDaAssistente prompt, MascaraDaAssistente mascara) {
		this.noTeste = ambiente.acceptsProfiles(Profiles.of("test"));
		var opcoes = OpcoesDoCliente.DA_ASSISTENTE;
		Duration prazo = PRAZO_TOTAL_PADRAO;
		if (noTeste) {
			// Só no profile test (os PrazosDaAssistente da D3): a produção usa as constantes
			prazo = ambiente.getProperty("assistente.atendimento.assistente-prazo-total", Duration.class, PRAZO_TOTAL_PADRAO);
			opcoes = new OpcoesDoCliente(opcoes.maxRetentativas(), opcoes.conexao(),
					ambiente.getProperty("assistente.atendimento.assistente-leitura", Duration.class, opcoes.leitura()));
		}
		this.prazoTotal = prazo;
		this.cliente = new ClienteAnthropic(url, opcoes, segredos, espera, relogio, ambiente);
		this.ferramentas = ferramentas;
		this.prompt = prompt;
		this.mascara = mascara;
	}

	@PreDestroy
	void fechar() throws java.io.IOException {
		cliente.fechar();
	}

	/** As opções do cliente desta assistente. */
	public OpcoesDoCliente opcoes() {
		return OpcoesDoCliente.DA_ASSISTENTE;
	}

	public Duration prazoTotal() {
		return prazoTotal;
	}

	/** O prazo como o Python o imprime: {@code 90}, {@code 0.05}, {@code 0.1}. */
	String prazoEmSegundos() {
		double segundos = prazoTotal.toNanos() / 1e9;
		return segundos == Math.rint(segundos) ? Long.toString((long) segundos) : ReprDeFloat.repr(segundos);
	}

	/** O prazo como número do JSON da situação: {@code 90} (inteiro) ou {@code 0.05}. */
	Object prazoEmSegundosComoNumero() {
		double segundos = prazoTotal.toNanos() / 1e9;
		return segundos == Math.rint(segundos) ? (Object) (long) segundos : (Object) segundos;
	}

	// --- só no profile test ---

	/** A falha interna do laço, antes de qualquer pedido, no lugar do {@code ValueError} e do {@code KeyError} do Python. */
	public void falharNaProximaParaTeste(RuntimeException falha) {
		exigirTeste();
		falhaInjetada.set(falha);
	}

	public void restaurarParaTeste() {
		exigirTeste();
		falhaInjetada.set(null);
	}

	private void exigirTeste() {
		if (!noTeste) {
			throw new IllegalStateException("só no profile test");
		}
	}

	// --- o laço ---

	/**
	 * Roda o laço sob o prazo total. {@code fontes} recebe o que foi consultado, mesmo se o laço falhar ou estourar o prazo. Lança o
	 * que o Python deixaria subir: {@link java.util.concurrent.TimeoutException} no prazo, {@code ErroDaAnthropic} e
	 * {@code IOException} nas falhas da API.
	 */
	String rodar(String modelo, List<Map<String, Object>> historico, String pergunta, List<Map<String, Object>> fontes, Uso uso,
			Map<String, String> permissoes) throws Exception {
		RuntimeException injetada = falhaInjetada.getAndSet(null);
		if (injetada != null) {
			throw injetada;
		}
		var cancelavel = new ClienteAnthropic.Cancelavel();
		return PrazoTotal.executar(prazoTotal, () -> laco(modelo, historico, pergunta, fontes, uso, permissoes, cancelavel), cancelavel::cancelar);
	}

	private String laco(String modelo, List<Map<String, Object>> historico, String pergunta, List<Map<String, Object>> fontes, Uso uso,
			Map<String, String> permissoes, ClienteAnthropic.Cancelavel cancelavel) throws Exception {
		var mensagens = new ArrayList<Object>(historico);
		mensagens.add(mensagem("user", pergunta));
		List<Map<String, Object>> system = prompt.montarSystem();
		List<Map<String, Object>> definicoes = ferramentas.definicoes(permissoes);
		// No máximo MAX_RODADAS rodadas de ferramenta: a chamada seguinte à última só pode fechar a resposta
		for (int rodada = 0; rodada <= MAX_RODADAS; rodada++) {
			if (Thread.currentThread().isInterrupted()) {
				throw new CancellationException("laço cancelado");
			}
			var corpo = new LinkedHashMap<String, Object>();
			corpo.put("model", modelo);
			corpo.put("max_tokens", MAX_TOKENS);
			corpo.put("system", system);
			corpo.put("tools", definicoes);
			corpo.put("messages", mensagens);
			JsonNode resposta = cliente.criar(JSON.valueToTree(corpo), cancelavel);
			uso.somar(ContagensDeUso.de(resposta.get("usage")));
			var chamadas = new ArrayList<JsonNode>();
			JsonNode conteudo = resposta.get("content");
			if (conteudo != null && conteudo.isArray()) {
				for (JsonNode bloco : conteudo) {
					if ("tool_use".equals(tipo(bloco))) {
						chamadas.add(bloco);
					}
				}
			}
			JsonNode parada = resposta.get("stop_reason");
			String parou = parada != null && parada.isString() ? parada.asString() : null;
			if (!"tool_use".equals(parou) || chamadas.isEmpty()) {
				String texto = textoDaResposta(conteudo);
				if ("max_tokens".equals(parou)) {
					texto = (texto.isEmpty() ? "" : texto + "\n\n") + "(A resposta foi cortada pelo limite de tamanho.)";
				}
				return texto.isEmpty() ? "(sem resposta)" : texto;
			}
			if (rodada == MAX_RODADAS) {
				return PREFIXO_FALHA + "passei de " + MAX_RODADAS + " rodadas de consulta sem fechar a resposta.";
			}
			var eco = new LinkedHashMap<String, Object>();
			eco.put("role", "assistant");
			eco.put("content", blocosDaResposta(conteudo));
			mensagens.add(eco);
			var resultados = new ArrayList<Object>();
			for (JsonNode chamada : chamadas) {
				if (Thread.currentThread().isInterrupted()) {
					throw new CancellationException("laço cancelado");
				}
				String nome = chamada.has("name") && chamada.get("name").isString() ? chamada.get("name").asString() : null;
				Object args = paraJava(chamada.get("input"));
				var resultado = ferramentas.executar(nome, args, permissoes);
				fontes.add(fonte(nome, args, resultado.texto()));
				var bloco = new LinkedHashMap<String, Object>();
				bloco.put("type", "tool_result");
				bloco.put("tool_use_id", idDoBloco(chamada));
				bloco.put("content", resultado.texto());
				if (resultado.erro()) {
					bloco.put("is_error", true);
				}
				resultados.add(bloco);
			}
			mensagens.add(mensagem("user", resultados));
		}
		throw new IllegalStateException("inalcançável");
	}

	private static Map<String, Object> mensagem(String papel, Object conteudo) {
		var m = new LinkedHashMap<String, Object>();
		m.put("role", papel);
		m.put("content", conteudo);
		return m;
	}

	private static String tipo(JsonNode bloco) {
		JsonNode tipo = bloco == null ? null : bloco.get("type");
		return tipo != null && tipo.isString() ? tipo.asString() : null;
	}

	/** O {@code getattr(b, "id")}: sem {@code id} é erro (o {@code AttributeError} do Python), não o texto vazio. */
	private static String idDoBloco(JsonNode bloco) {
		JsonNode id = bloco.get("id");
		if (id == null || !id.isString()) {
			throw new IllegalStateException("bloco tool_use sem id");
		}
		return id.asString();
	}

	/** O eco do {@code assistant}: só {@code text} ({@code text} nulo vira {@code ""}) e {@code tool_use}, na ordem. */
	private List<Object> blocosDaResposta(JsonNode conteudo) {
		var blocos = new ArrayList<Object>();
		if (conteudo == null || !conteudo.isArray()) {
			return blocos;
		}
		for (JsonNode b : conteudo) {
			String tipo = tipo(b);
			if ("text".equals(tipo)) {
				var texto = new LinkedHashMap<String, Object>();
				texto.put("type", "text");
				texto.put("text", textoDoBloco(b));
				blocos.add(texto);
			}
			else if ("tool_use".equals(tipo)) {
				var uso = new LinkedHashMap<String, Object>();
				uso.put("type", "tool_use");
				uso.put("id", idDoBloco(b));
				uso.put("name", b.get("name"));
				JsonNode entrada = b.get("input");
				// `input or {}`: nulo, objeto e lista vazios, texto vazio, zero e false viram {}
				uso.put("input", falso(entrada) ? JsonNodeFactory.instance.objectNode() : semSegredo(entrada));
				blocos.add(uso);
			}
		}
		return blocos;
	}

	/**
	 * Os argumentos que o modelo pediu, de volta para ele: mascarados (valores e chaves), como as fontes. O Python os devolve crus; o
	 * texto só muda quando o modelo usou um segredo como argumento (garantia 5: nenhum segredo no corpo de pedido nenhum).
	 */
	private JsonNode semSegredo(JsonNode entrada) {
		Object original = paraJava(entrada);
		Object limpo = mascara.limparArvore(original);
		return limpo.equals(original) ? entrada : JSON.valueToTree(limpo);
	}

	private static boolean falso(JsonNode no) {
		if (no == null || no.isNull() || no.isMissingNode()) {
			return true;
		}
		if (no.isBoolean()) {
			return !no.booleanValue();
		}
		if (no.isString()) {
			return no.asString().isEmpty();
		}
		if (no.isNumber()) {
			return no.decimalValue().signum() == 0;
		}
		return no.isEmpty();
	}

	private static String textoDoBloco(JsonNode bloco) {
		JsonNode texto = bloco.get("text");
		return texto == null || texto.isNull() ? "" : texto.asString();
	}

	private static String textoDaResposta(JsonNode conteudo) {
		var junto = new StringBuilder();
		if (conteudo != null && conteudo.isArray()) {
			for (JsonNode b : conteudo) {
				if ("text".equals(tipo(b))) {
					junto.append(textoDoBloco(b));
				}
			}
		}
		return PythonTexto.strip(junto.toString());
	}

	/** O JSON do modelo como o Python o lê: objeto, lista, texto, {@link BigInteger}, real, booleano ou nulo. */
	static Object paraJava(JsonNode no) {
		if (no == null || no.isNull() || no.isMissingNode()) {
			return null;
		}
		if (no.isObject()) {
			var mapa = new LinkedHashMap<String, Object>();
			for (String nome : no.propertyNames()) {
				mapa.put(nome, paraJava(no.get(nome)));
			}
			return mapa;
		}
		if (no.isArray()) {
			var lista = new ArrayList<Object>();
			no.forEach(item -> lista.add(paraJava(item)));
			return lista;
		}
		if (no.isString()) {
			return no.asString();
		}
		if (no.isBoolean()) {
			return no.booleanValue();
		}
		if (no.isIntegralNumber()) {
			return no.bigIntegerValue();
		}
		return no.doubleValue();
	}

	/** Só o que foi consultado: a saída da ferramenta nunca é gravada, só o tamanho dela. */
	private Map<String, Object> fonte(String nome, Object args, String saida) {
		Object limpos = mascara.limparArvore(args instanceof Map<?, ?> ? args : new LinkedHashMap<String, Object>());
		var fonte = new LinkedHashMap<String, Object>();
		fonte.put("ferramenta", nome);
		fonte.put("argumentos", semSurrogateSolto(limpos));
		fonte.put("tamanho_saida", PythonTexto.tamanho(saida));
		return fonte;
	}

	/** Surrogate solto não codifica em UTF-8: vira {@code ?} (o {@code encode("utf-8", "replace")} do Python), também nos argumentos. */
	@SuppressWarnings("unchecked")
	static Object semSurrogateSolto(Object valor) {
		if (valor instanceof String texto) {
			return semSurrogateSolto(texto);
		}
		if (valor instanceof List<?> lista) {
			var saida = new ArrayList<Object>(lista.size());
			lista.forEach(item -> saida.add(semSurrogateSolto(item)));
			return saida;
		}
		if (valor instanceof Map<?, ?> mapa) {
			var saida = new LinkedHashMap<String, Object>();
			((Map<String, Object>) mapa).forEach((k, v) -> saida.put(semSurrogateSolto(k), semSurrogateSolto(v)));
			return saida;
		}
		return valor;
	}

	static String semSurrogateSolto(String texto) {
		if (!PythonTexto.temSurrogateSolto(texto)) {
			return texto;
		}
		var saida = new StringBuilder();
		for (int i = 0; i < texto.length(); i++) {
			char c = texto.charAt(i);
			if (Character.isHighSurrogate(c) && i + 1 < texto.length() && Character.isLowSurrogate(texto.charAt(i + 1))) {
				saida.append(c).append(texto.charAt(++i));
			}
			else if (Character.isSurrogate(c)) {
				saida.append('?');
			}
			else {
				saida.append(c);
			}
		}
		return saida.toString();
	}
}
