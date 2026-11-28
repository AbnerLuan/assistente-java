package br.com.confirmia.assistente.isolamento;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.SementeDeTodasAsTabelas;
import br.com.confirmia.assistente.base.teste.TesteBase;
import tools.jackson.databind.JsonNode;

/**
 * CAF2.15 (spec F2, F2b): um usuário do cliente B chama <b>cada</b> rota do contrato do perfil, classificada em
 * {@code isolamento/rotas-entre-clientes.json}, com os ids do cliente A. Listas trazem só dados de B; rota por id com id de A responde como id
 * inexistente (mesmo status e mesmo corpo); escritas com ids de A não alteram nada de A (a fotografia das 27 tabelas de A antes e depois é igual);
 * rotas globais não expõem dado de A; rota do contrato sem classificação reprova. Cada pedido corre numa thread sem cliente (o filtro o liga pelo
 * token, como na produção). Sem rede: a Evolution e os serviços apontam para o loopback fechado.
 */
abstract class RotasEntreClientesBase extends TesteBase {

	/** O que as sementes de A trazem em todo texto (a semente do cliente n usa o sufixo "-n-0"). */
	private static final String MARCA_DE_A = "-1-0";
	private static final long A = 1;
	private static final long B = 2;
	private static final long USUARIO_DE_B = 290;
	private static final String ID_INEXISTENTE = "9999999";
	private static final Path CONTRATOS = Path.of("docs/contrato");
	private static final Path CLASSIFICACAO = Path.of("src/test/resources/isolamento/rotas-entre-clientes.json");
	private static final Pattern VARIAVEL = Pattern.compile("\\{([^}]+)}");

	/**
	 * Valores sentinela gravados nas tabelas da camada da equipe (spec F4, F4b, CAF4.17): nenhuma resposta a um usuário de B pode contê-los (o login do membro, o motivo do
	 * acesso, o nome do plano, o documento e os códigos do Asaas).
	 */
	private static final List<String> SENTINELAS_DA_EQUIPE = List.of("sentinela.membro.da.equipe", "SENTINELA-MOTIVO-DO-ACESSO", "SENTINELA-NOME-DO-PLANO",
			"SENTINELA-DOCUMENTO", "SENTINELA-ASAAS-CLIENTE", "SENTINELA-ASAAS-ASSINATURA", "SENTINELA-ASAAS-COBRANCA", "SENTINELA-LINK-DA-FATURA");

	private final String perfil;
	private final List<String> respostas = new ArrayList<>();

	RotasEntreClientesBase(String perfil) {
		this.perfil = perfil;
	}

	// --- contrato e classificação ---

	private JsonNode contrato() throws IOException {
		return JSON.readTree(Files.readString(CONTRATOS.resolve("openapi-" + perfil + ".json"), StandardCharsets.UTF_8));
	}

	private JsonNode classificacao() throws IOException {
		return JSON.readTree(Files.readString(CLASSIFICACAO, StandardCharsets.UTF_8)).get(perfil);
	}

	/** "MÉTODO /caminho" de cada operação do contrato (HEAD, OPTIONS e TRACE só existem nas rotas de compatibilidade do FastAPI). */
	private Set<String> rotasDoContrato() throws IOException {
		var rotas = new TreeSet<String>();
		contrato().get("paths").properties().forEach(caminho -> caminho.getValue().propertyNames().forEach(metodo -> {
			boolean compat = caminho.getKey().startsWith("/gateway/retorno") && !metodo.equals("post");
			if (!List.of("head", "options", "trace").contains(metodo) && !compat) {
				rotas.add(metodo.toUpperCase() + " " + caminho.getKey());
			}
		}));
		return rotas;
	}

