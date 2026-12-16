package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.hc.client5.http.classic.methods.ClassicHttpRequests;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.http.ClienteHttp;
import jakarta.annotation.PreDestroy;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O cliente HTTP do Asaas (spec A, D13; ADR-008): sem biblioteca do provedor, um pedido por chamada, sem redirecionamento, prazo de 10 s. A chave vai só no cabeçalho
 * {@code access_token} (nunca em URL, log, exceção, resposta ou banco), com o {@code User-Agent} fixo. {@code 2xx} = ok; {@code 401/403} = chave recusada ({@code ERROR} sem corpo);
 * {@code 400} = {@code ERROR} só com os códigos de erro do Asaas ({@code errors[].code}); {@code 429}, {@code 5xx}, conexão e prazo = falha temporária. Só existe com
 * {@code assistente.cobranca.asaas.ativo}. A criação é idempotente pelo {@code externalReference} (o Asaas não tem chave de idempotência): quem chama procura antes de criar.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.cobranca.asaas.ativo", havingValue = "true")
public class ClienteDoAsaas {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final int PAGINA = 100;
	private static final int LIMITE_DA_DESCRICAO = 200;
	private static final int PAGINAS_NO_MAXIMO = 50;

	private final ConfigDoAsaas config;
	private final CloseableHttpClient http;

	ClienteDoAsaas(ConfigDoAsaas config) {
		this.config = config;
		this.http = ClienteHttp.criar(config.prazo());
	}

	@PreDestroy
	void fechar() throws IOException {
		http.close();
	}

	private JsonNode chamar(String metodo, String caminho, @Nullable Map<String, Object> corpo) {
		var pedido = ClassicHttpRequests.create(metodo, URI.create(config.url() + caminho));
		pedido.addHeader("access_token", config.chave());
		pedido.addHeader("User-Agent", config.userAgent());
		pedido.addHeader("Accept", "application/json");
		if (corpo != null) {
			pedido.setEntity(new StringEntity(JSON.writeValueAsString(corpo), ContentType.APPLICATION_JSON));
		}
		int status;
		String texto;
		try {
			var lida = http.execute(pedido,
					r -> new Object[]{r.getCode(), r.getEntity() == null ? "" : EntityUtils.toString(r.getEntity(), StandardCharsets.UTF_8)});
			status = (Integer) lida[0];
			texto = (String) lida[1];
		}
		catch (IOException | RuntimeException erro) {
			// A mensagem da exceção pode trazer a URL ou o cabeçalho; só o tipo vai adiante
			throw new FalhaNoAsaas("O Asaas não respondeu (" + erro.getClass().getSimpleName() + ")", 0, true);
		}
		if (status >= 200 && status < 300) {
			try {
				return texto.isBlank() ? JSON.createObjectNode() : JSON.readTree(texto);
			}
			catch (RuntimeException naoEJson) {
				throw new FalhaNoAsaas("O Asaas respondeu algo que não é JSON", status, true);
			}
		}
		if (status == 401 || status == 403) {
			LOG.error("Asaas recusou a chave ({} em {} {})", status, metodo, rotulo(caminho));
			throw new FalhaNoAsaas("O Asaas recusou a chave", status, false);
		}
		if (status == 404) {
			throw new FalhaNoAsaas("O Asaas não achou o recurso", 404, false);
		}
		if (status == 429 || status >= 500) {
			throw new FalhaNoAsaas("O Asaas respondeu " + status, status, true);
		}
		LOG.error("Asaas recusou o pedido {} {} ({}): códigos {}; descrições {}", metodo, rotulo(caminho), status, codigos(texto), descricoes(texto, corpo));
		throw new FalhaNoAsaas("O Asaas recusou o pedido (" + status + ")", status, false);
	}

	/** O caminho sem a consulta e sem ids: vai para o log. */
	private static String rotulo(String caminho) {
		int q = caminho.indexOf('?');
		return (q < 0 ? caminho : caminho.substring(0, q)).replaceAll("/[A-Za-z]{2,5}_[A-Za-z0-9]+", "/{id}");
	}

