package br.com.confirmia.assistente.atendimento;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;
import br.com.confirmia.assistente.nucleo.JsonDoPythonLido;
import br.com.confirmia.assistente.nucleo.Monotonico;
import br.com.confirmia.assistente.nucleo.NoPerfilAtendimento;
import br.com.confirmia.assistente.nucleo.PrazoTotal;

/**
 * O transporte síncrono (contrato v1, endpoint.py:132-395): {@code POST {ATENDIMENTO_LLM_URL}/v1/responder}. {@link #chamar} nunca lança
 * (a não ser {@link CancellationException}, quando a thread é interrompida: o cancelamento da D6 da 12b). Nada do corpo do pedido nem da
 * resposta vai para o log (dados do cliente); da URL, só o host.
 */
@Component
@NoPerfilAtendimento
public class ClienteDoEndpoint {

	private static final Logger log = LoggerFactory.getLogger(ClienteDoEndpoint.class);
	public static final Duration ESPERA_NOVA_TENTATIVA = Duration.ofSeconds(5);
	public static final int LIMITE_CORPO = HttpDaEmpresa.LIMITE_CORPO;

	private final ConfigDaEmpresa config;
	private final HttpDaEmpresa http;
	private final PrazosDaEmpresa prazos;
	private final EsperaDaNovaTentativa espera;
	private final Monotonico monotonico;
	/** {base}/v1/responder, sem usuário e senha; o Basic da credencial embutida (D6) vai em cabeçalho. */
	private final String alvo;
	private final String basicDaUrl;
	/** {@code url_publica} (endpoint.py:156-165): sem usuário e senha, query e fragmento; "?" se a URL não lê; null sem endpoint. */
	private final String urlPublica;

	ClienteDoEndpoint(ConfigDaEmpresa config, HttpDaEmpresa http, PrazosDaEmpresa prazos, EsperaDaNovaTentativa espera, Monotonico monotonico) {
		this.config = config;
		this.http = http;
		this.prazos = prazos;
		this.espera = espera;
		this.monotonico = monotonico;
		String base = config.urlLlm();
		String alvoMontado = "";
		String basic = null;
		String publica = base.isEmpty() ? null : "?";
		if (!base.isEmpty()) {
			try {
				var partes = LeituraDaConfigDaEmpresa.partir(base);
				String netloc = partes.netloc();
				int arroba = netloc.lastIndexOf('@');
				String endereco = netloc.substring(arroba + 1);
				publica = partes.esquema() + "://" + endereco + partes.caminho().replaceAll("/+$", "") + "/v1/responder";
				alvoMontado = partes.esquema() + "://" + endereco + codificarCaminho(partes.caminho()).replaceAll("/+$", "") + "/v1/responder";
				if (arroba >= 0) {
					String literal = netloc.substring(0, arroba);
					int dp = literal.indexOf(':');
					String usuario = MascaraDeSegredos.desfazerPercentual(dp >= 0 ? literal.substring(0, dp) : literal);
					String senha = MascaraDeSegredos.desfazerPercentual(dp >= 0 ? literal.substring(dp + 1) : "");
					basic = "Basic " + Base64.getEncoder().encodeToString((usuario + ":" + senha).getBytes(StandardCharsets.UTF_8));
				}
			}
			catch (IllegalArgumentException ilegivel) {
				alvoMontado = "";
			}
		}
		this.alvo = alvoMontado;
		this.basicDaUrl = basic;
		this.urlPublica = publica;
	}

	/** O caminho como o httpx o manda: o que não é permitido (espaço, controle, não ASCII) vai em %XX; o % que já existe fica. */
	private static String codificarCaminho(String caminho) {
		var saida = new StringBuilder();
		for (byte b : caminho.getBytes(StandardCharsets.UTF_8)) {
			int c = b & 0xFF;
			if (c <= 0x20 || c >= 0x7F || "\"<>\\^`{|}".indexOf(c) >= 0) {
				saida.append('%').append(String.format("%02X", c));
			}
			else {
				saida.append((char) c);
			}
		}
		return saida.toString();
	}

	/** {@code json.dumps(pedido, ensure_ascii=False)}, com os separadores {@code ", "} e {@code ": "}. */
	public static String corpoJson(Map<String, Object> pedido) {
		return JsonDoPythonLido.dumps(pedido, false);
	}

	public boolean configurado() {
		return !config.urlLlm().isEmpty();
	}

	public String host() {
		return LeituraDaConfigDaEmpresa.host(config.urlLlm());
	}

	/** A URL para o painel (13b): a chamada sem credencial, query nem fragmento; null sem o endpoint configurado. */
	public String urlPublica() {
		return urlPublica;
	}

	/** A URL chamada ({base}/v1/responder), só para teste; nunca vai a log. */
	public String url() {
		return alvo;
	}

	/** O AUTH_VALOR e a credencial embutida na URL (literal, decodificada e no Basic): do mais longo ao mais curto. */
	public List<String> segredos() {
		return MascaraDeSegredos.segredosDoEndpoint(config.urlLlm(), config.authValor());
	}

	/** O texto sem a credencial do endpoint, inteira ou em pedaço (garantia 5). */
	public String semSegredo(String texto) {
		return MascaraDeSegredos.semSegredo(texto, segredos());
	}

