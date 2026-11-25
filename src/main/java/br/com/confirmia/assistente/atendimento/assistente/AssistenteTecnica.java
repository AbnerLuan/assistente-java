package br.com.confirmia.assistente.atendimento.assistente;

import java.io.InterruptedIOException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.ia.ErroDaAnthropic;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.limites.PortaoDosLimites;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.json.ReprDeFloat;

/**
 * A assistente técnica com IA (spec 42 do Python, spec 17 daqui): o time técnico pergunta e o Claude responde consultando, por sete
 * ferramentas só de leitura, os logs, os números, a integração, os pedidos, a configuração, as mensagens e a documentação. Cada
 * pessoa guarda o próprio histórico em fios. Nada do prompt, da resposta nem da saída das ferramentas vai para o log: só o tipo do
 * erro e contagens.
 */
@Component
@NoPerfilAtendimento
public class AssistenteTecnica {

	private static final Logger log = LoggerFactory.getLogger("assistente");

	public static final String MODELO_PADRAO = "claude-sonnet-5-5";
	public static final int LIMITE_POR_HORA = 30;
	public static final int LIMITE_POR_DIA = 300;
	public static final int RETENCAO_DIAS = 90;
	public static final int MAX_PERGUNTA = 4000;
	public static final String TEXTO_LIMITE = "Limite de perguntas atingido; tente de novo mais tarde";
	public static final String TEXTO_NAO_CONFIGURADA = "A assistente técnica não está configurada neste servidor";
	public static final String TEXTO_FIO_INEXISTENTE = "Conversa não encontrada";

	/** Quem pergunta: {@code usuarioId} nulo e {@code login} {@code master} é o dono; sem permissões, só as ferramentas livres. */
	public record Quem(Long usuarioId, String login, Map<String, String> permissoes) {
	}

	public record Resposta(String fioId, String resposta, List<Map<String, Object>> fontes) {
	}

	private record Preparo(String fioId, List<Map<String, Object>> historico, String pergunta) {
	}

	private final ConfigDaAssistente config;
	private final HistoricoDaAssistente historico;
	private final LacoDaAssistente laco;
	private final MascaraDaAssistente mascara;
	private final Clock relogio;
	private final TransactionTemplate transacao;
	private final PortaoDosLimites portao;

	AssistenteTecnica(ConfigDaAssistente config, HistoricoDaAssistente historico, LacoDaAssistente laco, MascaraDaAssistente mascara, Clock relogio,
			TransactionTemplate transacao, PortaoDosLimites portao) {
		this.config = config;
		this.historico = historico;
		this.laco = laco;
		this.mascara = mascara;
		this.relogio = relogio;
		this.transacao = transacao;
		this.portao = portao;
	}

	// --- configuração ---

	public boolean configurada() {
		String chave = config.chaveDaApi();
		return chave != null && !PythonTexto.strip(chave).isEmpty();
	}

	public String modelo() {
		String pedido = config.modeloPedido();
		String limpo = pedido == null ? "" : PythonTexto.strip(pedido);
		return limpo.isEmpty() ? MODELO_PADRAO : limpo;
	}

	public Map<String, Object> situacao() {
		var limites = new LinkedHashMap<String, Object>();
		limites.put("por_hora", LIMITE_POR_HORA);
		limites.put("por_dia", LIMITE_POR_DIA);
		limites.put("pergunta_max", MAX_PERGUNTA);
		limites.put("rodadas", LacoDaAssistente.MAX_RODADAS);
		limites.put("prazo_s", laco.prazoEmSegundosComoNumero());
		var saida = new LinkedHashMap<String, Object>();
		saida.put("configurada", configurada());
		saida.put("modelo", modelo());
		saida.put("tokens_do_mes", tokensDoMes());
		saida.put("limites", limites);
		return saida;
	}

	public Map<String, Object> tokensDoMes() {
		return historico.tokensDoMes();
	}

	// --- fios ---

	public boolean fioEDaPessoa(String fioId, Quem quem) {
		return historico.fioEDaPessoa(fioId, quem.usuarioId());
	}

	public List<Map<String, Object>> listarFios(Quem quem) {
		return historico.listarFios(quem.usuarioId());
	}

