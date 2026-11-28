package br.com.confirmia.assistente.sessao;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.RelogioDeTeste;
import br.com.confirmia.assistente.base.teste.TesteBase;
import tools.jackson.databind.JsonNode;

/**
 * Base dos testes da spec 04 (login, usuários, permissões), de caixa-preta: HTTP por MockMvc, banco por SQL, valores
 * do Python fixados (hashes scrypt gerados por {@code src/test/resources/python/gerar_fixtures.py}).
 *
 * <p>
 * O bloqueio de força bruta guarda estado em memória num bean singleton, que sobrevive entre os testes do mesmo
 * contexto. Para cada teste começar com a janela limpa sem reiniciar o contexto, cada teste roda num instante próprio,
 * 30 dias depois do anterior (o {@code RelogioDeTeste} é a fonte de tempo: D5 manda o bloqueio ler o tempo de um
 * relógio que o teste controla).
 */
public abstract class BaseDeSessao extends TesteBase {

	public static final String LOGIN = "ana.teste";
	public static final String SENHA = "senha-sintetica-1";
	public static final String SENHA_NOVA = "Senha-Nova-Boa-2026";
	public static final String SENHA_OUTRA = "Outra-Senha-Boa-2026";
	/** scrypt$N$r$p$sal$hash de {@link #SENHA}, sal 01..10, gerado pelo hashlib.scrypt do Python. */
	public static final String HASH_PY = "scrypt$16384$8$1$AQIDBAUGBwgJCgsMDQ4PEA==$YhHCjuDqrsFWqvK5aBStudLELmXFQGmaTuEiEhOXfpA=";
	public static final String ERRO_LOGIN = "Usuário ou senha errados";
	public static final String MSG_BLOQUEIO = "Muitas tentativas erradas: espere um minuto";
	public static final int LIMITE = 5;
	public static final int LIMITE_GLOBAL = 20;
	public static final String SEM_DADOS = "scrypt$16384$8$1$AAAAAAAAAAAAAAAAAAAAAA==$AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

	private static final AtomicLong BLOCOS = new AtomicLong();
	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	@Value("${assistente.teste.senha-do-dono}")
	protected String adminPassword;
	@Autowired
	protected Environment ambiente;

	@BeforeEach
	void isolarOBloqueio() {
		relogio.definir(RelogioDeTeste.INICIO.plusDays(30 * BLOCOS.incrementAndGet()));
	}

	// --- tempo ---

	protected long agoraEpoch() {
		return relogio.instant().getEpochSecond();
	}

