package br.com.confirmia.assistente.painel;

import br.com.confirmia.assistente.base.teste.CategoriaDoErro422;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.numeros.EvolutionFalsa;
import br.com.confirmia.assistente.sessao.BaseDeSessao;
import br.com.confirmia.assistente.base.teste.Propaga;
import tools.jackson.databind.JsonNode;

/**
 * Base dos testes da spec 05 (status, opções, docs, agentes, serviços), de caixa-preta: HTTP por MockMvc, banco por SQL,
 * Evolution e Anthropic falsas no loopback ({@link EvolutionFalsa}, {@link AnthropicFalsa}) e os guias {@code .md} num
 * diretório temporário chamado {@code docs} ({@link #DOCS}, o {@code assistente.docs.dir} do contexto).
 *
 * <p>
 * Herda o isolamento de tempo da {@link BaseDeSessao}: cada teste roda 30 dias depois do anterior, e por isso o cache de
 * 1 h dos modelos (medido pelo Clock) nunca vaza de um teste para o seguinte.
 *
 * <p>
 * Perfil: padrão PESSOAL; as subclasses de ATENDIMENTO usam {@code @TestPropertySource(properties = {
 * "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })}.
 */
public abstract class BaseDePainel extends BaseDeSessao {

	protected static final EvolutionFalsa evo = EvolutionFalsa.compartilhada();
	protected static final AnthropicFalsa anthropic = AnthropicFalsa.compartilhada();
	/** O diretório dos guias do contexto de teste: um temporário chamado "docs" (o nome entra nas mensagens de erro). */
	protected static final Path DOCS = criarDocs();

	protected static final String AUSENTE = "Token ausente: faça login em /api/auth/login";
	protected static final String INVALIDO = "Token inválido ou expirado";
	protected static final String MAIOR_QUE_UM = "Input should be greater than or equal to 1";
	protected static final String MENOR_QUE_MAX = "Input should be less than or equal to 9223372036854775807";
	protected static final String INT_PARSING = "Input should be a valid integer, unable to parse string as an integer";
	protected static final long MAIOR_ID = Long.MAX_VALUE;

	private static Path criarDocs() {
		try {
			Path pasta = Files.createTempDirectory("painel-docs-").resolve("docs");
			Files.createDirectories(pasta);
			return pasta;
		}
		catch (IOException erro) {
			throw new UncheckedIOException(erro);
		}
	}

	@DynamicPropertySource
	static void falsosNoLoopback(DynamicPropertyRegistry registro) {
		registro.add("assistente.evolution-url", () -> EvolutionFalsa.compartilhada().url());
		registro.add("assistente.anthropic.url", () -> AnthropicFalsa.compartilhada().url());
		registro.add("assistente.anthropic-api-key", () -> AnthropicFalsa.CHAVE);
		registro.add("assistente.docs.dir", () -> DOCS.toString());
	}

	@BeforeEach
	void zerarOsFalsos() throws IOException {
		evo.zerar();
		anthropic.zerar();
		limparDocs();
	}

	@AfterEach
	void evolutionSemIntrusos() {
		// Nenhum envio de WhatsApp de verdade, nenhuma rota fora do recorte, nenhum pedido sem a apikey
		assertThat(evo.estranhas()).as("pedidos fora do recorte da Evolution").isEmpty();
		assertThat(evo.semChave()).as("pedidos sem a apikey certa").isEmpty();
		assertThat(evo.pedidos()).noneMatch(p -> p.caminho().startsWith("/message/") || p.caminho().startsWith("/chat/"));
		assertThat(anthropic.estranhas()).as("pedidos fora de GET /v1/models").isEmpty();
		assertThat(anthropic.semChave()).as("pedidos sem a x-api-key certa").isEmpty();
	}

	// --- perfil ---

	protected boolean atendimento() {
		return "ATENDIMENTO".equals(perfil());
	}

	protected String nomeDoGuia() {
		return atendimento() ? "guia-atendimento.md" : "guia.md";
	}

	// --- docs ---

	protected void limparDocs() throws IOException {
		Files.createDirectories(DOCS);
		try (Stream<Path> itens = Files.list(DOCS)) {
			for (Path p : itens.toList()) {
				apagar(p);
			}
		}
	}

	private static void apagar(Path p) throws IOException {
		if (Files.isDirectory(p)) {
			try (Stream<Path> filhos = Files.list(p)) {
				for (Path f : filhos.toList()) {
					apagar(f);
				}
			}
		}
		Files.delete(p);
	}