	public List<Map<String, Object>> mensagensDoFio(String fioId, Quem quem) {
		return historico.mensagensDoFio(fioId, quem.usuarioId());
	}

	public int expurgar() {
		return expurgar(RETENCAO_DIAS);
	}

	public int expurgar(int dias) {
		return historico.expurgar(dias);
	}

	// --- perguntar ---

	private void conferirLimites(Quem quem) {
		LocalDateTime agora = LocalDateTime.now(relogio);
		long naHora = historico.perguntasDaPessoaDesde(quem.usuarioId(), HistoricoDaAssistente.formatar(agora.minus(Duration.ofHours(1))));
		long noDia = historico.perguntasDesde(HistoricoDaAssistente.formatar(agora.toLocalDate().atStartOfDay()));
		if (naHora >= LIMITE_POR_HORA || noDia >= LIMITE_POR_DIA) {
			throw new ErroDaAssistente(429, TEXTO_LIMITE);
		}
	}

	/**
	 * Devolve {fio_id, resposta, fontes}. {@link ErroDaAssistente} para 404 (fio inexistente ou de outra pessoa), 409 (sem chave) e 429
	 * (limites), sem chamar a API. A conferência do fio, a dos limites, a leitura do histórico e a gravação da pergunta são UMA transação
	 * (D10): de 40 perguntas simultâneas com o histórico vazio passam exatamente 30. A chamada à API e as ferramentas correm fora dela.
	 */
	public Resposta perguntar(Quem quem, String fioId, String texto) {
		if (!configurada()) {
			throw new ErroDaAssistente(409, TEXTO_NAO_CONFIGURADA);
		}
		// Custo de IA do mês do cliente estourado (spec F3, D14): o mesmo 429, sem chamar a IA. Fora da transação: o 429 desfaria o aviso gravado pelo portão
		if (portao.custoEstourado()) {
			throw new ErroDaAssistente(429, TEXTO_LIMITE);
		}
		Preparo preparo = transacao.execute(status -> {
			// Sem efeito no PostgreSQL (pool de uma conexão só: as transações se enfileiram); ver HistoricoDaAssistente#pedirLockDeEscrita
			historico.pedirLockDeEscrita();
			if (fioId != null && !historico.fioEDaPessoa(fioId, quem.usuarioId())) {
				throw new ErroDaAssistente(404, TEXTO_FIO_INEXISTENTE);
			}
			conferirLimites(quem);
			List<Map<String, Object>> anteriores = fioId != null
					? historico.historicoDoFio(fioId, quem.usuarioId(), LacoDaAssistente.MENSAGENS_DE_CONTEXTO) : List.of();
			String novoFio = fioId != null ? fioId : UUID.randomUUID().toString().replace("-", "");
			String pergunta = mascara.limpar(PythonTexto.strip(texto));
			// Gravada antes da chamada: conta no limite mesmo se a análise falhar
			historico.gravar(novoFio, quem.usuarioId(), quem.login(), "user", pergunta, null, 0, 0, null);
			return new Preparo(novoFio, anteriores, pergunta);
		});
		List<Map<String, Object>> fontes = new CopyOnWriteArrayList<>();
		var uso = new LacoDaAssistente.Uso();
		String resposta;
		try {
			String contexto = "Agora (hora local do servidor): " + HistoricoDaAssistente.formatar(LocalDateTime.now(relogio)) + "\n\n" + preparo.pergunta();
			resposta = laco.rodar(modelo(), preparo.historico(), contexto, fontes, uso, quem.permissoes());
		}
		catch (CancellationException cancelada) {
			throw cancelada;
		}
		catch (Exception falha) {
			// Só o tipo: a mensagem de uma exceção pode carregar parte do prompt
			log.error("Assistente técnica: falha na análise ({})", tipoDaFalha(falha));
			resposta = LacoDaAssistente.PREFIXO_FALHA + motivoDaFalha(falha);
		}
		// Surrogate solto não codifica em UTF-8 (nem no banco nem na resposta): vira ?
		resposta = LacoDaAssistente.semSurrogateSolto(mascara.limpar(resposta));
		List<Map<String, Object>> consultadas = new ArrayList<>(fontes);
		if (!consultadas.isEmpty() && !resposta.toLowerCase(Locale.ROOT).contains("fontes:")) {
			var rotulos = new ArrayList<String>();
			consultadas.forEach(f -> rotulos.add(rotuloDaFonte(f)));
			resposta += "\n\nFontes: " + String.join("; ", rotulos);
		}
		long entrada = uso.entrada();
		long saida = uso.saida();
		historico.gravar(preparo.fioId(), quem.usuarioId(), quem.login(), "assistant", resposta, consultadas, entrada, saida, modelo());
		log.info("Assistente técnica: pergunta respondida ({} consulta(s), entrada={} saída={})", consultadas.size(), entrada, saida);
		return new Resposta(preparo.fioId(), resposta, consultadas);
	}

