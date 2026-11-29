package br.com.confirmia.assistente.base.equipe.cadastral;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.hc.client5.http.classic.methods.ClassicHttpRequests;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.http.ClienteHttp;
import jakarta.annotation.PreDestroy;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A busca de CEP pelo servidor (spec D, D10): o ViaCEP, um pedido por busca, sem repetição e com tempo limite de 3 s. Três estados, sempre sem erro 5xx para a tela:
 * {@code achado} (endereço e código do IBGE), {@code nao_encontrado} e {@code indisponivel} (fora do ar, lento, resposta estranha). O CEP nunca vai a log.
 */
@Component
@NoPerfilAtendimento
public class BuscaDeCep {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final java.util.concurrent.Executor EXECUTOR = r -> Thread.ofVirtual().name("busca-de-cep").start(r);

	private final String url;
	private final CloseableHttpClient http;
	private final Duration prazo;

	BuscaDeCep(@Value("${assistente.cep.url:https://viacep.com.br/ws}") String url, @Value("${assistente.cep.prazo:3s}") Duration prazo) {
		this.url = url.strip().replaceAll("/+$", "");
		this.http = ClienteHttp.criar(prazo);
		this.prazo = prazo;
	}

	@PreDestroy
	void fechar() throws IOException {
		http.close();
	}

	/** O resultado: {@code estado} e, só no {@code achado}, o endereço. */
	public Map<String, @Nullable Object> buscar(String cep) {
		var saida = new LinkedHashMap<String, @Nullable Object>();
		var pedido = new org.apache.hc.client5.http.classic.methods.HttpGet(URI.create(url + "/" + cep + "/json/"));
		try {
			pedido.addHeader("Accept", "application/json");
			// O limite vale para o pedido INTEIRO (conexão, cabeçalho e corpo): o prazo do cliente HTTP é por leitura, e uma resposta que pinga um byte por vez não o estouraria nunca
			var andamento = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
				try {
					return http.execute(pedido,
							r -> new Object[]{r.getCode(), r.getEntity() == null ? "" : EntityUtils.toString(r.getEntity(), StandardCharsets.UTF_8)});
				}
				catch (IOException erro) {
					throw new java.io.UncheckedIOException(erro);
				}
			}, EXECUTOR);
			Object[] lida;
			try {
				lida = andamento.get(prazo.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
			}
			catch (java.util.concurrent.TimeoutException estourou) {
				pedido.abort();
				return indisponivel(saida, "tempo esgotado");
			}
			catch (java.util.concurrent.ExecutionException falhou) {
				return indisponivel(saida, falhou.getCause() == null ? "falha" : falhou.getCause().getClass().getSimpleName());
			}
			catch (InterruptedException interrompido) {
				Thread.currentThread().interrupt();
				pedido.abort();
				return indisponivel(saida, "interrompida");
			}
			int status = (Integer) lida[0];
			if (status == 404 || status == 400) {
				saida.put("estado", "nao_encontrado");
				return saida;
			}
			if (status < 200 || status >= 300) {
				return indisponivel(saida, "status " + status);
			}
			JsonNode no = JSON.readTree((String) lida[1]);
			JsonNode erro = no.get("erro");
			if (erro != null && ("true".equalsIgnoreCase(erro.asString()) || erro.asBoolean(false))) {
				saida.put("estado", "nao_encontrado");
				return saida;
			}
			if (!no.isObject() || no.get("uf") == null) {
				return indisponivel(saida, "resposta sem endereço");
			}
			saida.put("estado", "achado");
			saida.put("logradouro", texto(no, "logradouro"));
			saida.put("bairro", texto(no, "bairro"));
			saida.put("cidade", texto(no, "localidade"));
			saida.put("uf", texto(no, "uf"));
			saida.put("codigo_ibge", texto(no, "ibge"));
			return saida;
		}
		catch (RuntimeException erro) {
			// só o tipo: a mensagem pode trazer a URL (e nela o CEP)
			return indisponivel(saida, erro.getClass().getSimpleName());
		}
	}

	private static @Nullable String texto(JsonNode no, String campo) {
		JsonNode v = no.get(campo);
		return v == null || v.isNull() || v.asString().isBlank() ? null : v.asString().strip();
	}

	private static Map<String, @Nullable Object> indisponivel(Map<String, @Nullable Object> saida, String motivo) {
		LOG.warn("Busca de CEP indisponível ({})", motivo);
		saida.clear();
		saida.put("estado", "indisponivel");
		return saida;
	}
}
