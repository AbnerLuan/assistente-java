package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.nucleo.Segredos;
import br.com.confirmia.assistente.painel.BaseDePainel;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import tools.jackson.databind.JsonNode;

/**
 * Base dos testes da spec 09 (passe entre painéis), de caixa-preta: HTTP por MockMvc, banco por SQL, tempo pelo
 * {@code RelogioDeTeste}. O recurso fica LIGADO em cada teste por {@code @MockitoSpyBean Segredos} (D15): a produção tem
 * de ler {@code Segredos.painelMasterSecret()} e {@code painelOutroUrl()} a cada pedido, nunca guardá-los na subida.
 * Os testes que querem o recurso desligado ou com outra configuração chamam {@link #configurar}.
 *
 * <p>
 * Em todo teste (CA09.12): o log fica em DEBUG em todos os loggers e, no fim, nem o PAINEL_MASTER_SECRET, nem os passes
 * criados ou recebidos (registrados por {@link #registrar}), nem a assinatura ou o payload sozinhos aparecem no log nem no
 * despejo do SQLite.
 *
 * <p>
 * O perfil é o do contexto (PESSOAL por padrão; as subclasses de ATENDIMENTO usam
 * {@code @TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})}).
 */
@ExtendWith(OutputCaptureExtension.class)
public abstract class PasseBase extends BaseDePainel {

	public static final String MASTER = "segredo-mestre-dos-dois-paineis-com-mais-de-32-bytes";
	public static final String URL_ATENDIMENTO = "https://atendimento.exemplo.invalid";
	public static final String URL_PESSOAL = "https://painel.exemplo.invalid";
	/** O JWT_SECRET da outra instalação (o do contexto é o {@code TesteBase.SEGREDO}). */
	public static final String JWT_ATENDIMENTO = "segredo-jwt-do-atendimento-tambem-com-mais-de-32";
	public static final String PASSE_INVALIDO = "Passe inválido ou expirado";
	public static final String URL_PASSE = "/api/auth/passe";
	public static final String URL_TROCAR = "/api/auth/passe/trocar";
	/** Base64url do cabeçalho {"alg":"HS256","typ":"JWT"} como o PyJWT 2.15.1 o escreve (chaves ordenadas). */
	public static final String CABECALHO_HS256 = "{\"alg\":\"HS256\",\"typ\":\"JWT\"}";
	public static final String CABECALHO_PYJWT = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9";

	private static final AtomicLong SEQ = new AtomicLong();
	private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

	@MockitoSpyBean
	protected Segredos segredos;

	private final List<String> passes = new ArrayList<>();
	private Level nivelAnterior;

	/** Texto JSON cru (NaN, 1e400, número enorme): o serializador de {@link #jsonDe} o escreve como está. */
	public record Cru(String texto) {
	}

	@BeforeEach
	void ligarOPasseEPorOLogEmDebug() {
		configurar(MASTER, urlDoOutro());
		Logger raiz = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
		nivelAnterior = raiz.getLevel();
		raiz.setLevel(Level.DEBUG);
		((Logger) LoggerFactory.getLogger("org.springframework.web")).setLevel(Level.DEBUG);
		((Logger) LoggerFactory.getLogger("assistente")).setLevel(Level.DEBUG);
	}

	@AfterEach
	void nadaVazouNoLogNemNoBanco(CapturedOutput saida) {
		try {
			var alvos = new ArrayList<String>();
			alvos.add(MASTER);
			for (String p : passes) {
				alvos.add(p);
				String[] partes = p.split("\\.", -1);
				if (partes.length == 3 && partes[2].length() >= 16) {
					alvos.add(partes[2]);
				}
				if (partes.length >= 2 && partes[1].length() >= 16) {
					alvos.add(partes[1]);
				}
			}
			String log = saida.getAll();
			String banco = despejoDoBanco();
			for (String bruto : alvos) {
				String alvo = bruto.strip();
				// só o que é específico de um passe: "...", espaços e "Bearer x" aparecem em qualquer texto
				if (alvo.length() < 16 || alvo.chars().distinct().count() <= 3) {
					continue;
				}
				assertThat(log).as("passe ou segredo no log").doesNotContain(alvo);
				assertThat(banco).as("passe ou segredo no banco").doesNotContain(alvo);
			}
		}
		finally {
			Logger raiz = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
			raiz.setLevel(nivelAnterior);
			((Logger) LoggerFactory.getLogger("org.springframework.web")).setLevel(null);
			((Logger) LoggerFactory.getLogger("assistente")).setLevel(null);
		}
	}

	// --- configuração em execução ---

