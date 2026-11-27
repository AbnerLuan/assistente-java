package br.com.confirmia.assistente.base.email;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;

import org.apache.hc.client5.http.classic.methods.ClassicHttpRequests;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import br.com.confirmia.assistente.base.http.ClienteHttp;
import jakarta.annotation.PreDestroy;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O adaptador do Resend (spec C, C2, D17): um POST simples em {@code <url>/emails}, sem biblioteca do provedor, no cliente HTTP da ADR-008 com prazo de 5 s. Leva
 * {@code Authorization: Bearer <chave>} e {@code Idempotency-Key}. {@code 2xx} = enviado (o {@code id} devolvido vai para o log, nunca o destinatário); {@code 429}, {@code 5xx},
 * prazo e conexão = falha temporária; outro {@code 4xx} = erro com o código do provedor, sem o corpo. A chave nunca vai para log nem para a mensagem de erro.
 */
public final class CarteiroResend implements CarteiroDeEmail {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final URI emails;
	private final String chave;
	private final String remetente;
	private final String responderPara;
	private final CloseableHttpClient http;

	public CarteiroResend(String url, String chave, String remetente, String responderPara, Duration prazo) {
		this.emails = URI.create(url.replaceAll("/+$", "") + "/emails");
		this.chave = chave;
		this.remetente = remetente;
		this.responderPara = responderPara;
		this.http = ClienteHttp.criar(prazo);
	}

	@PreDestroy
	void fechar() throws IOException {
		http.close();
	}

	@Override
	public boolean ligado() {
		return true;
	}

	@Override
	public void enviar(Email email) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("from", remetente);
		corpo.put("to", java.util.List.of(email.para()));
		corpo.put("subject", email.assunto());
		corpo.put("html", email.html());
		corpo.put("text", email.texto());
		if (!responderPara.isBlank()) {
			corpo.put("reply_to", responderPara);
		}
		var pedido = ClassicHttpRequests.create("POST", emails);
		pedido.addHeader("Authorization", "Bearer " + chave);
		pedido.addHeader("Idempotency-Key", email.chaveDeIdempotencia());
		pedido.setEntity(new StringEntity(JSON.writeValueAsString(corpo), ContentType.APPLICATION_JSON));
		int status;
		String resposta;
		try {
			var lida = http.execute(pedido,
					r -> new Object[]{r.getCode(), r.getEntity() == null ? "" : EntityUtils.toString(r.getEntity(), StandardCharsets.UTF_8)});
			status = (Integer) lida[0];
			resposta = (String) lida[1];
		}
		catch (IOException | RuntimeException erro) {
			// A mensagem da exceção pode trazer a URL; só o tipo vai adiante
			throw new FalhaNoEnvio("O provedor de e-mail não respondeu (" + erro.getClass().getSimpleName() + ")", true);
		}
		if (status >= 200 && status < 300) {
			LOG.info("E-mail {} enviado pelo provedor (id {})", email.chaveDeIdempotencia(), campo(resposta, "id"));
			return;
		}
		if (status == 429 || status >= 500) {
			throw new FalhaNoEnvio("O provedor de e-mail respondeu " + status, true);
		}
		LOG.error("O provedor de e-mail recusou o envio {}: {} ({})", email.chaveDeIdempotencia(), status, campo(resposta, "name"));
		throw new FalhaNoEnvio("O provedor de e-mail recusou o envio (" + status + ")", false);
	}

	/** Um campo de texto do JSON da resposta, ou {@code ?}: só o {@code id} e o código do erro ({@code "name"} no JSON) são lidos, nunca a mensagem. */
	private static String campo(String resposta, String nome) {
		try {
			@Nullable
			JsonNode no = JSON.readTree(resposta).get(nome);
			return no != null && no.isString() ? no.asString() : "?";
		}
		catch (RuntimeException naoEJson) {
			return "?";
		}
	}
}
