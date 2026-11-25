package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.numeros.EvolutionFalsa;
import br.com.confirmia.assistente.numeros.HealthchecksFalso;
import br.com.confirmia.assistente.numeros.NumerosComEvolution;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import tools.jackson.databind.JsonNode;

/**
 * Base dos testes da spec 07 (conexao): a EvolutionFalsa no loopback, o healthchecks falso no loopback, o relogio de
 * calendario e o monotonico de teste andando juntos ({@code relogio.avancar}), o estado em memoria zerado a cada teste.
 * Instancias sinteticas: teste (principal), b, c, joao-vendas (PESSOAL) e atend-* (ATENDIMENTO) via {@link #inst}.
 */
public abstract class BaseDeConexao extends NumerosComEvolution {

	public static final String JID_A = "5500000000001@s.whatsapp.net";
	public static final String JID_B = "5500000000002@s.whatsapp.net";
	public static final String LID_A = "100000000000001@lid";

	@DynamicPropertySource
	static void healthchecksVivo(DynamicPropertyRegistry registro) {
		registro.add("assistente.hc-numeros-url", () -> HealthchecksFalso.compartilhado().url());
	}

	@Autowired
	protected EstadoDasConexoes estado;
	@Autowired
	protected MaquinaDeConexao maquina;
	@Autowired
	protected VerificacaoDosNumeros verificacao;
	@Autowired
	protected RepositorioDeNumeros repositorio;
	protected final HealthchecksFalso hc = HealthchecksFalso.compartilhado();

	/** O dono do principal: nenhum teste usa este JID em outra instancia (evita aviso de pareamento duplicado). */
	public static final String JID_PRINCIPAL = "5500000000090@s.whatsapp.net";

	/**
	 * O principal (semeado pela BaseDeNumeros) comeca conectado e aberto na Evolution falsa: assim a verificacao
	 * periodica nao o trata como problema. Quem precisa de outro cenario chama {@link #semPrincipal()}.
	 */
	@BeforeEach
	void zerarConexao() {
		hc.zerar();
		evo.instancia(principal(), "open", JID_PRINCIPAL);
		jdbc.sql("UPDATE numero SET status = 'conectado', status_em = '2026-10-12T10:00:00' WHERE id = ?")
				.param(idDoPrincipal).update();
	}

	/** Tira o principal do banco e da Evolution falsa (cenarios com zero numeros ou so os do teste). */
	protected void semPrincipal() {
		evo.instancias().remove(principal());
		jdbc.sql("DELETE FROM numero WHERE id = ?").param(idDoPrincipal).update();
	}

	// --- tempo (calendario e monotonico andam juntos) ---

	private static final java.time.format.DateTimeFormatter ISO_EM_SEGUNDOS = java.time.format.DateTimeFormatter
			.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	/** O instante do relogio de teste mais os segundos dados, no formato do banco e da API (sem fuso, em segundos). */
	protected String agoraMais(long segundos) {
		return java.time.LocalDateTime.ofInstant(relogio.instant(), br.com.confirmia.assistente.base.teste.RelogioDeTeste.ZONA)
				.plusSeconds(segundos).format(ISO_EM_SEGUNDOS);
	}

	protected String ha(int minutos) {
		return agoraMais(-60L * minutos);
	}

	protected void avancar(long segundos) {
		relogio.avancar(Duration.ofSeconds(segundos));
	}

	// --- dados ---

	/** Semeia o numero (status desconhecido) e poe a instancia na Evolution falsa no estado dado. */
	protected long numero(String instancia, String estadoNaEvolution) {
		evo.instancia(instancia, estadoNaEvolution, null);
		return semearNumero(instancia);
	}

	protected long numero(String instancia, String estadoNaEvolution, String status, String statusEm) {
		evo.instancia(instancia, estadoNaEvolution, null);
		return semearNumero(instancia, status, statusEm);
	}

	protected Numero num(long id) {
		return repositorio.achar(id).orElseThrow();
	}

	protected String statusDe(long id) {
		return (String) linha(id).get("status");
	}

	protected static String qrPng(int n) {
		return "data:image/png;base64," + EvolutionFalsa.qr(n);
	}

	protected int connects() {
		return evo.chamadas("connect").size();
	}

	/** As rotas da Evolution falsa, na ordem em que chegaram (fetch, create, webhook, state...). */
	protected List<String> ordem() {
		return evo.pedidos().stream().map(p -> rotaDe(p)).toList();
	}