	/**
	 * As descrições de erro do Asaas ({@code errors[].description}) para o log (DAS3.5), mascaradas porque podem ecoar dado do cliente: primeiro cada valor de texto do corpo enviado
	 * (3 ou mais caracteres, sem diferenciar maiúsculas: nome, documento, e-mail, telefone, endereço...) vira {@code ***}; depois e-mail vira {@code ***@***} e sequência de 3 ou mais dígitos
	 * vira {@code ***}; cada uma é cortada em 200 caracteres. Nunca vão para a {@link FalhaNoAsaas}.
	 */
	static List<String> descricoes(String texto, @Nullable Map<String, Object> corpo) {
		var valores = new ArrayList<String>();
		coletarTextos(corpo, valores);
		// os mais longos primeiro: o nome inteiro some antes de um pedaço dele
		valores.sort((a, b) -> Integer.compare(b.length(), a.length()));
		var lista = new ArrayList<String>();
		try {
			JsonNode erros = JSON.readTree(texto).get("errors");
			if (erros != null && erros.isArray()) {
				for (JsonNode e : erros) {
					JsonNode descricao = e.get("description");
					if (descricao != null && descricao.isString()) {
						String mascarada = descricao.asString();
						for (String valor : valores) {
							mascarada = mascarada.replaceAll("(?iu)" + java.util.regex.Pattern.quote(valor), "***");
						}
						mascarada = mascarada.replaceAll("[^\\s@]+@[^\\s@]+", "***@***").replaceAll("\\d{3,}", "***");
						lista.add(mascarada.length() > LIMITE_DA_DESCRICAO ? mascarada.substring(0, LIMITE_DA_DESCRICAO) : mascarada);
					}
				}
			}
		}
		catch (RuntimeException naoEJson) {
			// sem descrições
		}
		return lista;
	}

	private static void coletarTextos(@Nullable Object no, List<String> saida) {
		if (no instanceof String s) {
			if (s.strip().length() >= 3) {
				saida.add(s.strip());
			}
		}
		else if (no instanceof Map<?, ?> m) {
			m.values().forEach(v -> coletarTextos(v, saida));
		}
		else if (no instanceof Iterable<?> i) {
			i.forEach(v -> coletarTextos(v, saida));
		}
	}

	/** Os códigos de erro do Asaas ({@code errors[].code}). */
	private static List<String> codigos(String texto) {
		var lista = new ArrayList<String>();
		try {
			JsonNode erros = JSON.readTree(texto).get("errors");
			if (erros != null && erros.isArray()) {
				for (JsonNode e : erros) {
					JsonNode codigo = e.get("code");
					lista.add(codigo == null ? "?" : codigo.asString());
				}
			}
		}
		catch (RuntimeException naoEJson) {
			// sem códigos
		}
		return lista;
	}

	private static String q(String valor) {
		return URLEncoder.encode(valor, StandardCharsets.UTF_8);
	}

	private List<JsonNode> paginado(String caminho, String filtro) {
		var itens = new ArrayList<JsonNode>();
		for (int pagina = 0; pagina < PAGINAS_NO_MAXIMO; pagina++) {
			JsonNode resposta = chamar("GET", caminho + (caminho.contains("?") ? "&" : "?") + filtro + "&limit=" + PAGINA + "&offset=" + pagina * PAGINA, null);
			JsonNode dados = resposta.get("data");
			if (dados != null && dados.isArray()) {
				dados.forEach(itens::add);
			}
			JsonNode mais = resposta.get("hasMore");
			if (mais == null || !mais.asBoolean(false)) {
				break;
			}
		}
		return itens;
	}

	public Optional<JsonNode> buscarCliente(String externalReference) {
		return paginado("/customers", "externalReference=" + q(externalReference)).stream().findFirst();
	}

	public JsonNode criarCliente(Map<String, Object> corpo) {
		return chamar("POST", "/customers", corpo);
	}

