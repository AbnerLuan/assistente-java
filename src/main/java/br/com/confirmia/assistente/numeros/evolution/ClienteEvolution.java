package br.com.confirmia.assistente.numeros.evolution;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.apache.hc.client5.http.classic.methods.ClassicHttpRequests;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.nucleo.PythonTexto;

import jakarta.annotation.PreDestroy;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Cliente das rotas administrativas da Evolution 2.4 (evolution_admin.py): existe?, criar, QR, estado, logout, excluir e
 * fetchInstances. O corpo das respostas nunca vai para log (leva QR, hash e a apikey); toda falha vira
 * {@link ErroEvolution}. Sem retry.
 */
@Component
public class ClienteEvolution {

	private static final Logger log = LoggerFactory.getLogger(ClienteEvolution.class);
	private static final Duration TIMEOUT = Duration.ofSeconds(15);

	private final String url;
	private final String chave;
	private static final Duration TIMEOUT_DO_STATUS = Duration.ofSeconds(5);

	private final CloseableHttpClient http = ClienteHttp.criar(TIMEOUT);
	private final CloseableHttpClient httpDoStatus = ClienteHttp.criar(TIMEOUT_DO_STATUS);
	// Listar os grupos é lento com muitos grupos (a Evolution consulta o WhatsApp): evolution_admin.TIMEOUT_GRUPOS
	private static final Duration TIMEOUT_DOS_GRUPOS = Duration.ofSeconds(30);
	private static final Pattern JID_DE_GRUPO = Pattern.compile("[0-9]+(-[0-9]+)?@g\\.us");
	private static final int LIMITE_NOME_GRUPO = 100;
	private final CloseableHttpClient httpDosGrupos = ClienteHttp.criar(TIMEOUT_DOS_GRUPOS);
	private final ObjectMapper json = new ObjectMapper();

	// Só data URL de imagem em base64 é o que o painel põe no <img> (evolution_admin.py:20-21)
	private static final Pattern QR_DATA_URL = Pattern.compile("data:image/(png|jpeg|webp|gif);base64,[A-Za-z0-9+/]+={0,2}");
	private static final Pattern SO_BASE64 = Pattern.compile("[A-Za-z0-9+/]+={0,2}");
	private static final ObjectMapper MAPEADOR = new ObjectMapper();

	/** O que o connect devolve: "open" (já conectada) ou "connecting" com o QR (ou null se ainda não foi gerado). */
	public record ResultadoDoQr(String estado, String qr) {
	}

	/** Uma instância como a Evolution lista, só com o que o bot usa: nunca o token. */
	public record InstanciaDaEvolution(String name, String ownerJid, String connectionStatus) {
	}

	ClienteEvolution(@Value("${assistente.evolution-url:}") String url,
			@Value("${assistente.evolution-key:}") String chave) {
		this.url = url.replaceAll("/+$", "");
		this.chave = chave;
	}

	@PreDestroy
	void fechar() throws java.io.IOException {
		http.close();
		httpDoStatus.close();
		httpDosGrupos.close();
	}

	private record Resposta(int status, String corpo) {
		boolean sucesso() {
			return status >= 200 && status < 300;
		}
	}

	private Resposta chamar(String metodo, String caminho, String consulta) {
		return chamar(http, metodo, caminho, consulta, null);
	}

	private Resposta chamar(CloseableHttpClient cliente, String metodo, String caminho, String consulta) {
		return chamar(cliente, metodo, caminho, consulta, null);
	}