	@Test
	void caf2_15_toda_rota_do_contrato_esta_classificada_e_a_classificacao_nao_tem_rota_que_nao_existe() throws IOException {
		var classificadas = new TreeSet<String>(classificacao().propertyNames());
		var doContrato = rotasDoContrato();
		var semClasse = new TreeSet<>(doContrato);
		semClasse.removeAll(classificadas);
		var sobrando = new TreeSet<>(classificadas);
		sobrando.removeAll(doContrato);
		assertThat(semClasse).as("rotas do contrato sem classificação em rotas-entre-clientes.json").isEmpty();
		assertThat(sobrando).as("classificações de rotas que o contrato não tem").isEmpty();
		var validas = Set.of("lista", "por_id", "escrita", "global", "so_instalacao", "sem_sessao", "equipe");
		classificacao().properties().forEach(e -> assertThat(validas).as(e.getKey()).contains(e.getValue().get("classe").asString()));
		// a rota que não é chamada aqui diz por quê; a sem sessão diz qual teste a cobre
		classificacao().properties().forEach(e -> {
			boolean naoChama = e.getValue().has("chamar") && !e.getValue().get("chamar").asBoolean();
			if (naoChama) {
				assertThat(e.getValue().path("motivo").asString("")).as(e.getKey()).isNotBlank();
			}
			if (e.getValue().get("classe").asString().equals("sem_sessao")) {
				assertThat(e.getValue().path("coberta_por").asString("")).as(e.getKey()).isNotBlank();
			}
		});
	}

	// --- as sementes ---