	private static String rotaDe(EvolutionFalsa.Pedido p) {
		String c = p.caminho();
		if (c.startsWith("/instance/fetchInstances")) {
			return "fetch";
		}
		if (c.equals("/instance/create")) {
			return "create";
		}
		if (c.startsWith("/instance/connectionState/")) {
			return "state";
		}
		if (c.startsWith("/instance/connect/")) {
			return "connect";
		}
		if (c.startsWith("/instance/logout/")) {
			return "logout";
		}
		if (c.startsWith("/instance/delete/")) {
			return "delete";
		}
		if (c.startsWith("/webhook/set/")) {
			return "webhook";
		}
		return c;
	}

	// --- rotas ---

	protected MvcResult conectarNovo(String instancia, String apelido) {
		return post("/api/numeros/conectar-novo", corpoJson("instancia", instancia, "apelido", apelido));
	}

	protected MvcResult qr(long id) {
		return get("/api/numeros/" + id + "/qr");
	}

	protected MvcResult reconectar(long id) {
		return post("/api/numeros/" + id + "/reconectar", null);
	}

	/** O motivo de GET /api/numeros para o numero (texto) ou null. */
	protected String motivoDe(long id) {
		JsonNode n = numeroDaLista(id);
		return n.get("motivo").isNull() ? null : n.get("motivo").asString();
	}

	protected String avisoDe(long id) {
		JsonNode n = numeroDaLista(id);
		return n.get("aviso").isNull() ? null : n.get("aviso").asString();
	}

	protected String proximaTentativaDe(long id) {
		JsonNode n = numeroDaLista(id);
		return n.get("proxima_tentativa").isNull() ? null : n.get("proxima_tentativa").asString();
	}

	// --- eventos do webhook (direto na maquina: sincrono; pelo HTTP: ver postarEvento) ---

	protected static JsonNode no(Object valor) {
		return JSON.valueToTree(valor);
	}

	protected static Map<String, Object> mapa(Object... pares) {
		var m = new LinkedHashMap<String, Object>();
		for (int i = 0; i < pares.length; i += 2) {
			m.put((String) pares[i], pares[i + 1]);
		}
		return m;
	}

	/** connection.update direto na maquina (D8): state e statusReason. */
	protected void conexao(long id, String state, Object statusReason) {
		var dados = mapa("state", state);
		if (statusReason != null) {
			dados.put("statusReason", statusReason);
		}
		maquina.atualizarStatus(num(id), no(dados));
	}

	protected void conexao(long id, String state) {
		conexao(id, state, null);
	}

	/** qrcode.updated direto na maquina, no formato {"qrcode": {"base64": ...}}. */
	protected void qrcode(long id, String dataUrl) {
		maquina.guardarQr(num(id), no(mapa("qrcode", mapa("base64", dataUrl))));
	}

	/** O token HMAC da instancia (base64url sem padding), calculado aqui com o segredo dos testes. */
	protected static String tokenDoWebhook(String instancia) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(SEGREDO_DO_WEBHOOK.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return Base64.getUrlEncoder().withoutPadding()
					.encodeToString(mac.doFinal(instancia.getBytes(StandardCharsets.UTF_8)));
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}

	/** Posta o evento no receptor da spec 03 e devolve a resposta (quem chama confere o 200). */
	protected MvcResult postarEventoCru(String instancia, String token, Object corpo) {
		String json = corpo instanceof String s ? s : JSON.writeValueAsString(corpo);
		return chamar(MockMvcRequestBuilders.post("/webhook/evolution/" + instancia + "/" + token)
				.contentType(MediaType.APPLICATION_JSON).content(json.getBytes(StandardCharsets.UTF_8)));
	}

	protected MvcResult postarEvento(String instancia, String evento, Object data) {
		return postarEventoCru(instancia, tokenDoWebhook(instancia), mapa("event", evento, "instance", instancia, "data", data));
	}

	/** Da um prazo curto para o processamento em segundo plano do webhook assentar (para "nao aconteceu"). */
	protected void assentar() {
		Awaitility.await().pollInSameThread().pollDelay(Duration.ofMillis(400)).atMost(Duration.ofSeconds(5)).until(() -> true);
	}

	protected static void esperar(java.util.function.BooleanSupplier condicao) {
		Awaitility.await().pollInSameThread().atMost(Duration.ofSeconds(10)).until(condicao::getAsBoolean);
	}

	protected void esperar200(MvcResult r) {
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(texto(r)).isEqualTo("{\"ok\":true}");
	}
}
