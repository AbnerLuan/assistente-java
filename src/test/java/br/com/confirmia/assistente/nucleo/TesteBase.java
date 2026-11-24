package br.com.confirmia.assistente.nucleo;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Base dos testes: SQLite em memória, recriado a cada teste a partir do schema do Python (nada de banco real),
 * relógio parado e tokens assinados aqui. Nenhuma rede. Profile {@code test} (spec 22c, D4): a configuração de teste é
 * só o {@code application-test.yml}.
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(ConfigDeTeste.class)
public abstract class TesteBase {

	public static final String SEGREDO = "segredo-sintetico-dos-testes-com-mais-de-32-caracteres";
	protected static final JsonMapper JSON = JsonMapper.builder().build();
	private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
	private static final DateTimeFormatter MS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS");

	@Autowired
	protected MockMvc mvc;
	@Autowired
	protected JdbcClient jdbc;
	@Autowired
	protected RelogioDeTeste relogio;
	@Autowired
	private DataSource dataSource;

	@BeforeEach
	void recriarBanco() {
		relogio.definir(RelogioDeTeste.INICIO);
		var tabelas = jdbc.sql("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'")
			.query(String.class).list();
		// Com foreign_keys=ON (D4 da spec 02), o DROP faz um DELETE implícito que consulta as tabelas filhas já
		// apagadas; a recriação do banco de teste roda sem as FKs e as religa no fim (pool de 1 conexão).
		jdbc.sql("PRAGMA foreign_keys = OFF").update();
		try {
			tabelas.forEach(t -> jdbc.sql("DROP TABLE \"" + t + "\"").update());
			new ResourceDatabasePopulator(new ClassPathResource("banco/schema.sql")).execute(dataSource);
		}
		finally {
			jdbc.sql("PRAGMA foreign_keys = ON").update();
		}
	}

	// --- dados ---

	protected static String momento(int minutos) {
		return RelogioDeTeste.INICIO.plusMinutes(minutos).format(MS);
	}

	protected long semear(String criadoEm, String nivel, String origem, String mensagem, String traceback) {
		jdbc.sql("INSERT INTO log_servidor (criado_em, nivel, origem, mensagem, traceback) VALUES (?, ?, ?, ?, ?)")
			.params(criadoEm, nivel, origem, mensagem, traceback).update();
		return jdbc.sql("SELECT max(id) FROM log_servidor").query(Long.class).single();
	}

	protected long semear(String criadoEm, String nivel, String origem, String mensagem) {
		return semear(criadoEm, nivel, origem, mensagem, null);
	}

	protected long criarUsuario(String login, Map<String, String> permissoes, long versao, int ativo, int trocarSenha) {
		jdbc.sql("INSERT INTO painel_usuario (login, nome, senha_hash, ativo, versao_sessao, trocar_senha, criado_em, "
				+ "atualizado_em) VALUES (?, ?, 'x', ?, ?, ?, '2026-10-01T00:00:00', '2026-10-01T00:00:00')")
			.params(login, login, ativo, versao, trocarSenha).update();
		long id = jdbc.sql("SELECT id FROM painel_usuario WHERE login = ?").param(login).query(Long.class).single();
		permissoes.forEach((funcao, nivel) -> jdbc
			.sql("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (?, ?, ?)")
			.params(id, funcao, nivel).update());
		return id;
	}

	protected long criarUsuario(String login, Map<String, String> permissoes) {
		return criarUsuario(login, permissoes, 1, 1, 0);
	}

	protected long usuarioComLogs(String login) {
		return criarUsuario(login, Map.of("logs", "ver"), 1, 1, 0);
	}

	protected List<Map<String, Object>> auditorias() {
		// O driver devolve INTEGER pequeno como Integer: tudo vira Long, para comparar sem surpresa
		return jdbc.sql("SELECT * FROM painel_auditoria WHERE rota = '/api/logs' ORDER BY id").query().listOfRows()
			.stream()
			.map(l -> {
				var m = new java.util.LinkedHashMap<String, Object>();
				l.forEach((k, v) -> m.put(k, v instanceof Integer i ? (Object) i.longValue() : v));
				return (Map<String, Object>) m;
			})
			.toList();
	}

	protected List<String> alvos() {
		return auditorias().stream().map(l -> (String) l.get("alvo")).toList();
	}

	// --- tokens (HS256 montado à mão, para poder também montar os inválidos) ---

	protected static String assinar(String cabecalho, String payload, String segredo) {
		try {
			String corpo = B64.encodeToString(cabecalho.getBytes(StandardCharsets.UTF_8)) + "."
					+ B64.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(segredo.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return corpo + "." + B64.encodeToString(mac.doFinal(corpo.getBytes(StandardCharsets.US_ASCII)));
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}

	protected static final String CABECALHO = "{\"alg\":\"HS256\",\"typ\":\"JWT\"}";

	protected long expiraEm(Duration tempo) {
		return relogio.instant().plus(tempo).getEpochSecond();
	}

	protected String payload(String sub, String v, Long exp) {
		var partes = new ArrayList<String>();
		if (sub != null) {
			partes.add("\"sub\":" + sub);
		}
		if (v != null) {
			partes.add("\"v\":" + v);
		}
		if (exp != null) {
			partes.add("\"exp\":" + exp);
		}
		return "{" + String.join(",", partes) + "}";
	}

	protected String tokenDoDono() {
		return assinar(CABECALHO, payload("\"admin\"", null, expiraEm(Duration.ofHours(1))), SEGREDO);
	}

	protected String tokenDoUsuario(long id, long versao) {
		return assinar(CABECALHO, payload("\"u:" + id + "\"", String.valueOf(versao), expiraEm(Duration.ofHours(1))),
				SEGREDO);
	}

	protected String tokenDoUsuario(long id) {
		return tokenDoUsuario(id, 1);
	}

	// --- pedidos ---

	protected static MockHttpServletRequestBuilder pedido(String url, String token, String... parametros) {
		var b = MockMvcRequestBuilders.get(url);
		if (token != null) {
			b.header("Authorization", "Bearer " + token);
		}
		for (int i = 0; i < parametros.length; i += 2) {
			b.param(parametros[i], parametros[i + 1]);
		}
		return b;
	}

	protected MvcResult chamar(MockHttpServletRequestBuilder b) {
		try {
			return mvc.perform(b).andReturn();
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}

	protected MvcResult pegar(String token, String... parametros) {
		return chamar(pedido("/api/logs", token, parametros));
	}

	/** O dono lendo /api/logs. */
	protected MvcResult pegarComoDono(String... parametros) {
		return pegar(tokenDoDono(), parametros);
	}

	protected static JsonNode corpo(MvcResult r) {
		try {
			return JSON.readTree(texto(r));
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}

	protected static List<Long> ids(MvcResult r) {
		var lista = new ArrayList<Long>();
		corpo(r).get("itens").forEach(i -> lista.add(i.get("id").asLong()));
		return lista;
	}

	protected static List<String> mensagens(MvcResult r) {
		var lista = new ArrayList<String>();
		corpo(r).get("itens").forEach(i -> lista.add(i.get("mensagem").asString()));
		return lista;
	}

	protected static String texto(MvcResult r) {
		return new String(r.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
	}

	protected static int status(MvcResult r) {
		return r.getResponse().getStatus();
	}

	protected static LocalDateTime t(int minutos) {
		return RelogioDeTeste.INICIO.plusMinutes(minutos);
	}
}