	@BeforeEach
	void semearAEB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(B, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(A, SementeDeTodasAsTabelas.doCliente(A));
		banco.semearComoDono(B, SementeDeTodasAsTabelas.doCliente(B));
		// o usuário de B que chama as rotas: todas as funções do perfil no nível mais alto
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + USUARIO_DE_B
				+ ", 'usuario-b', 'Usuario B', 'x', false, now(), now())");
		for (String funcao : CatalogoDePermissoes.funcoesDoPerfil(perfil.toUpperCase())) {
			comandos.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + USUARIO_DE_B + ", '" + funcao + "', '"
					+ CatalogoDePermissoes.nivelMaximo(funcao) + "')");
		}
		banco.semearComoDono(B, comandos.toArray(String[]::new));
		semearACamadaDaEquipe();
	}

	/** Um membro, um acesso a B e o modelo comercial inteiro, todos com valores sentinela (a camada é de quem a conhece, nunca de um cliente). */
	private static void semearACamadaDaEquipe() {
		try (Connection c = PostgresDeTeste.compartilhado().comoDonoNaCamada().getConnection(); var s = c.createStatement()) {
			s.execute(
					"INSERT INTO equipe.membro (login, nome, senha_hash, papel, criado_em, atualizado_em) VALUES ('sentinela.membro.da.equipe', 'Sentinela', 'x', 'equipe', now(), now())");
			s.execute("INSERT INTO equipe.acesso (membro_id, cliente_id, modo, motivo, aberto_em, expira_em) VALUES (2, " + B
					+ ", 'editar', 'SENTINELA-MOTIVO-DO-ACESSO', now(), now())");
			s.execute("INSERT INTO equipe.plano (codigo, nome, preco_mensal_centavos) VALUES ('sentinela', 'SENTINELA-NOME-DO-PLANO', 100)");
			s.execute("INSERT INTO equipe.conta (cliente_id, razao_social, documento, email_cobranca, asaas_cliente_id, criado_em, atualizado_em) VALUES (" + B
					+ ", 'Razao', 'SENTINELA-DOCUMENTO', 'c@x.test', 'SENTINELA-ASAAS-CLIENTE', now(), now())");
			s.execute("INSERT INTO equipe.assinatura (cliente_id, plano_id, periodicidade, estado, asaas_assinatura_id, criado_em, atualizado_em) VALUES (" + B
					+ ", 1, 'mensal', 'ativa', 'SENTINELA-ASAAS-ASSINATURA', now(), now())");
			s.execute(
					"INSERT INTO equipe.pagamento (assinatura_id, cliente_id, asaas_cobranca_id, valor_centavos, forma, estado, vencimento, link_fatura, criado_em) VALUES (1, "
							+ B
							+ ", 'SENTINELA-ASAAS-COBRANCA', 100, 'pix', 'pendente', current_date, 'SENTINELA-LINK-DA-FATURA', now())");
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	// --- a chamada ---

	private MvcResult chamarFora(String metodo, String caminho, String token, String corpo) {
		return ForaDoContexto.chamar(() -> {
			var b = MockMvcRequestBuilders.request(HttpMethod.valueOf(metodo), caminho);
			if (token != null) {
				b.header("Authorization", "Bearer " + token);
			}
			if (corpo != null) {
				b.contentType("application/json").content(corpo.getBytes(StandardCharsets.UTF_8));
			}
			MvcResult r = mvc.perform(b).andReturn();
			synchronized (respostas) {
				respostas.add(metodo + " " + caminho + " -> " + r.getResponse().getContentAsString(StandardCharsets.UTF_8));
			}
			return r;
		});
	}

	/** O corpo mínimo que o contrato pede: cada propriedade obrigatória com um valor do tipo dela (o resto fica por conta da validação). */
	private String corpoDe(JsonNode doc, JsonNode operacao) {
		JsonNode schema = operacao.path("requestBody").path("content").path("application/json").path("schema");
		if (schema.isMissingNode()) {
			return operacao.has("requestBody") ? "{}" : null;
		}
		return exemplo(doc, schema, 0).toString();
	}

	private JsonNode exemplo(JsonNode doc, JsonNode schema, int fundo) {
		JsonNode s = schema;
		if (s.has("$ref")) {
			s = doc.at(s.get("$ref").asString().substring(1));
		}
		if (s.has("anyOf") || s.has("oneOf")) {
			JsonNode opcoes = s.has("anyOf") ? s.get("anyOf") : s.get("oneOf");
			for (JsonNode opcao : opcoes) {
				if (!"null".equals(opcao.path("type").asString(""))) {
					return exemplo(doc, opcao, fundo + 1);
				}
			}
		}
		String tipo = s.path("type").asString("object");
		if (s.has("enum")) {
			return s.get("enum").get(0);
		}
		return switch (tipo) {
			case "string" -> JSON.getNodeFactory().stringNode("x");
			case "integer" -> JSON.getNodeFactory().numberNode(1);
			case "number" -> JSON.getNodeFactory().numberNode(1);
			case "boolean" -> JSON.getNodeFactory().booleanNode(true);
			case "array" -> JSON.createArrayNode();
			default -> {
				var objeto = JSON.createObjectNode();
				if (fundo < 4) {
					for (JsonNode nome : s.path("required")) {
						objeto.set(nome.asString(), exemplo(doc, s.path("properties").path(nome.asString()), fundo + 1));
					}
				}
				yield objeto;
			}
		};
	}

	/** O valor de cada variável do caminho: os ids do cliente A (ou, na prova, ids que não existem em lugar nenhum). */
	private String preencher(String caminho, boolean doClienteA) {
		Matcher m = VARIAVEL.matcher(caminho);
		var saida = new StringBuilder();
		while (m.find()) {
			String variavel = m.group(1);
			m.appendReplacement(saida, Matcher.quoteReplacement(valorDe(caminho, variavel, doClienteA)));
		}
		m.appendTail(saida);
		return saida.toString();
	}

	private String valorDe(String caminho, String variavel, boolean doClienteA) {
		return switch (variavel) {
			case "jid" -> doClienteA ? (caminho.startsWith("/api/admins") ? "admin-1-0" : "j-1-0") : "nao-existe-9-9";
			case "fio_id" -> doClienteA ? "f-1-0" : "f-9-9";
			case "pedido_id" -> doClienteA ? "ped-1-0" : "ped-9-9";
			case "caminho" -> "x";
			case "fato_id" -> doClienteA ? String.valueOf(idDoFatoDeA()) : ID_INEXISTENTE;
			default -> doClienteA ? "101" : ID_INEXISTENTE;
		};
	}

	private long idDoFatoDeA() {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection();
				var s = c.createStatement(); var rs = s.executeQuery("SELECT id FROM fato WHERE tenant_id = 1")) {
			rs.next();
			return rs.getLong(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	/** Tudo o que é de A, tabela a tabela, em texto: a prova de que as chamadas de B não mexeram em nada dele. */
	private Map<String, String> fotografiaDeA() {
		var fotos = new LinkedHashMap<String, String>();
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement()) {
			for (String tabela : SementeDeTodasAsTabelas.tabelas()) {
				try (var rs = s.executeQuery("SELECT coalesce(jsonb_agg(to_jsonb(t) ORDER BY to_jsonb(t)::text), '[]'::jsonb)::text FROM " + tabela
						+ " t WHERE tenant_id = " + A)) {
					rs.next();
					fotos.put(tabela, rs.getString(1));
				}
			}
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
		return fotos;
	}

	/** O corpo com os ids trocados por um marcador: o 404 de um id de A e o de um id que não existe só podem diferir no id que eles citam. */
	private static String normalizado(MvcResult r, String... ids) {
		String texto = texto(r);
		for (String id : ids) {
			texto = texto.replace(id, "{ID}");
		}
		return texto;
	}

	@Test
	void caf2_15_usuario_do_cliente_b_chamando_cada_rota_com_os_ids_de_a_nao_ve_nem_altera_nada_de_a() throws IOException {
		JsonNode doc = contrato();
		JsonNode classes = classificacao();
		String tokenDeB = tokenDoUsuario(USUARIO_DE_B);
		String tokenDeA = tokenDoDono();
		var antes = fotografiaDeA();
		var falhas = new ArrayList<String>();
		var listasQueMostramAAoDonoDeA = new LinkedHashSet<String>();

		for (var e : classes.properties()) {
			String rota = e.getKey();
			String classe = e.getValue().get("classe").asString();
			if (e.getValue().path("chamar").asBoolean(true) == false || classe.equals("sem_sessao")) {
				continue;
			}
			boolean pode401 = e.getValue().path("pode_401").asBoolean(false);
			String metodo = rota.substring(0, rota.indexOf(' '));
			String modelo = rota.substring(rota.indexOf(' ') + 1);
			String corpo = corpoDe(doc, doc.path("paths").path(modelo).path(metodo.toLowerCase()));
			try {
				switch (classe) {
					case "lista" -> {
						var r = chamarFora(metodo, modelo, tokenDeB, corpo);
						confere(falhas, rota, sucesso(r, pode401), "status " + r.getResponse().getStatus());
						confere(falhas, rota, !texto(r).contains(MARCA_DE_A), "a lista de B trouxe dado de A: " + resumo(texto(r)));
						// controle: o dono do cliente A, na mesma rota, enxerga as sementes dele (o teste enxerga o que procura)
						if (texto(chamarFora(metodo, modelo, tokenDeA, corpo)).contains(MARCA_DE_A)) {
							listasQueMostramAAoDonoDeA.add(rota);
						}
					}
					case "por_id" -> {
						var comIdDeA = chamarFora(metodo, preencher(modelo, true), tokenDeB, corpo);
						var inexistente = chamarFora(metodo, preencher(modelo, false), tokenDeB, corpo);
						confere(falhas, rota, sucesso(comIdDeA, pode401), "status " + comIdDeA.getResponse().getStatus());
						confere(falhas, rota, comIdDeA.getResponse().getStatus() == inexistente.getResponse().getStatus(),
								"status com id de A " + comIdDeA.getResponse().getStatus() + " e com id inexistente " + inexistente.getResponse().getStatus());
						confere(falhas, rota,
								normalizado(comIdDeA, "101", "j-1-0", "admin-1-0", "f-1-0", "ped-1-0")
										.equals(normalizado(inexistente, ID_INEXISTENTE, "nao-existe-9-9", "f-9-9", "ped-9-9")),
								"corpo com id de A: " + resumo(texto(comIdDeA)) + " | com id inexistente: " + resumo(texto(inexistente)));
						confere(falhas, rota, !texto(comIdDeA).contains(MARCA_DE_A), "a resposta trouxe dado de A: " + resumo(texto(comIdDeA)));
					}
					case "escrita", "global" -> {
						var r = chamarFora(metodo, preencher(modelo, true), tokenDeB, corpo);
						confere(falhas, rota, sucesso(r, pode401), "status " + r.getResponse().getStatus());
						confere(falhas, rota, !texto(r).contains(MARCA_DE_A), "a resposta trouxe dado de A: " + resumo(texto(r)));
					}
					case "equipe" -> {
						// as rotas da equipe (F4b, D12): o usuário do painel, de qualquer cliente e com todas as funções, recebe 403 "master"
						var r = chamarFora(metodo, preencher(modelo, true), tokenDeB, corpo);
						confere(falhas, rota, r.getResponse().getStatus() == 403 && texto(r).contains("\"master\""),
								"status " + r.getResponse().getStatus() + ", esperado 403 master");
					}
					case "so_instalacao" -> {
						var r = chamarFora(metodo, modelo, tokenDeB, corpo);
						confere(falhas, rota, r.getResponse().getStatus() == 403, "status " + r.getResponse().getStatus() + ", esperado 403 (D11)");
					}
					default -> falhas.add(rota + ": classe desconhecida " + classe);
				}
			}
			catch (RuntimeException erro) {
				falhas.add(rota + ": " + erro);
			}
		}

		assertThat(falhas).as("rotas que deixaram B ver ou alterar algo de A").isEmpty();
		// CAF4.17: nenhuma resposta, de nenhuma rota do contrato, traz dado de tabela da camada da equipe
		for (String sentinela : SENTINELAS_DA_EQUIPE) {
			assertThat(respostas.stream().filter(r -> r.contains(sentinela) && !daPropriaCobranca(r, sentinela)).toList())
					.as("respostas com o sentinela " + sentinela).isEmpty();
		}
		assertThat(respostas.size()).as("o teste chamou as rotas").isGreaterThan(30);
		assertThat(fotografiaDeA()).as("nenhuma linha de A mudou depois de todas as chamadas de B").isEqualTo(antes);
		assertThat(listasQueMostramAAoDonoDeA).as("o controle: listas em que o dono de A vê as próprias sementes")
				.hasSizeGreaterThanOrEqualTo(minimoDeListasComDado());
	}

	/**
	 * Exceção estreita ao CAF4.17 (spec da cobrança, D19; decisão do dono em 2026-11-28): o responsável de B recebe em
	 * {@code GET /api/conta/cobranca} o nome do plano e o link da fatura da PRÓPRIA assinatura (a sentinela é de B). Só essa rota e
	 * só esses dois sentinelas; ids do Asaas, documento e motivo seguem proibidos em toda resposta. Que B nunca recebe a cobrança de A
	 * é provado em {@code CobrancaDoClienteTest}.
	 */
	private static boolean daPropriaCobranca(String resposta, String sentinela) {
		return resposta.startsWith("GET /api/conta/cobranca -> ")
				&& ("SENTINELA-NOME-DO-PLANO".equals(sentinela) || "SENTINELA-LINK-DA-FATURA".equals(sentinela));
	}

	/** Quantas listas, no mínimo, mostram dado de A ao dono de A (o controle de que a busca pela marca funciona). */
	abstract int minimoDeListasComDado();

	/** Autenticado (o cliente de B foi achado: nunca 401 por usuário que "não existe") e sem erro do servidor (nenhum SemClienteNoContexto). */
	private static boolean sucesso(MvcResult r, boolean pode401) {
		int status = r.getResponse().getStatus();
		return status < 500 && (pode401 || status != 401);
	}

	private static void confere(List<String> falhas, String rota, boolean ok, String detalhe) {
		if (!ok) {
			falhas.add(rota + ": " + detalhe);
		}
	}

	private static String resumo(String texto) {
		return texto.length() > 200 ? texto.substring(0, 200) + "..." : texto;
	}
}
