package br.com.confirmia.assistente.webhook;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ExecutorService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.Perfil;
import br.com.confirmia.assistente.base.seguranca.SemSessao;
import br.com.confirmia.assistente.base.whatsapp.Entrada;
import br.com.confirmia.assistente.numeros.evolution.WebhookDosNumeros;

import jakarta.servlet.http.HttpServletRequest;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Entrada do webhook da Evolution (roteamento.py:299-332), sem sessão do painel: quem autentica é o token da URL.
 * Autenticado, responde sempre 200 {"ok": true} e processa depois, no executor de threads virtuais.
 */
@RestController
class ReceptorDoWebhook {

	private static final Logger log = LoggerFactory.getLogger(ReceptorDoWebhook.class);
	// Como o json.loads: documento inteiro, sem sobra depois do valor
	// Aceita NaN, Infinity e -Infinity crus, como o json.loads (spec 08, D15); só vale para o webhook
	private static final JsonMapper JSON = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
			.enable(tools.jackson.core.json.JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS)
			.build();

	private final WebhookDosNumeros webhook;
	private final Perfil perfil;
	private final BancoDoWebhook banco;
	private final ProcessadorDoWebhook processador;
	private final ExecutorService executor;
	private final FilaDaConversa fila;

	ReceptorDoWebhook(WebhookDosNumeros webhook, Perfil perfil, BancoDoWebhook banco, ProcessadorDoWebhook processador,
			@Qualifier("threadsDoWebhook") ExecutorService executor, FilaDaConversa fila) {
		this.fila = fila;
		this.webhook = webhook;
		this.perfil = perfil;
		this.banco = banco;
		this.processador = processador;
		this.executor = executor;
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
		try {
			corpo = JSON.readTree(pedido.getInputStream().readAllBytes());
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
			log.warn("Webhook da instância {} com instance={} no corpo: ignorado", instancia, resumo(doCorpo));
			return resposta(200, true);
		}
		try {
			// Mensagem de conversa entra na fila dela (ordem de chegada, spec 08 D7); o resto roda direto
			String jidDaFila = processador.jidDaFila(corpo);
			if (jidDaFila == null) {
				executor.execute(() -> processador.processar(numero, corpo));
			}
			else {
				fila.enfileirar(numero.id(), jidDaFila, () -> depoisDaFila(numero, corpo));
			}
		}
		catch (RuntimeException erro) {
			// Garantia 4: o webhook nunca falha para a Evolution, nem com o executor recusando a tarefa
			log.error("Falha ao agendar o processamento do webhook da instância {}", instancia, erro);
		}
		return resposta(200, true);
	}

	/** Na thread da fila: prepara o evento (até a vaga do lock) e entrega o resto a outra thread, que espera a vez. */
	private void depoisDaFila(BancoDoWebhook.NumeroDoWebhook numero, JsonNode corpo) {
		var resto = processador.preparar(numero, corpo);
		if (resto == null) {
			return;
		}
		try {
			executor.execute(resto::executar);
		}
		catch (RuntimeException erro) {
			resto.abandonar();
			log.error("Falha ao agendar o tratamento do webhook da instância {}", numero.instancia(), erro);
		}
	}

	/** O "%.60r" do Python: no máximo 60 caracteres do valor. */
	private static String resumo(JsonNode valor) {
		String texto = valor.toString();
		return texto.length() > 60 ? texto.substring(0, 60) : texto;
	}

	private static ResponseEntity<Map<String, Boolean>> resposta(int status, boolean ok) {
		return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(Map.of("ok", ok));
	}
}
