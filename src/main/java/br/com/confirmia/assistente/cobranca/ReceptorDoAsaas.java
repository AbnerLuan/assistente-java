package br.com.confirmia.assistente.cobranca;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cobranca.asaas.CaixaDoAsaas;
import br.com.confirmia.assistente.base.equipe.cobranca.asaas.ConfigDoAsaas;
import br.com.confirmia.assistente.base.equipe.cobranca.asaas.TratamentoDoEvento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.seguranca.SemSessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletRequest;

/**
 * O webhook do Asaas (spec A, A3, D11): rota pública, autenticada <b>só</b> pelo token do webhook no cabeçalho {@code asaas-access-token}, comparado em tempo constante com
 * {@code ASAAS_WEBHOOK_TOKEN}. Sem o cabeçalho, com o cabeçalho repetido, com token errado (ou de outro tamanho) ou com o token do servidor vazio: {@code 401} e nada gravado (um
 * {@code WARN} sem o valor recebido). Com o token certo, grava o evento na caixa do banco <b>antes</b> de responder e responde {@code 200 {"ok": true}} sempre, mesmo para corpo
 * ruim ou grande demais (a conciliação diária pega o que faltar); o tratamento (ler a cobrança no Asaas e aplicar) roda depois, em outra thread. Diferente da Evolution, se a
 * gravação falha (banco fora) responde {@code 503}, para o Asaas reentregar. Chave {@code assistente.cobranca.webhook.ativo} desligada: {@code 404}.
 */
@RestController
@NoPerfilAtendimento
class ReceptorDoAsaas {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	private static final String CABECALHO = "asaas-access-token";

	private final ConfigDoAsaas config;
	private final CaixaDoAsaas caixa;
	private final TratamentoDoEvento tratamento;
	private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

	ReceptorDoAsaas(ConfigDoAsaas config, CaixaDoAsaas caixa, TratamentoDoEvento tratamento) {
		this.config = config;
		this.caixa = caixa;
		this.tratamento = tratamento;
	}

	@PreDestroy
	void parar() {
		executor.shutdown();
	}

	@PostMapping("/api/asaas/webhook")
	@SoNoAtendimento
	@SemSessao
	ResponseEntity<Map<String, Object>> receber(HttpServletRequest requisicao) throws IOException {
		if (!config.webhookAtivo()) {
			throw new ErroHttp(404, "Not Found");
		}
		if (!tokenConfere(requisicao)) {
			LOG.warn("Webhook do Asaas recusado: token ausente ou inválido");
			throw new ErroHttp(401, "Unauthorized");
		}
		int maximo = config.corpoMaximo();
		byte[] corpo = requisicao.getInputStream().readNBytes(maximo + 1);
		if (corpo.length > maximo) {
			LOG.warn("Webhook do Asaas com corpo acima de {} bytes: não guardado (a conciliação diária cobre)", maximo);
			return ok();
		}
		CaixaDoAsaas.Chegada chegada;
		try {
			chegada = caixa.receber(corpo);
		}
		catch (RuntimeException semGravar) {
			LOG.error("Webhook do Asaas não gravado ({}): o Asaas reentrega", semGravar.getClass().getSimpleName());
			throw new ErroHttp(503, "Service Unavailable");
		}
		var paraTratar = chegada.paraTratar();
		if (paraTratar != null) {
			executor.execute(() -> tratamento.executar(paraTratar));
		}
		return ok();
	}

	private static ResponseEntity<Map<String, Object>> ok() {
		return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(Map.of("ok", true));
	}

	/** Um cabeçalho só, token do servidor não vazio e igual, comparado em tempo constante (os dois passam antes pelo SHA-256, de tamanho fixo). */
	private boolean tokenConfere(HttpServletRequest requisicao) {
		var recebidos = Collections.list(requisicao.getHeaders(CABECALHO));
		byte[] esperado = config.webhookToken();
		if (recebidos.size() != 1 || esperado.length == 0) {
			return false;
		}
		return MessageDigest.isEqual(sha256(recebidos.getFirst().getBytes(StandardCharsets.UTF_8)), sha256(esperado));
	}

	private static byte[] sha256(byte[] bytes) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(bytes);
		}
		catch (NoSuchAlgorithmException impossivel) {
			throw new IllegalStateException(impossivel);
		}
	}
}