	private Resposta chamar(CloseableHttpClient cliente, String metodo, String caminho, String consulta, String corpoJson) {
		Resposta r;
		try {
			var alvo = URI.create(url + caminho + (consulta == null ? "" : "?" + consulta));
			var pedido = ClassicHttpRequests.create(metodo, alvo);
			pedido.addHeader("apikey", chave);
			if (corpoJson != null) {
				pedido.setEntity(new StringEntity(corpoJson, ContentType.APPLICATION_JSON));
			}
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

	// --- spec 07: criar, QR e a lista de instâncias ---

	/**
	 * Cria a instância (Baileys, com QR) com o token escolhido por quem chama: na Evolution compartilhada, é ele que
	 * prova depois que a instância foi criada por este bot. Devolve o QR que já vem na criação, se vier.
	 */
	public String criar(String instancia, String token) {
		String caminho = "/instance/create";
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("instanceName", instancia);
		corpo.put("token", token);
		corpo.put("integration", "WHATSAPP-BAILEYS");
		corpo.put("qrcode", true);
		var r = chamar(http, "POST", caminho, null, json.writeValueAsString(corpo));
		if ((r.status() == 400 || r.status() == 403 || r.status() == 409)
				&& r.corpo().toLowerCase(Locale.ROOT).contains("already in use")) {
			throw new InstanciaJaExiste();
		}
		exigirSucesso(r, "POST", caminho);
		try {
			return qrDe(json.readTree(r.corpo()));
		}
		catch (RuntimeException e) {
			// Já foi criada: sem o QR daqui, ele vem do connect
			return null;
		}
	}

	/** GET /instance/connect: o único pedido que abre pareamento; só a MaquinaDeConexao o chama. */
	public ResultadoDoQr qr(String instancia) {
		String caminho = "/instance/connect/" + instancia;
		var r = chamar("GET", caminho, null);
		if (r.status() == 404) {
			throw new ErroEvolution.InstanciaInexistente();
		}
		exigirSucesso(r, "GET", caminho);
		JsonNode corpo = lerJson(r, "GET", caminho);
		if (!corpo.isObject()) {
			log.error("A Evolution devolveu um formato inesperado em GET {}", caminho);
			throw new ErroEvolution();
		}
		JsonNode inst = corpo.get("instance");
		JsonNode estado = inst != null && inst.isObject() ? inst.get("state") : null;
		if (estado != null && estado.isString() && estado.asString().equals("open")) {
			return new ResultadoDoQr("open", null);
		}
		return new ResultadoDoQr("connecting", qrDe(corpo));
	}

	/**
	 * O {@code _grupos_de} do evolution_admin.py: a lista crua, ou a lista dentro de {@code groups}, {@code data} ou
	 * {@code response}; null se o corpo não tem nenhuma. O formato da 2.4.0-rc2 não foi confirmado.
	 */
	public static List<JsonNode> gruposDe(JsonNode corpo) {
		if (corpo == null) {
			return null;
		}
		if (corpo.isArray()) {
			return lista(corpo);
		}
		if (corpo.isObject()) {
			for (String chave : List.of("groups", "data", "response")) {
				JsonNode valor = corpo.get(chave);
				if (valor != null && valor.isArray()) {
					return lista(valor);
				}
			}
		}
		return null;
	}

	private static List<JsonNode> lista(JsonNode array) {
		var itens = new ArrayList<JsonNode>();
		array.forEach(itens::add);
		return itens;
	}

	/**
	 * Os grupos de que a instância participa, {@code [{"jid": ..., "nome": ...}]} por {@code (nome.casefold(), jid)}
	 * (evolution_admin.listar_grupos). Tolerante: o item sem jid de grupo é ignorado; sem nome, o nome é o jid; o jid repetido
	 * fica com o último. Falha da Evolution vira {@link ErroEvolution}; o corpo nunca vai para log.
	 */
	public List<Map<String, Object>> listarGrupos(String instancia) {
		String caminho = "/group/fetchAllGroups/" + instancia;
		var r = chamar(httpDosGrupos, "GET", caminho, "getParticipants=false");
		if (r.status() == 404 && r.corpo().toLowerCase(Locale.ROOT).contains("instance")) {
			throw new ErroEvolution.InstanciaInexistente();
		}
		exigirSucesso(r, "GET", caminho);
		List<JsonNode> itens = gruposDe(lerJson(r, "GET", caminho));
		if (itens == null) {
			log.error("A Evolution devolveu um formato inesperado em GET {}", caminho);
			throw new ErroEvolution();
		}
		var grupos = new LinkedHashMap<String, String>();
		for (JsonNode item : itens) {
			if (!item.isObject()) {
				continue;
			}
			JsonNode id = item.get("id");
			JsonNode jidBruto = id != null && id.isString() ? id : item.get("remoteJid");
			if (jidBruto == null || !jidBruto.isString()
					|| !JID_DE_GRUPO.matcher(PythonTexto.strip(jidBruto.asString())).matches()) {
				continue;
			}
			String jid = PythonTexto.strip(jidBruto.asString());
			JsonNode subject = item.get("subject");
			JsonNode nomeBruto = subject != null && subject.isString() ? subject : item.get("name");
			String nome = nomeBruto != null && nomeBruto.isString() ? umaLinha(nomeBruto.asString()) : "";
			String cortado = nome.codePointCount(0, nome.length()) > LIMITE_NOME_GRUPO
					? nome.substring(0, nome.offsetByCodePoints(0, LIMITE_NOME_GRUPO)) : nome;
			grupos.put(jid, cortado.isEmpty() ? jid : cortado);
		}
		var saida = new ArrayList<Map<String, Object>>();
		grupos.forEach((jid, nome) -> {
			var grupo = new LinkedHashMap<String, Object>();
			grupo.put("jid", jid);
			grupo.put("nome", nome);
			saida.add(grupo);
		});
		saida.sort((a, b) -> {
			int c = PorPontoDeCodigo.comparar(PythonTexto.casefold((String) a.get("nome")), PythonTexto.casefold((String) b.get("nome")));
			return c != 0 ? c : PorPontoDeCodigo.comparar((String) a.get("jid"), (String) b.get("jid"));
		});
		return saida;
	}

	/** O {@code " ".join(texto.split())} do Python. */
	private static String umaLinha(String texto) {
		var palavras = new ArrayList<String>();
		var atual = new StringBuilder();
		for (int i = 0; i < texto.length();) {
			int c = texto.codePointAt(i);
			i += Character.charCount(c);
			if (PythonTexto.espaco(c)) {
				if (!atual.isEmpty()) {
					palavras.add(atual.toString());
					atual.setLength(0);
				}
			}
			else {
				atual.appendCodePoint(c);
			}
		}
		if (!atual.isEmpty()) {
			palavras.add(atual.toString());
		}
		return String.join(" ", palavras);
	}

	/** A comparação de {@code str} do Python: por ponto de código (o {@code compareTo} do Java compara unidades UTF-16). */
	private static final class PorPontoDeCodigo {

		static int comparar(String a, String b) {
			int i = 0;
			int j = 0;
			while (i < a.length() && j < b.length()) {
				int x = a.codePointAt(i);
				int y = b.codePointAt(j);
				if (x != y) {
					return Integer.compare(x, y);
				}
				i += Character.charCount(x);
				j += Character.charCount(y);
			}
			return Integer.compare(a.length() - i, b.length() - j);
		}
	}

	/** Todas as instâncias da Evolution (compartilhada pelos dois perfis), sem o token. */
	public List<InstanciaDaEvolution> instancias() {
		String caminho = "/instance/fetchInstances";
		var r = chamar("GET", caminho, null);
		exigirSucesso(r, "GET", caminho);
		JsonNode corpo = lerJson(r, "GET", caminho);
		if (!corpo.isArray()) {
			log.error("A Evolution devolveu um formato inesperado em GET {}", caminho);
			throw new ErroEvolution();
		}
		var saida = new ArrayList<InstanciaDaEvolution>();
		for (JsonNode item : corpo) {
			if (!item.isObject()) {
				continue;
			}
			JsonNode nome = primeiroVerdadeiro(item.get("name"), item.get("instanceName"),
					item.get("instance") != null && item.get("instance").isObject() ? item.get("instance").get("instanceName") : null);
			if (nome == null || !nome.isString() || nome.asString().isEmpty()) {
				continue;
			}
			saida.add(new InstanciaDaEvolution(nome.asString(), texto(item.get("ownerJid")), textoQualquer(item.get("connectionStatus"))));
		}
		return saida;
	}

	/** O `a or b or c` do Python: o primeiro valor "verdadeiro" (ou o último, falso, se nenhum). */
	private static JsonNode primeiroVerdadeiro(JsonNode... valores) {
		JsonNode ultimo = null;
		for (JsonNode v : valores) {
			if (verdadeiro(v)) {
				return v;
			}
			ultimo = v;
		}
		return ultimo;
	}

	private static String textoQualquer(JsonNode no) {
		return no != null && no.isString() ? no.asString() : null;
	}

	/** O bool() do Python sobre um valor JSON. */
	public static boolean verdadeiro(JsonNode no) {
		if (no == null || no.isNull() || no.isMissingNode()) {
			return false;
		}
		if (no.isBoolean()) {
			return no.asBoolean();
		}
		if (no.isNumber()) {
			return no.decimalValue().signum() != 0;
		}
		if (no.isString()) {
			return !no.asString().isEmpty();
		}
		return no.size() > 0;
	}

	/** Data URL do QR em {"base64": ...} (connect) ou {"qrcode": {"base64": ...}} (create); qualquer outra forma é null. */
	public static String qrDe(JsonNode corpo) {
		if (corpo == null || !corpo.isObject()) {
			return null;
		}
		JsonNode valor = corpo.get("base64");
		if ((valor == null || valor.isNull()) && corpo.get("qrcode") != null && corpo.get("qrcode").isObject()) {
			valor = corpo.get("qrcode").get("base64");
		}
		if (valor == null || !valor.isString() || valor.asString().isEmpty()) {
			return null;
		}
		String v = valor.asString();
		if (QR_DATA_URL.matcher(v).matches()) {
			return v;
		}
		return SO_BASE64.matcher(v).matches() ? "data:image/png;base64," + v : null;
	}

	/** O QR do data do qrcode.updated: {"qrcode": {"base64"}} (v2), {"base64"} ou {"qrcode": "<base64>"}. */
	public static String qrDoEvento(JsonNode dados) {
		if (dados != null && dados.isObject() && dados.get("qrcode") != null && dados.get("qrcode").isString()) {
			var objeto = MAPEADOR.createObjectNode();
			objeto.put("base64", dados.get("qrcode").asString());
			dados = objeto;
		}
		return qrDe(dados);
	}

	/** O token da instância como o fetchInstances devolve: "token", "hash" (texto) ou "hash.apikey" (1.x). */
	public static String tokenDe(JsonNode item) {
		if (item == null || !item.isObject()) {
			return null;
		}
		JsonNode valor = item.get("token");
		if (valor == null || valor.isNull()) {
			valor = item.get("hash");
		}
		if (valor != null && valor.isObject()) {
			valor = valor.get("apikey");
		}
		return valor != null && valor.isString() && !valor.asString().isEmpty() ? valor.asString() : null;
	}
}
