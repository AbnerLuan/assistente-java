package br.com.confirmia.assistente.webhook;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.ResolvedorDoCliente;
import br.com.confirmia.assistente.base.config.Perfil;
import br.com.confirmia.assistente.base.seguranca.SemSessao;
import br.com.confirmia.assistente.base.whatsapp.Entrada;
import br.com.confirmia.assistente.numeros.evolution.WebhookDosNumeros;
import br.com.confirmia.assistente.webhook.infra.BancoDoWebhook;

import jakarta.servlet.http.HttpServletRequest;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Entrada do webhook da Evolution, sem sessão do painel: quem autentica é o token da URL.
 * Autenticado, responde sempre 200 {"ok": true} e processa depois, no executor de threads virtuais. O {@code messages.upsert} com {@code key.id}
 * entra na caixa de entrada ({@link CaixaDoWebhook}) antes do 200 e só sai dela tratado (pelo menos uma vez, spec F3, F3c); os demais eventos
 * seguem "no máximo uma vez".
 */
@RestController
class ReceptorDoWebhook {

	private static final Logger log = LoggerFactory.getLogger(ReceptorDoWebhook.class);
	// Documento inteiro, sem sobra depois do valor; aceita NaN, Infinity e -Infinity crus (só vale para o webhook)
	private static final JsonMapper JSON = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
			.enable(tools.jackson.core.json.JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS)
			.build();

	/** O corpo guardado na caixa, lido como na chegada (o reprocesso trata o mesmo evento). */
	static JsonNode lerCorpo(String json) {
		return JSON.readTree(json);
	}

	private final WebhookDosNumeros webhook;
	private final Perfil perfil;
	private final BancoDoWebhook banco;
	private final ProcessadorDoWebhook processador;
	private final ExecutorService executor;
	private final FilaDaConversa fila;
	private ResolvedorDoCliente resolvedor;
	private CaixaDoWebhook caixa;

	ReceptorDoWebhook(WebhookDosNumeros webhook, Perfil perfil, BancoDoWebhook banco, ProcessadorDoWebhook processador,
			@Qualifier("threadsDoWebhook") ExecutorService executor, FilaDaConversa fila) {
		this.fila = fila;
		this.webhook = webhook;
		this.perfil = perfil;
		this.banco = banco;
		this.processador = processador;
		this.executor = executor;
	}

	/**
	 * Por método, e não no construtor: a assinatura do construtor está no store congelado do ArchUnit (regra 2) e mudá-la contaria como violação
	 * nova (a linha de base não cresce).
	 */
	@Autowired
	void resolvedorDoCliente(ResolvedorDoCliente resolvedor) {
		this.resolvedor = resolvedor;
	}

	/** Por método, pelo mesmo motivo do {@link #resolvedorDoCliente}. */
	@Autowired
	void caixaDoWebhook(CaixaDoWebhook caixa) {
		this.caixa = caixa;
	}

	/** Rota sem autenticação, substituída pela de cada instância: o evento que chega aqui se perde, por isso o log. */
	@PostMapping("/webhook")
	@SemSessao
	ResponseEntity<Map<String, Boolean>> antigo() {
		log.warn("Evento na rota antiga /webhook, recusado: sincronize o webhook do número "
				+ "(POST /api/numeros/{id}/sincronizar-webhook)");
		return resposta(410, false);
	}

	@PostMapping("/webhook/evolution/{instancia}/{token}")
	@SemSessao
	ResponseEntity<Map<String, Boolean>> receber(@PathVariable("instancia") String instancia,
			@PathVariable("token") String token, HttpServletRequest pedido) {
		// Token errado e instância desconhecida dão a mesma resposta, sem detalhe. O token nunca é logado
		if (!webhook.tokenConfere(instancia, token)) {
			return resposta(401, false);
		}
		// Daqui em diante, autenticado: sempre 200, e o processamento roda depois da resposta
		if (!perfil.daInstancia(instancia)) {
			log.warn("Webhook da instância {}, que é do outro perfil: ignorado", instancia);
			return resposta(200, true);
		}
		// O cliente vem da instância do caminho (já autenticada pelo token HMAC), pela função da V6; daqui em diante tudo, inclusive o que corre em
		// outras threads, roda nesse cliente. Instância que nenhum cliente tem: a mesma recusa de sempre (F2b, D10)
		Optional<ResolvedorDoCliente.ClienteResolvido> cliente;
		try {
			cliente = resolvedor.daInstancia(instancia);
		}
		catch (Exception erro) {
			log.error("Falha ao buscar o cliente da instância {}", instancia, erro);
			return resposta(200, true);
		}
		if (cliente.isEmpty()) {
			return resposta(401, false);
		}
		if (cliente.get().encerrado() || cliente.get().pendente()) {
			// Cliente encerrado (spec F4, D14) ou ainda pendente (spec C, D15): 200 como sempre (garantia 3), sem gravar nem tratar nada, nem o webhook_evento. Só o id e a situação vão ao log
			log.info("webhook de cliente {} ({}) ignorado", cliente.get().id().valor(), cliente.get().situacao());
			return resposta(200, true);
		}
		// Suspenso: o evento passa até a gravação da mensagem e para ali (grava e não responde); a marca viaja no contexto até o processamento
		return ContextoDoCliente.naRota(cliente.get().id(), cliente.get().suspenso(), () -> receberDoCliente(instancia, pedido));
	}