	// --- falhas ---

	/** O nome da exceção do SDK do Python (o {@code type(e).__name__}); nos demais, o nome simples da classe Java. */
	static String tipoDaFalha(Exception falha) {
		if (falha instanceof TimeoutException) {
			return "TimeoutError";
		}
		if (falha instanceof ErroDaAnthropic erro) {
			int status = erro.status();
			if (status >= 500) {
				return "InternalServerError";
			}
			return switch (status) {
				case 400 -> "BadRequestError";
				case 401 -> "AuthenticationError";
				case 403 -> "PermissionDeniedError";
				case 404 -> "NotFoundError";
				case 409 -> "ConflictError";
				case 422 -> "UnprocessableEntityError";
				case 429 -> "RateLimitError";
				default -> status >= 200 && status < 300 ? "APIResponseValidationError" : "APIStatusError";
			};
		}
		if (falha instanceof InterruptedIOException) {
			return "APITimeoutError";
		}
		if (falha instanceof java.io.IOException) {
			return "APIConnectionError";
		}
		return falha.getClass().getSimpleName();
	}

	private String motivoDaFalha(Exception falha) {
		if (falha instanceof TimeoutException) {
			return "o prazo de " + laco.prazoEmSegundos() + " s terminou.";
		}
		if (falha instanceof InterruptedIOException) {
			return "o prazo de " + laco.prazoEmSegundos() + " s terminou.";
		}
		if (falha instanceof java.io.IOException) {
			return "não consegui falar com a API da Anthropic.";
		}
		if (falha instanceof ErroDaAnthropic erro && !(erro.status() >= 200 && erro.status() < 300)) {
			return "a API da Anthropic respondeu com erro (HTTP " + erro.status() + ").";
		}
		return "ocorreu um erro interno.";
	}

	// --- fontes ---

	private static String rotuloDaFonte(Map<String, Object> fonte) {
		var args = new ArrayList<String>();
		if (fonte.get("argumentos") instanceof Map<?, ?> mapa) {
			mapa.forEach((k, v) -> args.add(k + "=" + str(v)));
		}
		String nome = String.valueOf(fonte.get("ferramenta"));
		return args.isEmpty() ? nome : nome + "(" + String.join(", ", args) + ")";
	}

	/** O {@code str()} do Python sobre um valor JSON: {@code True}, {@code None}, {@code {'a': 1}}, {@code [1, 2]}. */
	static String str(Object valor) {
		return valor instanceof String texto ? texto : repr(valor);
	}

	private static String repr(Object valor) {
		if (valor == null) {
			return "None";
		}
		if (valor instanceof Boolean b) {
			return b ? "True" : "False";
		}
		if (valor instanceof String texto) {
			return PythonTexto.repr(texto);
		}
		if (valor instanceof Double d) {
			return d.isNaN() ? "nan" : d.isInfinite() ? (d > 0 ? "inf" : "-inf") : ReprDeFloat.repr(d);
		}
		if (valor instanceof List<?> lista) {
			var itens = new ArrayList<String>();
			lista.forEach(item -> itens.add(repr(item)));
			return "[" + String.join(", ", itens) + "]";
		}
		if (valor instanceof Map<?, ?> mapa) {
			var itens = new ArrayList<String>();
			mapa.forEach((k, v) -> itens.add(repr(k) + ": " + repr(v)));
			return "{" + String.join(", ", itens) + "}";
		}
		return String.valueOf(valor);
	}
}