	protected String urlDoOutro() {
		return atendimento() ? URL_PESSOAL : URL_ATENDIMENTO;
	}

	protected String outroPerfil() {
		return atendimento() ? "PESSOAL" : "ATENDIMENTO";
	}

	/** A configuração em execução (o {@code ligar} dos testes Python); "" desliga. */
	protected void configurar(String segredo, String url) {
		doReturn(segredo).when(segredos).painelMasterSecret();
		doReturn(url).when(segredos).painelOutroUrl();
	}

	protected void desligar() {
		configurar("", "");
	}

	// --- passes montados à mão ---

	/** Todo passe criado ou recebido passa por aqui, para a varredura do fim do teste. */
	protected String registrar(String passe) {
		passes.add(passe);
		return passe;
	}

	protected static String b64(byte[] bytes) {
		return B64.encodeToString(bytes);
	}

	protected static String b64(String texto) {
		return b64(texto.getBytes(StandardCharsets.UTF_8));
	}

	protected static byte[] hmac(String algoritmo, String segredo, String texto) {
		try {
			byte[] chave = segredo.getBytes(StandardCharsets.UTF_8);
			if (chave.length > 0) {
				Mac mac = Mac.getInstance(algoritmo);
				mac.init(new SecretKeySpec(chave, algoritmo));
				return mac.doFinal(texto.getBytes(StandardCharsets.UTF_8));
			}
			// O SecretKeySpec do JDK recusa chave vazia ("Empty key"), mas o passe forjado "segredo-vazio" precisa dela:
			// HMAC à mão (RFC 2104) com a chave toda de zeros.
			String resumo = "SHA-" + algoritmo.substring("HmacSHA".length());
			int bloco = algoritmo.equals("HmacSHA256") ? 64 : 128;
			byte[] interno = new byte[bloco];
			byte[] externo = new byte[bloco];
			java.util.Arrays.fill(interno, (byte) 0x36);
			java.util.Arrays.fill(externo, (byte) 0x5c);
			MessageDigest md = MessageDigest.getInstance(resumo);
			md.update(interno);
			md.update(texto.getBytes(StandardCharsets.UTF_8));
			byte[] h = md.digest();
			md.reset();
			md.update(externo);
			md.update(h);
			return md.digest();
		}
		catch (java.security.GeneralSecurityException erro) {
			throw new IllegalStateException(erro);
		}
	}

	/** JWT montado à mão: cabeçalho e payload em JSON cru; {@code segredo} null dá assinatura vazia. */
	protected static String montar(String cabecalhoJson, String payloadJson, String segredo, String algoritmoHmac) {
		String base = b64(cabecalhoJson) + "." + b64(payloadJson);
		return base + "." + (segredo == null ? "" : b64(hmac(algoritmoHmac, segredo, base)));
	}

	protected static String hs256(String cabecalhoJson, String payloadJson, String segredo) {
		return montar(cabecalhoJson, payloadJson, segredo, "HmacSHA256");
	}

	protected static String hs256(Map<String, Object> claims, String segredo) {
		return hs256(CABECALHO, jsonDe(claims), segredo);
	}

	/** Serializa à mão (ordem do mapa, {@link Cru} como está), para montar claims de tipo errado. */
	protected static String jsonDe(Object valor) {
		if (valor == null) {
			return "null";
		}
		if (valor instanceof Cru cru) {
			return cru.texto();
		}
		if (valor instanceof Map<?, ?> mapa) {
			var partes = new ArrayList<String>();
			mapa.forEach((k, v) -> partes.add(JSON.writeValueAsString(String.valueOf(k)) + ":" + jsonDe(v)));
			return "{" + String.join(",", partes) + "}";
		}
		if (valor instanceof List<?> lista) {
			var partes = new ArrayList<String>();
			lista.forEach(v -> partes.add(jsonDe(v)));
			return "[" + String.join(",", partes) + "]";
		}
		if (valor instanceof CharSequence texto) {
			return JSON.writeValueAsString(texto.toString());
		}
		return String.valueOf(valor);
	}

	protected static String novoJti() {
		// 22 caracteres base64url, como secrets.token_urlsafe(16)
		return String.format("jtiTeste%014d", SEQ.incrementAndGet());
	}

	/** Claims de um passe válido PARA esta instalação: aud = o perfil daqui, iss = o outro, 60 s de validade. */
	protected static Map<String, Object> claimsValidas(String perfilDaqui, long iat) {
		var m = new LinkedHashMap<String, Object>();
		m.put("sub", "admin");
		m.put("iss", "PESSOAL".equals(perfilDaqui) ? "ATENDIMENTO" : "PESSOAL");
		m.put("aud", perfilDaqui);
		m.put("iat", iat);
		m.put("exp", iat + 60);
		m.put("jti", novoJti());
		return m;
	}