	protected void escreverDoc(String nome, byte[] bytes) {
		try {
			Files.write(DOCS.resolve(nome), bytes);
		}
		catch (IOException erro) {
			throw new UncheckedIOException(erro);
		}
	}

	protected void escreverDoc(String nome, String texto) {
		escreverDoc(nome, texto.getBytes(StandardCharsets.UTF_8));
	}

	protected byte[] lerDoc(String nome) {
		try {
			return Files.readAllBytes(DOCS.resolve(nome));
		}
		catch (IOException erro) {
			throw new UncheckedIOException(erro);
		}
	}

	protected void docComoPasta(String nome) {
		try {
			Files.createDirectories(DOCS.resolve(nome));
		}
		catch (IOException erro) {
			throw new UncheckedIOException(erro);
		}
	}

	// --- semeadura ---

	protected long numero(String instancia, String apelido, int principal, int ativo, String status) {
		jdbc.sql("INSERT INTO numero (instancia, apelido, principal, ativo, status, criado_em) "
				+ "VALUES (?, ?, ?, ?, ?, '2026-10-01T00:00:00')")
				.params(instancia, apelido, principal, ativo, status)
				.update();
		return jdbc.sql("SELECT id FROM numero WHERE instancia = ?").param(instancia).query(Long.class).single();
	}

	/** O número principal, ativo. */
	protected long principal(String instancia) {
		return numero(instancia, "Principal", 1, 1, "conectado");
	}