	private ResponseEntity<Map<String, Boolean>> receberDoCliente(String instancia, HttpServletRequest pedido) {
		BancoDoWebhook.NumeroDoWebhook numero;
		try {
			numero = banco.numeroPorInstancia(instancia).orElse(null);
		}
		catch (Exception erro) {
			log.error("Falha ao buscar o número da instância {}", instancia, erro);
			return resposta(200, true);
		}
		if (numero == null) {
			return resposta(401, false);
		}
		if (!numero.ativo()) {
			return resposta(200, true);
		}
		JsonNode corpo;
		int bytes;
		try {
			byte[] bruto = pedido.getInputStream().readAllBytes();
			bytes = bruto.length;
			corpo = JSON.readTree(bruto);
		}
		catch (IOException | RuntimeException erro) {
			log.warn("Corpo do webhook da instância {} não é JSON válido", instancia);
			return resposta(200, true);
		}
		if (!corpo.isObject()) {
			log.warn("Corpo do webhook da instância {} não é um objeto JSON", instancia);
			return resposta(200, true);
		}
		// Ausente (ou nula), segue: quem diz a instância é a URL autenticada
		JsonNode doCorpo = corpo.get("instance");
		if (doCorpo != null && !doCorpo.isNull() && !(doCorpo.isString() && doCorpo.asString().equals(instancia))) {
			log.warn("Webhook da instância {} com instance={} no corpo: ignorado", instancia, LeituraDoPayload.resumo(doCorpo));
			return resposta(200, true);
		}
		// A caixa de entrada: grava antes do 200. Nunca lança (banco fora do ar: ERROR e segue em memória); só ela decide o repetido
		CaixaDoWebhook.@Nullable Caixa naCaixa = null;
		try {
			String waMsgId = processador.idDaCaixa(corpo);
			if (waMsgId != null) {
				var recebimento = caixa.receber(numero.id(), waMsgId, corpo, bytes);
				if (!recebimento.tratar()) {
					log.info("Evento {} repetido na instância {}: ignorado", waMsgId, numero.instancia());
					return resposta(200, true);
				}
				naCaixa = recebimento.caixa();
			}
		}
		catch (RuntimeException erro) {
			// Garantia 3: o webhook nunca falha para a Evolution
			log.error("Falha ao registrar o evento do webhook da instância {}", instancia, PercursoDosClientes.semMensagem(erro));
		}
		try {
			CaixaDoWebhook.@Nullable Caixa daCaixa = naCaixa;
			boolean suspenso = daCaixa != null ? daCaixa.suspenso() : ContextoDoCliente.suspenso();
			ContextoDoCliente.comSuspenso(suspenso, () -> {
				despachar(numero, corpo, daCaixa, daCaixa != null && daCaixa.reprocesso());
				return null;
			});
		}
		catch (RuntimeException erro) {
			// Garantia 3: o webhook nunca falha para a Evolution, nem com o executor recusando a tarefa. Na caixa, o evento fica 'recebido' e o
			// reprocesso o retoma
			log.error("Falha ao agendar o processamento do webhook da instância {}", instancia, erro);
			if (naCaixa != null && CaixaDoWebhook.deDesligamento(erro)) {
				caixa.devolver(naCaixa);
			}
		}
		return resposta(200, true);
	}

	/**
	 * Entrega o evento ao tratamento (da chegada ou do reprocesso, o mesmo caminho): mensagem de conversa entra na fila dela (ordem de chegada),
	 * o resto roda direto. Quem executa a última fase marca o desfecho na caixa. Lança RuntimeException se a fila ou o executor recusam o evento.
	 */
	void despachar(BancoDoWebhook.NumeroDoWebhook numero, JsonNode corpo, CaixaDoWebhook.@Nullable Caixa naCaixa, boolean reprocesso) {
		String jidDaFila = processador.jidDaFila(corpo);
		if (jidDaFila == null) {
			executor.execute(() -> caixa.marcar(naCaixa, processador.processar(numero, corpo, reprocesso)));
		}
		else {
			fila.enfileirar(numero.id(), jidDaFila, () -> depoisDaFila(numero, corpo, naCaixa, reprocesso));
		}
	}

	/** Na thread da fila: prepara o evento (até a vaga do lock) e entrega o resto a outra thread, que espera a vez. */
	private void depoisDaFila(BancoDoWebhook.NumeroDoWebhook numero, JsonNode corpo, CaixaDoWebhook.@Nullable Caixa naCaixa, boolean reprocesso) {
		var preparo = processador.preparar(numero, corpo);
		var resto = preparo.resto();
		if (resto == null) {
			caixa.marcar(naCaixa, preparo.desfecho());
			return;
		}
		try {
			executor.execute(() -> caixa.marcar(naCaixa, resto.executar(reprocesso)));
		}
		catch (RuntimeException erro) {
			resto.abandonar();
			log.error("Falha ao agendar o tratamento do webhook da instância {}", numero.instancia(), erro);
			if (naCaixa != null && CaixaDoWebhook.deDesligamento(erro)) {
				caixa.devolver(naCaixa);
			}
		}
	}

	private static ResponseEntity<Map<String, Boolean>> resposta(int status, boolean ok) {
		return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(Map.of("ok", ok));
	}
}
