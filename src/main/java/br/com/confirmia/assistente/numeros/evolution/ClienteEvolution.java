package br.com.confirmia.assistente.numeros.evolution;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;

import org.apache.hc.client5.http.classic.methods.ClassicHttpRequests;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Cliente das rotas administrativas da Evolution 2.4 (evolution_admin.py): existe?, estado, logout, excluir e
 * fetchInstances. O corpo das respostas nunca vai para log (leva QR, hash e a apikey); toda falha vira
 * {@link ErroEvolution}. Sem retry.
 */
@Component
public class ClienteEvolution {

	private static final Logger log = LoggerFactory.getLogger("assistente");
	private static final Duration TIMEOUT = Duration.ofSeconds(15);

	private final String url;
	private final String chave;
	private static final Duration TIMEOUT_DO_STATUS = Duration.ofSeconds(5);

	private final CloseableHttpClient http = ClienteHttp.criar(TIMEOUT);
	private final CloseableHttpClient httpDoStatus = ClienteHttp.criar(TIMEOUT_DO_STATUS);
	private final ObjectMapper json = new ObjectMapper();

	ClienteEvolution(@Value("${assistente.evolution-url:}") String url,
			@Value("${assistente.evolution-key:}") String chave) {
		this.url = url.replaceAll("/+$", "");
		this.chave = chave;
	}

	@PreDestroy
	void fechar() throws java.io.IOException {
		http.close();
		httpDoStatus.close();
	}

	private record Resposta(int status, String corpo) {
		boolean sucesso() {
			return status >= 200 && status < 300;
		}
	}

	private Resposta chamar(String metodo, String caminho, String consulta) {
		return chamar(http, metodo, caminho, consulta);
	}

	private Resposta chamar(CloseableHttpClient cliente, String metodo, String caminho, String consulta) {
		Resposta r;
		try {
			var alvo = URI.create(url + caminho + (consulta == null ? "" : "?" + consulta));
			var pedido = ClassicHttpRequests.create(metodo, alvo);
			pedido.addHeader("apikey", chave);
			r = cliente.execute(pedido, resposta -> new Resposta(resposta.getCode(),
					resposta.getEntity() == null ? "" : EntityUtils.toString(resposta.getEntity(), StandardCharsets.UTF_8)));
		}
		catch (Exception e) {
			log.error("Evolution indisponível em {} {}: {}", metodo, caminho, e.getClass().getSimpleName());
			throw new ErroEvolution();
		}
		String corpo = r.corpo();
		if (corpo.contains("LICENSE_REQUIRED")) {
			log.error("A Evolution pede a ativação da licença ({} {}): ative no Manager", metodo, caminho);
			throw new ErroEvolution.Licenca();
		}
		return r;
	}

	private static void exigirSucesso(Resposta r, String metodo, String caminho) {
		if (!r.sucesso()) {
			log.error("A Evolution respondeu {} em {} {}", r.status(), metodo, caminho);
			throw new ErroEvolution();
		}
	}

	private JsonNode lerJson(Resposta r, String metodo, String caminho) {
		try {
			JsonNode no = json.readTree(r.corpo());
			if (no == null || no.isMissingNode()) {
				throw new IllegalArgumentException();
			}
			return no;
		}
		catch (RuntimeException e) {
			log.error("A Evolution devolveu uma resposta que não é JSON em {} {}", metodo, caminho);
			throw new ErroEvolution();
		}
	}

	private static String texto(JsonNode no) {
		return no != null && no.isString() && !no.asString().isEmpty() ? no.asString() : null;
	}

	private static String nomeDe(JsonNode item) {
		// 2.x: "name"; a 1.x vinha em {"instance": {"instanceName": ...}}
		String n = texto(item.get("name"));
		if (n == null) {
			n = texto(item.get("instanceName"));
		}
		if (n == null && item.get("instance") != null && item.get("instance").isObject()) {
			n = texto(item.get("instance").get("instanceName"));
		}
		return n;
	}

	/** A instância como a Evolution lista (com o ownerJid), ou vazio se não existe. */
	public Optional<JsonNode> buscar(String instancia) {
		String caminho = "/instance/fetchInstances";
		var r = chamar("GET", caminho, "instanceName=" + URLEncoder.encode(instancia, StandardCharsets.UTF_8));
		if (r.status() == 404) {
			return Optional.empty();
		}
		exigirSucesso(r, "GET", caminho);
		JsonNode corpo = lerJson(r, "GET", caminho);
		if (!corpo.isArray()) {
			log.error("A Evolution devolveu um formato inesperado em GET {}", caminho);
			throw new ErroEvolution();
		}
		// Pelo nome: se a versão ignorar o filtro e listar todas, as outras não contam
		for (JsonNode item : corpo) {
			if (item.isObject() && instancia.equals(nomeDe(item))) {
				return Optional.of(item);
			}
		}
		return Optional.empty();
	}

	public boolean existe(String instancia) {
		return buscar(instancia).isPresent();
	}

	/** O state cru da Evolution (open, connecting, close ou outro). */
	public String estado(String instancia) {
		return estado(http, instancia);
	}

	/** O estado para o topo do painel: o mesmo pedido, com o timeout de 5 s (canal.estado_conexao do Python). */
	public String estadoParaOStatus(String instancia) {
		return estado(httpDoStatus, instancia);
	}

	private String estado(CloseableHttpClient cliente, String instancia) {
		String caminho = "/instance/connectionState/" + instancia;
		var r = chamar(cliente, "GET", caminho, null);
		if (r.status() == 404) {
			throw new ErroEvolution.InstanciaInexistente();
		}
		exigirSucesso(r, "GET", caminho);
		JsonNode corpo = lerJson(r, "GET", caminho);
		JsonNode inst = corpo.get("instance");
		JsonNode estado = inst != null && inst.isObject() ? inst.get("state") : null;
		if (estado == null || !estado.isString()) {
			log.error("A Evolution devolveu um formato inesperado em GET {}", caminho);
			throw new ErroEvolution();
		}
		return estado.asString();
	}

	/** Logout do aparelho. Instância que já não estava conectada conta como sucesso. */
	public void desconectar(String instancia) {
		String caminho = "/instance/logout/" + instancia;
		var r = chamar("DELETE", caminho, null);
		if ((r.status() == 400 || r.status() == 404) && r.corpo().toLowerCase().contains("not connected")) {
			return;
		}
		if (r.status() == 404) {
			throw new ErroEvolution.InstanciaInexistente();
		}
		exigirSucesso(r, "DELETE", caminho);
	}

	/** Exclui a instância. False se ela não existe na Evolution (404). */
	public boolean excluir(String instancia) {
		String caminho = "/instance/delete/" + instancia;
		var r = chamar("DELETE", caminho, null);
		if (r.status() == 404) {
			return false;
		}
		exigirSucesso(r, "DELETE", caminho);
		return true;
	}
}