	/** Atualiza o cliente já criado: no Asaas a atualização é {@code POST /customers/{id}} (o mesmo verbo das de assinatura e cobrança). */
	public JsonNode atualizarCliente(String asaasClienteId, Map<String, Object> corpo) {
		return chamar("POST", "/customers/" + q(asaasClienteId), corpo);
	}

	public Optional<JsonNode> buscarAssinatura(String externalReference) {
		return paginado("/subscriptions", "externalReference=" + q(externalReference)).stream().findFirst();
	}

	public JsonNode criarAssinatura(Map<String, Object> corpo) {
		return chamar("POST", "/subscriptions", corpo);
	}

	/** A assinatura agora (a fonte da verdade da ligação pelo checkout, spec AS DAS.2). */
	public JsonNode assinatura(String asaasAssinaturaId) {
		return chamar("GET", "/subscriptions/" + q(asaasAssinaturaId), null);
	}

	/** As assinaturas de um cliente do Asaas (a conciliação acha a do checkout pelo {@code checkoutSession}). */
	public List<JsonNode> assinaturasDoCliente(String asaasClienteId) {
		return paginado("/subscriptions", "customer=" + q(asaasClienteId));
	}

	/** O checkout recorrente (spec AS DAS.2): a resposta traz {@code id} e {@code link}. */
	public JsonNode criarCheckout(Map<String, Object> corpo) {
		return chamar("POST", "/checkouts", corpo);
	}

	/** O parcelamento no cartão (spec AS DAS.4): {@code POST /payments} com {@code installmentCount}; a resposta é a 1ª parcela, com {@code installment} e {@code invoiceUrl}. */
	public JsonNode criarParcelamento(Map<String, Object> corpo) {
		return chamar("POST", "/payments", corpo);
	}

	/** Uma cobrança pelo {@code externalReference} (a criação do parcelamento é idempotente por ele). */
	public Optional<JsonNode> cobrancaPorReferencia(String externalReference) {
		return paginado("/payments", "externalReference=" + q(externalReference)).stream().findFirst();
	}

	/** As cobranças (parcelas) de um parcelamento. */
	public List<JsonNode> cobrancasDoParcelamento(String asaasParcelamentoId) {
		return paginado("/payments", "installment=" + q(asaasParcelamentoId));
	}

	/** As cobranças geradas por uma assinatura. */
	public List<JsonNode> cobrancasDaAssinatura(String asaasAssinaturaId) {
		return paginado("/payments", "subscription=" + q(asaasAssinaturaId));
	}

	/** Todas as cobranças de um cliente do Asaas (as da assinatura e as avulsas). */
	public List<JsonNode> cobrancasDoCliente(String asaasClienteId) {
		return paginado("/payments", "customer=" + q(asaasClienteId));
	}

	/** A cobrança agora. Um {@code 404} é falha (a URL errada, por exemplo): cobrança removida vem com {@code deleted: true}, nunca como 404. */
	public JsonNode cobranca(String asaasCobrancaId) {
		return chamar("GET", "/payments/" + q(asaasCobrancaId), null);
	}

	public void cancelarAssinatura(String asaasAssinaturaId) {
		try {
			chamar("DELETE", "/subscriptions/" + q(asaasAssinaturaId), null);
		}
		catch (FalhaNoAsaas falha) {
			// Já removida lá: o objetivo está cumprido
			if (falha.status() != 404) {
				throw falha;
			}
		}
	}

	/** Muda o {@code value} da assinatura para os próximos ciclos, sem mexer nas cobranças pendentes (cada uma é corrigida à parte, D15b). */
	public void atualizarValorDaAssinatura(String asaasAssinaturaId, long centavos) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("value", MapaDoAsaas.decimal(centavos));
		corpo.put("updatePendingPayments", false);
		chamar("POST", "/subscriptions/" + q(asaasAssinaturaId), corpo);
	}

	public void atualizarValorDaCobranca(String asaasCobrancaId, long centavos) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("value", MapaDoAsaas.decimal(centavos));
		chamar("POST", "/payments/" + q(asaasCobrancaId), corpo);
	}
}