	protected Map<String, Object> claimsValidas(long iat) {
		return claimsValidas(perfil(), iat);
	}

	protected Map<String, Object> claimsValidas() {
		return claimsValidas(agoraEpoch());
	}

	/** Passe válido (HS256 pelo MASTER) para esta instalação, com as mudanças aplicadas sobre as claims; registrado. */
	protected String passe(Map<String, Object> mudancas) {
		var claims = claimsValidas();
		claims.putAll(mudancas);
		return registrar(hs256(claims, MASTER));
	}

	protected String passe() {
		return passe(Map.of());
	}

	protected String passeCom(String segredo, Map<String, Object> mudancas) {
		var claims = claimsValidas();
		claims.putAll(mudancas);
		return registrar(hs256(claims, segredo));
	}

	// --- pedidos ---

	protected MvcResult trocar(String passe, String ip) {
		return enviar("POST", URL_TROCAR, null, paraJson(mapa("passe", passe)).getBytes(StandardCharsets.UTF_8),
				"application/json", ip);
	}

	protected MvcResult trocar(String passe) {
		return trocar(passe, null);
	}

	/** O corpo cru, o tipo e o Content-Length (texto cru, ou null para não mandar) como o cliente escolher. */
	protected MvcResult trocarCru(byte[] corpo, String tipo, String contentLength, String ip) {
		var b = MockMvcRequestBuilders.post(URL_TROCAR);
		if (tipo != null) {
			b.contentType(tipo);
		}
		if (contentLength != null) {
			b.header("Content-Length", contentLength);
		}
		if (corpo != null) {
			b.content(corpo);
		}
		if (ip != null) {
			b.with(r -> {
				r.setRemoteAddr(ip);
				return r;
			});
		}
		return chamar(b);
	}

	protected MvcResult trocarCru(byte[] corpo) {
		return trocarCru(corpo, "application/json", null, null);
	}

	protected MvcResult emitirComo(String token) {
		return enviar("POST", URL_PASSE, token, null, null, null);
	}

	/** O dono pede o passe; devolve o passe (do fragmento da url), já registrado. */
	protected String pedirPasse() {
		return pedirPasse(tokenDoDono());
	}

	protected String pedirPasse(String token) {
		var r = emitirComo(token);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		String url = corpo(r).get("url").asString();
		return registrar(url.substring(url.indexOf("#passe=") + "#passe=".length()));
	}

	protected void recusado(MvcResult r) {
		assertThat(status(r)).as(texto(r)).isEqualTo(401);
		assertThat(corpo(r).toString()).isEqualTo("{\"detail\":\"" + PASSE_INVALIDO + "\"}");
		assertThat(r.getResponse().getHeader("WWW-Authenticate")).as("WWW-Authenticate").isNull();
	}

	protected void aceito(MvcResult r) {
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
	}

	protected List<String> jtiUsados() {
		return jdbc.sql("SELECT jti FROM painel_passe_usado ORDER BY jti").query(String.class).list();
	}

	/** Os claims do passe (payload decodificado), sem conferir a assinatura. */
	protected static JsonNode claimsDoPasse(String passe) {
		return JSON.readTree(Base64.getUrlDecoder().decode(passe.split("\\.")[1]));
	}

	protected static boolean assinaturaConfere(String passe, String segredo) {
		String[] p = passe.split("\\.", -1);
		byte[] esperada = hmac("HmacSHA256", segredo, p[0] + "." + p[1]);
		return MessageDigest.isEqual(esperada, Base64.getUrlDecoder().decode(p[2]));
	}

	/** O token do usuário com todas as funções do perfil no nível mais alto (ativo, sem troca de senha pendente). */
	protected String usuarioComTudo(String login) {
		var grade = new LinkedHashMap<String, String>();
		try {
			JsonNode catalogo = JSON.readTree(new ClassPathResource("catalogo-python.json").getInputStream());
			for (JsonNode f : catalogo.get("funcoes")) {
				boolean doPerfil = false;
				for (JsonNode p : f.get("perfis")) {
					doPerfil |= p.asString().equals(perfil());
				}
				if (doPerfil) {
					JsonNode niveis = f.get("niveis");
					grade.put(f.get("funcao").asString(), niveis.get(niveis.size() - 1).asString());
				}
			}
		}
		catch (java.io.IOException erro) {
			throw new java.io.UncheckedIOException(erro);
		}
		return tokenDoUsuario(criarUsuario(login, grade));
	}

	protected static String bearer(String token) {
		return "Bearer " + token;
	}
}