	protected String agoraLocal() {
		return LocalDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS);
	}

	protected String perfil() {
		return ambiente.getProperty("assistente.perfil", "PESSOAL");
	}

	// --- pedidos ---

	protected MvcResult enviar(String metodo, String url, String token, byte[] corpo, String tipo, String ip) {
		var b = MockMvcRequestBuilders.request(HttpMethod.valueOf(metodo), url);
		if (token != null) {
			b.header("Authorization", "Bearer " + token);
		}
		if (tipo != null) {
			b.contentType(tipo);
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

	protected MvcResult json(String metodo, String url, String token, String jsonCru) {
		return enviar(metodo, url, token, jsonCru.getBytes(StandardCharsets.UTF_8), "application/json", null);
	}

	protected MvcResult json(String metodo, String url, String token, Map<String, ?> corpo) {
		return json(metodo, url, token, paraJson(corpo));
	}

	protected MvcResult semCorpo(String metodo, String url, String token) {
		return enviar(metodo, url, token, null, null, null);
	}

	protected MvcResult obter(String url, String token) {
		return semCorpo("GET", url, token);
	}

	protected static String paraJson(Object valor) {
		return JSON.writeValueAsString(valor);
	}

	/** Mapa com a ordem dada: mapa("a", 1, "b", null). */
	protected static Map<String, Object> mapa(Object... pares) {
		var m = new LinkedHashMap<String, Object>();
		for (int i = 0; i < pares.length; i += 2) {
			m.put((String) pares[i], pares[i + 1]);
		}
		return m;
	}

	protected MvcResult entrar(String usuario, String senha, String ip) {
		var corpo = new LinkedHashMap<String, Object>();
		if (usuario != null) {
			corpo.put("usuario", usuario);
		}
		corpo.put("senha", senha);
		return enviar("POST", "/api/auth/login", null, paraJson(corpo).getBytes(StandardCharsets.UTF_8),
				"application/json", ip);
	}

	protected MvcResult entrar(String usuario, String senha) {
		return entrar(usuario, senha, null);
	}

	/** Login do dono: o membro {@code dono} da equipe, com usuário e senha (o formulário só com a senha acabou, spec X). */
	protected MvcResult entrarComoDono(String senha, String ip) {
		return entrar("dono", senha, ip);
	}

	protected MvcResult entrarComoDono(String senha) {
		return entrar("dono", senha, null);
	}

	/** Login sem {@code usuario}: dá 401 desde a spec X. */
	protected MvcResult entrarSemUsuario(String senha) {
		return entrar(null, senha, null);
	}

	protected MvcResult entrarSemUsuario(String senha, String ip) {
		return entrar(null, senha, ip);
	}

	protected static String ip(int n) {
		return "203.0.113." + n;
	}

	protected static String tokenDe(MvcResult r) {
		return corpo(r).get("token").asString();
	}

	// --- tokens ---

	/** As claims do payload de um token (sem conferir a assinatura). */
	protected static JsonNode claims(String token) {
		return JSON.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1]));
	}

	/** Claims padrão de um token válido por 1 h, emitido agora; os testes mexem no mapa e assinam. */
	protected Map<String, Object> padrao(String sub, Long v) {
		var m = new LinkedHashMap<String, Object>();
		m.put("sub", sub);
		if (v != null) {
			m.put("v", v);
		}
		m.put("iat", agoraEpoch());
		m.put("exp", agoraEpoch() + 3600);
		return m;
	}

	public static String assinarPublico(String cabecalho, String payload, String segredo) {
		return assinar(cabecalho, payload, segredo);
	}

	protected static String assinarMapa(Map<String, Object> claims) {
		return assinar(CABECALHO, paraJson(claims), SEGREDO);
	}

	protected String tokenDoDonoComIat() {
		return assinarMapa(padrao("e:1", 1L));
	}

	/** O token do dono de antes da F4 (sub "admin"): desde a spec X dá 401 em toda rota. */
	protected String tokenAdminAntigo() {
		return assinarMapa(padrao("admin", null));
	}

	protected String tokenDoUsuarioComIat(long id, long v) {
		return assinarMapa(padrao("u:" + id, v));
	}

	// --- banco ---

	protected long criarComHash(String login, String hash, int ativo, long versao, int trocarSenha,
			Map<String, String> permissoes) {
		jdbc.sql("INSERT INTO painel_usuario (login, nome, senha_hash, ativo, versao_sessao, trocar_senha, criado_em, "
				+ "atualizado_em) VALUES (?, ?, ?, ?, ?, ?, '2026-10-01T00:00:00', '2026-10-01T00:00:00')")
				.params(login, login, hash, ativo, versao, trocarSenha)
				.update();
		long id = jdbc.sql("SELECT id FROM painel_usuario WHERE login = ?").param(login).query(Long.class).single();
		permissoes.forEach((funcao, nivel) -> jdbc
				.sql("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (?, ?, ?)")
				.params(id, funcao, nivel)
				.update());
		return id;
	}

	/** Usuário ativo, sem troca pendente, com a senha {@link #SENHA} (hash do Python). */
	protected long usuarioDoPython(String login, Map<String, String> permissoes) {
		return criarComHash(login, HASH_PY, 1, 1, 0, permissoes);
	}

	protected long usuarioDoPython(String login) {
		return usuarioDoPython(login, Map.of());
	}

	protected Map<String, Object> linhaDoUsuario(long id) {
		var linhas = jdbc.sql("SELECT * FROM painel_usuario WHERE id = ?").param(id).query().listOfRows();
		return linhas.isEmpty() ? null : normalizar(linhas.get(0));
	}

	protected long versaoDe(long id) {
		return jdbc.sql("SELECT versao_sessao FROM painel_usuario WHERE id = ?").param(id).query(Long.class).single();
	}

	protected long contar(String sql) {
		return jdbc.sql(sql).query(Long.class).single();
	}

	protected List<Map<String, Object>> auditoriaTodas() {
		return jdbc.sql("SELECT * FROM painel_auditoria ORDER BY id").query().listOfRows().stream()
				.map(BaseDeSessao::normalizar)
				.toList();
	}

	private static Map<String, Object> normalizar(Map<String, Object> linha) {
		var m = new LinkedHashMap<String, Object>();
		linha.forEach((k, v) -> m.put(k, v instanceof Integer i ? (Object) i.longValue() : v));
		return m;
	}

	// --- usuários pela API (como o painel) ---

	protected record Criado(long id, String provisoria) {
	}

	protected record Pronto(long id, String token, String senha) {
	}

	protected Criado criarPelaApi(String login, Map<String, String> permissoes) {
		var r = json("POST", "/api/usuarios", tokenDoDono(), mapa("login", login, "nome", "Nome " + login, "permissoes",
				permissoes));
		if (status(r) != 201) {
			throw new AssertionError("criar " + login + " deu " + status(r) + ": " + texto(r));
		}
		return new Criado(corpo(r).get("id").asLong(), corpo(r).get("senha_provisoria").asString());
	}

	/** Criado pelo dono, com a primeira troca de senha feita (como o {@code pronto} do Python). */
	protected Pronto prontoPelaApi(String login, Map<String, String> permissoes, String senha) {
		var criado = criarPelaApi(login, permissoes);
		var entrada = entrar(login, criado.provisoria());
		if (status(entrada) != 200) {
			throw new AssertionError("login da provisória deu " + status(entrada) + ": " + texto(entrada));
		}
		var troca = json("POST", "/api/auth/senha", tokenDe(entrada),
				mapa("senha_atual", criado.provisoria(), "senha_nova", senha));
		if (status(troca) != 200) {
			throw new AssertionError("troca deu " + status(troca) + ": " + texto(troca));
		}
		return new Pronto(criado.id(), tokenDe(troca), senha);
	}

	protected Pronto prontoPelaApi(String login, Map<String, String> permissoes) {
		return prontoPelaApi(login, permissoes, SENHA_NOVA);
	}

	// --- respostas ---

	protected static String cabecalho(MvcResult r, String nome) {
		return r.getResponse().getHeader(nome);
	}

	/** O {@code detail} (texto) de uma resposta de erro, ou null se não for texto. */
	protected static String detalhe(MvcResult r) {
		JsonNode d = corpo(r).get("detail");
		return d != null && d.isString() ? d.asString() : null;
	}

	/** Todos os cabeçalhos exceto Date, para comparar respostas. */
	protected static Map<String, List<String>> cabecalhos(MvcResult r) {
		var m = new java.util.TreeMap<String, List<String>>();
		for (String nome : r.getResponse().getHeaderNames()) {
			if (!nome.equalsIgnoreCase("Date")) {
				m.put(nome.toLowerCase(), new ArrayList<>(r.getResponse().getHeaders(nome)));
			}
		}
		return m;
	}

	protected static Duration segundos(long n) {
		return Duration.ofSeconds(n);
	}
}
