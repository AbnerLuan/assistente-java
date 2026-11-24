package br.com.confirmia.assistente.webhook;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;

import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agentes.TravaDeRede;
import br.com.confirmia.assistente.base.json.JsonLoads;
import br.com.confirmia.assistente.base.tempo.PrazoTotal;
import br.com.confirmia.assistente.numeros.evolution.ClienteHttp;
import jakarta.annotation.PreDestroy;
import tools.jackson.databind.JsonNode;

/**
 * O {@link Transcritor} real (D12, whatsapp.transcrever): chama o {@code transcritor/} lateral, que roda o mesmo faster-whisper do
 * Python. {@code POST {assistente.transcritor.url}/transcrever} com os bytes em {@code application/octet-stream}, resposta
 * {@code {"texto": "..."}}. Sem redirecionamento e sem retry, com prazo TOTAL (180 s: o Python não tem prazo, mas sem ele o lock
 * da conversa ficaria preso para sempre). Qualquer falha (sem URL, recusa, timeout, status fora de 2xx, JSON sem {@code texto} em
 * texto) lança, e o tratador responde "Não consegui entender o áudio". Nada do corpo da resposta vai nas mensagens.
 */
@Component
public class TranscritorHttp implements Transcritor {

	/** O Python não tem teto; 1 MiB é folgado para um texto de áudio de até 2 minutos. */
	static final int TETO_DO_CORPO = 1024 * 1024;

	private final String url;
	private final Duration prazo;
	private final CloseableHttpClient http;

	TranscritorHttp(@Value("${assistente.transcritor.url:}") String url, @Value("${assistente.transcritor.timeout:180s}") Duration prazo,
			Environment ambiente) {
		TravaDeRede.conferir("assistente.transcritor.url", url, ambiente);
		this.url = url == null ? "" : url.strip().replaceAll("/+$", "");
		this.prazo = prazo;
		// Os tempos por etapa ficam acima do prazo total: quem vence é sempre o prazo
		this.http = ClienteHttp.criar(prazo.plusSeconds(2), 1000);
	}

	@PreDestroy
	void fechar() throws IOException {
		http.close();
	}

	@Override
	public String transcrever(byte[] audio) {
		if (url.isEmpty()) {
			throw new IllegalStateException("TRANSCRITOR_URL vazia: o transcritor não está configurado");
		}
		var pedido = new HttpPost(URI.create(url + "/transcrever"));
		pedido.setEntity(new ByteArrayEntity(audio, ContentType.APPLICATION_OCTET_STREAM));
		try {
			return PrazoTotal.executar(prazo, () -> executar(pedido), pedido::abort);
		}
		catch (Exception falha) {
			if (falha instanceof RuntimeException semEmbrulho) {
				throw semEmbrulho;
			}
			throw new IllegalStateException("transcritor indisponível: " + falha.getClass().getSimpleName());
		}
	}

	private String executar(HttpPost pedido) throws IOException {
		try (var resposta = http.executeOpen(null, pedido, null)) {
			int status = resposta.getCode();
			byte[] corpo = new byte[0];
			if (resposta.getEntity() != null) {
				try (var conteudo = resposta.getEntity().getContent()) {
					corpo = conteudo.readNBytes(TETO_DO_CORPO + 1);
				}
				if (corpo.length > TETO_DO_CORPO) {
					throw new IllegalStateException("transcritor devolveu resposta acima do teto");
				}
			}
			if (status < 200 || status >= 300) {
				throw new IllegalStateException("transcritor respondeu com status " + status);
			}
			JsonNode json;
			try {
				json = JsonLoads.ler(corpo);
			}
			catch (RuntimeException invalido) {
				throw new IllegalStateException("transcritor devolveu JSON inválido");
			}
			JsonNode texto = json.isObject() ? json.get("texto") : null;
			if (texto == null || !texto.isString()) {
				throw new IllegalStateException("transcritor devolveu resposta sem texto");
			}
			return texto.asString();
		}
	}
}