	@Override
	public String toString() {
		return "ClienteDoEndpoint[host=" + host() + "]";
	}

	public Resultado chamar(Map<String, Object> pedido, long conversaId) {
		return chamar(pedido, conversaId, null);
	}

	/** O prazo menor é só do teste de integração do painel (13b); o padrão é o total da {@link PrazosDaEmpresa}. */
	public Resultado chamar(Map<String, Object> pedido, Object conversaId, Duration prazo) {
		long inicio = monotonico.nanos();
		Resultado resultado;
		try {
			resultado = pedir(pedido, prazo == null ? prazos.total() : prazo);
		}
		catch (CancellationException cancelada) {
			throw cancelada;
		}
		catch (Exception erro) {
			// Só o tipo: a mensagem de uma exceção qualquer pode carregar a URL ou um cabeçalho
			log.error("Endpoint da empresa: falha inesperada no pedido {} ({})", pedido.get("pedido_id"), erro.getClass().getSimpleName());
			resultado = Resultado.comErro("interno");
		}
		int duracao = (int) Math.rint((monotonico.nanos() - inicio) / 1e6);
		resultado = resultado.comDuracao(duracao);
		log.info("Endpoint da empresa ({}): pedido {}, conversa {}, modo {}, HTTP {}, {} ms, {}", host(), pedido.get("pedido_id"), conversaId,
				pedido.get("modo"), resultado.httpStatus() == null ? "None" : resultado.httpStatus(), duracao,
				resultado.acao() != null ? resultado.acao() : resultado.erro());
		return resultado;
	}

	private Resultado pedir(Map<String, Object> pedido, Duration prazoTotal) throws Exception {
		byte[] corpo = corpoJson(pedido).getBytes(StandardCharsets.UTF_8);
		if (!(pedido.get("pedido_id") instanceof String pedidoId)) {
			// O pedido["pedido_id"] do Python: sem ele (ou sem texto), o KeyError/TypeError cai no "interno"
			throw new IllegalArgumentException("pedido sem pedido_id");
		}
		var cabecalhos = new LinkedHashMap<String, String>();
		cabecalhos.put("Content-Type", "application/json");
		cabecalhos.put("Idempotency-Key", pedidoId);
		if (!config.authValor().isEmpty()) {
			cabecalhos.put(config.authCabecalho(), config.authValor());
		}
		if (basicDaUrl != null) {
			// O httpx tira usuário e senha do alvo e manda o Basic: ele SUBSTITUI o cabeçalho Authorization (httpx/_auth.py:136)
			cabecalhos.keySet().removeIf(nome -> nome.equalsIgnoreCase("Authorization"));
			cabecalhos.put("Authorization", basicDaUrl);
		}
		boolean completo = prazoTotal.compareTo(prazos.total()) >= 0;
		Duration leitura = completo ? prazos.leituraSincrono() : prazoTotal;
		Duration conexao = completo ? prazos.conexao() : min(prazos.conexao(), prazoTotal);
		var cancelavel = new HttpDaEmpresa.Cancelavel();
		HttpDaEmpresa.Resposta resposta;
		try {
			resposta = PrazoTotal.executar(prazoTotal, () -> postar(corpo, cabecalhos, conexao, leitura, cancelavel), cancelavel::cancelar);
		}
		catch (HttpDaEmpresa.CorpoGrande grande) {
			return Resultado.comErro("resposta_grande").comHttp(200);
		}
		catch (TimeoutException estourou) {
			return Resultado.comErro("timeout");
		}
		catch (InterruptedException interrompida) {
			Thread.currentThread().interrupt();
			throw new CancellationException("pedido à empresa interrompido");
		}
		catch (IOException falhaDeRede) {
			var tipo = HttpDaEmpresa.classificar(falhaDeRede);
			return Resultado.comErro(tipo == HttpDaEmpresa.Falha.TIMEOUT ? "timeout" : "conexao");
		}
		int status = resposta.status();
		Resultado resultado;
		if (status == 200) {
			resultado = ContratoDaResposta.validar(resposta.corpo(), pedidoId);
		}
		else if (status >= 400 && status <= 499) {
			resultado = Resultado.comErro("http_4xx");
		}
		else if (status >= 500 && status <= 599) {
			resultado = Resultado.comErro("http_5xx");
		}
		else {
			resultado = Resultado.comErro("http_inesperado");
		}
		return resultado.comHttp(status);
	}

	private static Duration min(Duration a, Duration b) {
		return a.compareTo(b) <= 0 ? a : b;
	}

	/** Um POST e, se a conexão nem abriu (ConnectError), uma nova tentativa depois de 5 s, com o mesmo pedido_id. */
	private HttpDaEmpresa.Resposta postar(byte[] corpo, Map<String, String> cabecalhos, Duration conexao, Duration leitura,
			HttpDaEmpresa.Cancelavel cancelavel) throws IOException, InterruptedException {
		try {
			return http.post(alvo, corpo, cabecalhos, conexao, leitura, cancelavel);
		}
		catch (IOException falha) {
			if (HttpDaEmpresa.classificar(falha) != HttpDaEmpresa.Falha.CONNECT_ERROR) {
				throw falha;
			}
		}
		espera.esperar(ESPERA_NOVA_TENTATIVA);
		return http.post(alvo, corpo, cabecalhos, conexao, leitura, cancelavel);
	}
}