	protected long agente(String nome, String prompt, String modelo, String ferramentasJson, int ativo) {
		jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, ferramentas_json, ativo, criado_em, atualizado_em) "
				+ "VALUES (?, ?, ?, ?, ?, '2026-10-01T00:00:00', '2026-10-01T00:00:00')")
				.params(nome, prompt, modelo, ferramentasJson, ativo)
				.update();
		return jdbc.sql("SELECT id FROM agente WHERE nome = ?").param(nome).query(Long.class).single();
	}

	protected long agente(String nome) {
		return agente(nome, "prompt sintetico", "claude-sonnet-5", "[]", 1);
	}

	protected long servico(String nome, String url, String headersJson, int ativo, int permite) {
		jdbc.sql("INSERT INTO servico (nome, webhook_url, headers_json, ativo, criado_em, permite_rede_interna) "
				+ "VALUES (?, ?, ?, ?, '2026-10-01T00:00:00', ?)")
				.params(nome, url, headersJson, ativo, permite)
				.update();
		return jdbc.sql("SELECT id FROM servico WHERE nome = ?").param(nome).query(Long.class).single();
	}

	protected long servico(String nome) {
		return servico(nome, "https://servico.exemplo.test/hook", "{}", 1, 0);
	}

	/** Conversa de um número, com destino (tipo e id) e autorização; {@code ultima} pode ser null. */
	protected long conversa(long numeroId, String jid, String destinoTipo, Long destinoId, int autorizada, String ultima) {
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_id, autorizada, criada_em, "
				+ "ultima_mensagem_em) VALUES (?, ?, 'individual', ?, ?, ?, '2026-10-01T00:00:00', ?)")
				.params(numeroId, jid, destinoTipo, destinoId, autorizada, ultima)
				.update();
		return jdbc.sql("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?").params(numeroId, jid)
				.query(Long.class).single();
	}

	protected Map<String, Object> linhaDe(String sql, Object... params) {
		var linhas = jdbc.sql(sql).params(params).query().listOfRows();
		if (linhas.isEmpty()) {
			return null;
		}
		var m = new LinkedHashMap<String, Object>();
		linhas.get(0).forEach((k, v) -> m.put(k, v instanceof Integer i ? (Object) i.longValue() : v));
		return m;
	}

	protected Map<String, Object> linhaDoAgente(long id) {
		return linhaDe("SELECT * FROM agente WHERE id = ?", id);
	}

	protected Map<String, Object> linhaDoServico(long id) {
		return linhaDe("SELECT * FROM servico WHERE id = ?", id);
	}

	protected long contarAgentes() {
		return contar("SELECT count(*) FROM agente");
	}

	protected long contarServicos() {
		return contar("SELECT count(*) FROM servico");
	}

	/** O token de um usuário criado na hora com as permissões dadas (função -> nível). */
	protected String usuario(String login, Map<String, String> permissoes) {
		return tokenDoUsuario(criarUsuario(login, permissoes));
	}

	protected String usuario(String login) {
		return usuario(login, Map.of());
	}

	/** Tudo o que há no banco, em texto, para procurar segredo. */
	protected String despejoDoBanco() {
		var partes = new ArrayList<String>();
		for (String t : jdbc.sql("SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history' "
				+ "AND has_table_privilege(format('%I.%I', schemaname, tablename), 'SELECT') ORDER BY tablename")
				.query(String.class).list()) {
			partes.add(jdbc.sql("SELECT * FROM \"" + t + "\"").query().listOfRows().toString());
		}
		return String.join("\n", partes);
	}

	// --- pedidos ---

	protected MvcResult put(String url, String token, Map<String, ?> corpo) {
		return json("PUT", url, token, corpo);
	}

	protected MvcResult post(String url, String token, Map<String, ?> corpo) {
		return json("POST", url, token, corpo);
	}

	protected MvcResult apagar(String url, String token) {
		return semCorpo("DELETE", url, token);
	}

	protected static Map<String, Object> corpoDoAgente(String nome, String prompt) {
		return mapa("nome", nome, "system_prompt", prompt);
	}

	protected static Map<String, Object> corpoDoServico(String nome, String url) {
		return mapa("nome", nome, "webhook_url", url);
	}

	// --- respostas ---

	protected static void espera(MvcResult r, int status, String detail) {
		assertThat(status(r)).as(texto(r)).isEqualTo(status);
		assertThat(corpo(r).path("detail").asString()).as("detail: " + texto(r)).isEqualTo(detail);
	}

	/** Um item do 422: só loc e msg; {@code type} é a categoria deduzida da msg ({@link CategoriaDoErro422}). */
	protected record Erro(List<String> loc, String msg, String type) {
	}

	protected static Erro erro(String type, String msg, Object... loc) {
		var l = new ArrayList<String>();
		for (Object o : loc) {
			l.add(String.valueOf(o));
		}
		return new Erro(l, msg, type);
	}

	protected static List<Erro> erros(MvcResult r) {
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		JsonNode lista = corpo(r).path("detail");
		assertThat(lista.isArray()).as("detail é a lista do pydantic: " + texto(r)).isTrue();
		var saida = new ArrayList<Erro>();
		for (JsonNode e : lista) {
			assertThat(e.propertyNames()).as("chaves do item: " + texto(r)).containsExactly("loc", "msg");
			var loc = new ArrayList<String>();
			e.get("loc").forEach(x -> loc.add(x.asString()));
			saida.add(new Erro(loc, e.get("msg").asString(), CategoriaDoErro422.de(e.get("msg").asString())));
		}
		return saida;
	}

	protected static void espera422(MvcResult r, Erro esperado) {
		assertThat(erros(r)).as(texto(r)).containsExactly(esperado);
	}

	protected static void espera422(MvcResult r, String type, String msg, Object... loc) {
		espera422(r, erro(type, msg, loc));
	}

	protected static List<String> chaves(JsonNode no) {
		var lista = new ArrayList<String>();
		no.propertyNames().forEach(lista::add);
		return lista;
	}

	protected static List<String> textos(JsonNode lista) {
		var saida = new ArrayList<String>();
		lista.forEach(n -> saida.add(n.asString()));
		return saida;
	}

	protected static long inteiro(MvcResult r, String campo) {
		return corpo(r).get(campo).asLong();
	}

	// --- concorrência ---

	/** Solta as tarefas ao mesmo tempo (uma thread cada) e devolve os resultados na ordem. */
	protected static <T> List<T> emParalelo(List<Supplier<T>> tarefas) throws Exception {
		var pool = Executors.newFixedThreadPool(tarefas.size());
		var prontos = new CountDownLatch(tarefas.size());
		var largada = new CountDownLatch(1);
		var futuros = new ArrayList<Future<T>>();
		try {
			for (var tarefa : tarefas) {
				futuros.add(pool.submit(Propaga.call(() -> {
					prontos.countDown();
					largada.await();
					return tarefa.get();
				})));
			}
			assertThat(prontos.await(10, TimeUnit.SECONDS)).isTrue();
			largada.countDown();
			var saida = new ArrayList<T>();
			for (var f : futuros) {
				saida.add(f.get(120, TimeUnit.SECONDS));
			}
			return saida;
		}
		finally {
			pool.shutdownNow();
		}
	}
}
