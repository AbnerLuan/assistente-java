package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import tools.jackson.databind.JsonNode;

/**
 * CA02.16: os caminhos, os métodos, os parâmetros e os esquemas de corpo das 7 rotas são exatamente os de
 * docs/contrato/openapi-{atendimento,pessoal}.json (como ContratoDeLogsTest). O teste lê o JSON e sonda o
 * Java nas bordas de cada parâmetro e de cada campo. As rotas fora do recorte (conectar-novo, /qr, /reconectar) estão
 * no contrato do Python e ficam lá: não são exigidas do Java.
 */
abstract class ContratoDeNumerosBase extends NumerosComEvolution {

	private static final List<String[]> ROTAS = List.of(
			new String[]{"/api/numeros", "get"},
			new String[]{"/api/numeros", "post"},
			new String[]{"/api/numeros/{id}", "patch"},
			new String[]{"/api/numeros/{id}", "delete"},
			new String[]{"/api/numeros/{id}/sincronizar-webhook", "post"},
			new String[]{"/api/numeros/{id}/status", "get"},
			new String[]{"/api/numeros/{id}/desconectar", "post"});
	private static final List<String> METODOS = List.of("get", "post", "put", "patch", "delete");

	private final AtomicInteger seq = new AtomicInteger();

	private JsonNode contrato() throws Exception {
		String perfil = atendimento() ? "atendimento" : "pessoal";
		return JSON.readTree(Files.readString(Path.of("docs/contrato/openapi-" + perfil + ".json")));
	}

	private static JsonNode resolver(JsonNode raiz, JsonNode no) {
		return no.has("$ref") ? raiz.at(no.get("$ref").asString().substring(1)) : no;
	}

	/** O ramo não nulo de um anyOf (ou o próprio esquema). */
	private static JsonNode semNulo(JsonNode raiz, JsonNode esquema) {
		if (esquema.has("anyOf")) {
			for (JsonNode ramo : esquema.get("anyOf")) {
				if (!"null".equals(ramo.path("type").asString())) {
					return resolver(raiz, ramo);
				}
			}
		}
		return resolver(raiz, esquema);
	}

	private static boolean aceitaNulo(JsonNode esquema) {
		if (esquema.has("anyOf")) {
			for (JsonNode ramo : esquema.get("anyOf")) {
				if ("null".equals(ramo.path("type").asString())) {
					return true;
				}
			}
		}
		return false;
	}

	private String novaInstancia() {
		return inst("c" + seq.incrementAndGet());
	}

	private long novoNumero() {
		String nome = novaInstancia();
		evo.instancia(nome, "open", JID_DO_BOT);
		return semearNumero(nome);
	}

	private MvcResult chamar(String caminho, String metodo, long id, String corpo) {
		return enviar(metodo.toUpperCase(), caminho.replace("{id}", String.valueOf(id)), tokenDoDono(), corpo);
	}

	private String corpoValidoDe(String caminho, String metodo) {
		if (caminho.equals("/api/numeros") && metodo.equals("post")) {
			return corpoJson("instancia", novaInstancia(), "apelido", "Novo");
		}
		if (metodo.equals("patch")) {
			return corpoJson("apelido", "Novo nome");
		}
		return null;
	}

	private static boolean ehListaDoPydantic(MvcResult r) {
		return corpo(r).has("detail") && corpo(r).get("detail").isArray();
	}

	@Test
	void ca02_16_as_7_rotas_e_so_os_metodos_do_contrato_existem_no_java() throws Exception {
		var paths = contrato().get("paths");
		for (String[] rota : ROTAS) {
			assertThat(paths.has(rota[0])).as(rota[0] + " está no contrato").isTrue();
			assertThat(paths.get(rota[0]).has(rota[1])).as(rota[1] + " " + rota[0] + " está no contrato").isTrue();
		}
		var caminhos = new TreeSet<String>();
		ROTAS.forEach(r -> caminhos.add(r[0]));
		for (String caminho : caminhos) {
			for (String metodo : METODOS) {
				long id = novoNumero();
				String corpo = metodo.equals("get") || metodo.equals("delete") ? null : "{}";
				var r = chamar(caminho, metodo, id, corpo);
				if (paths.get(caminho).has(metodo)) {
					assertThat(status(r)).as(metodo + " " + caminho).isNotIn(404, 405).isLessThan(600);
				}
				else {
					assertThat(status(r)).as(metodo + " " + caminho + " fora do contrato").isEqualTo(405);
					assertThat(corpo(r).get("detail").asString()).isEqualTo("Method Not Allowed");
				}
			}
		}
	}

	@Test
	void ca02_16_o_id_do_caminho_tem_os_limites_do_contrato_nas_5_rotas_com_id() throws Exception {
		var raiz = contrato();
		jdbc.sql("DELETE FROM numero").update(); // o id mínimo (1) não pode existir: o esperado é 404
		int sondadas = 0;
		for (String[] rota : ROTAS) {
			var parametros = raiz.get("paths").get(rota[0]).get(rota[1]).get("parameters");
			for (JsonNode p : parametros) {
				if (!p.get("in").asString().equals("path")) {
					continue;
				}
				sondadas++;
				assertThat(p.get("name").asString()).isEqualTo("id");
				assertThat(p.get("required").asBoolean()).isTrue();
				JsonNode e = p.get("schema");
				assertThat(e.get("type").asString()).isEqualTo("integer");
				var minimo = new BigInteger(e.get("minimum").asString());
				var maximo = new BigInteger(e.get("maximum").asString());
				assertThat(maximo).isEqualTo(BigInteger.valueOf(Long.MAX_VALUE));
				String corpo = rota[1].equals("patch") ? "{}" : null;
				for (var fora : List.of(minimo.subtract(BigInteger.ONE), maximo.add(BigInteger.ONE))) {
					var r = enviar(rota[1].toUpperCase(), rota[0].replace("{id}", fora.toString()), tokenDoDono(), corpo);
					assertThat(status(r)).as(rota[1] + " " + rota[0] + " id=" + fora).isEqualTo(422);
					assertThat(ehListaDoPydantic(r)).isTrue();
				}
				for (var dentro : List.of(minimo, maximo)) {
					var r = enviar(rota[1].toUpperCase(), rota[0].replace("{id}", dentro.toString()), tokenDoDono(), corpo);
					assertThat(status(r)).as(rota[1] + " " + rota[0] + " id=" + dentro).isEqualTo(404);
				}
			}
		}
		assertThat(sondadas).isEqualTo(5);
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca02_16_o_header_authorization_e_opcional_no_contrato_e_sem_ele_o_java_da_401_e_nao_422() throws Exception {
		var raiz = contrato();
		long id = novoNumero();
		for (String[] rota : ROTAS) {
			boolean achou = false;
			for (JsonNode p : raiz.get("paths").get(rota[0]).get(rota[1]).get("parameters")) {
				if (p.get("in").asString().equals("header")) {
					achou = true;
					assertThat(p.get("name").asString()).isEqualToIgnoringCase("authorization");
					assertThat(p.get("required").asBoolean()).isFalse();
				}
			}
			assertThat(achou).as(rota[0] + " " + rota[1] + " declara o header").isTrue();
			var r = enviar(rota[1].toUpperCase(), rota[0].replace("{id}", String.valueOf(id)), null,
					rota[1].equals("post") || rota[1].equals("patch") ? "{}" : null);
			assertThat(status(r)).as(rota[0] + " " + rota[1]).isEqualTo(401);
		}
	}

	@Test
	void ca02_16_o_corpo_do_post_segue_o_esquema_NumeroIn_do_contrato() throws Exception {
		var raiz = contrato();
		var corpoDoContrato = raiz.get("paths").get("/api/numeros").get("post").get("requestBody");
		assertThat(corpoDoContrato.get("required").asBoolean()).isTrue();
		var esquema = resolver(raiz, corpoDoContrato.get("content").get("application/json").get("schema"));
		var propriedades = esquema.get("properties");
		var obrigatorios = new ArrayList<String>();
		esquema.get("required").forEach(n -> obrigatorios.add(n.asString()));

		// cada campo obrigatório ausente dá 422 "missing" com o loc certo
		for (String falta : obrigatorios) {
			var campos = new java.util.LinkedHashMap<String, Object>();
			campos.put("instancia", novaInstancia());
			campos.put("apelido", "A");
			campos.remove(falta);
			var r = post("/api/numeros", JSON.writeValueAsString(campos));
			espera422Pydantic(r, "missing", "Field required", null, "body", falta);
		}
		// os campos opcionais do contrato não são exigidos
		assertThat(obrigatorios).doesNotContain("destino_padrao");
		assertThat(propriedades.has("destino_padrao")).isTrue();
		assertThat(aceitaNulo(propriedades.get("destino_padrao"))).isTrue();
		assertThat(status(post("/api/numeros", "{\"instancia\":\"" + novaInstancia()
				+ "\",\"apelido\":\"A\",\"destino_padrao\":null}"))).isEqualTo(201);

		// apelido: minLength e maxLength do contrato (valem depois do strip)
		var apelido = propriedades.get("apelido");
		int minimo = apelido.get("minLength").asInt();
		int maximo = apelido.get("maxLength").asInt();
		assertThat(status(post("/api/numeros", corpoJson("instancia", novaInstancia(), "apelido", "a".repeat(minimo)))))
				.isEqualTo(201);
		assertThat(status(post("/api/numeros", corpoJson("instancia", novaInstancia(), "apelido", "a".repeat(maximo)))))
				.isEqualTo(201);
		assertThat(status(post("/api/numeros",
				corpoJson("instancia", novaInstancia(), "apelido", "a".repeat(Math.max(0, minimo - 1))))))
				.isEqualTo(422);
		assertThat(status(post("/api/numeros", corpoJson("instancia", novaInstancia(), "apelido", "a".repeat(maximo + 1)))))
				.isEqualTo(422);

		// instancia: o padrão do contrato (o mesmo regex, sem as âncoras ^$ ... ainda assim valendo o texto todo)
		var instancia = propriedades.get("instancia");
		var padrao = Pattern.compile(instancia.get("pattern").asString());
		for (String bom : List.of("abc-1_x", "0", "a".repeat(40))) {
			assertThat(padrao.matcher(bom).find()).isTrue();
			String nome = atendimento() && !bom.startsWith("atend-") ? "atend-" + bom.substring(0, Math.min(bom.length(), 30))
					: bom;
			assertThat(status(cadastrar(nome, "ok"))).as(nome).isEqualTo(201);
		}
		for (String mau : List.of("ABC", "a b", "a.b", "a".repeat(41), "")) {
			assertThat(padrao.matcher(mau).find()).isFalse();
			var r = post("/api/numeros", corpoJson("instancia", mau, "apelido", "ok"));
			assertThat(status(r)).as(mau).isEqualTo(422);
			assertThat(ehListaDoPydantic(r)).isTrue();
		}

		// NumeroIn não proíbe campos extras: o Java os ignora
		assertThat(esquema.has("additionalProperties") && !esquema.get("additionalProperties").asBoolean(true)).isFalse();
		assertThat(status(post("/api/numeros", corpoJson("instancia", novaInstancia(), "apelido", "A", "extra", 1))))
				.isEqualTo(201);
	}

	@Test
	void ca02_16_o_corpo_do_patch_segue_o_esquema_NumeroUpdate_do_contrato() throws Exception {
		var raiz = contrato();
		var corpoDoContrato = raiz.get("paths").get("/api/numeros/{id}").get("patch").get("requestBody");
		assertThat(corpoDoContrato.get("required").asBoolean()).isTrue();
		var esquema = resolver(raiz, corpoDoContrato.get("content").get("application/json").get("schema"));
		var propriedades = esquema.get("properties");
		assertThat(esquema.has("required")).as("nenhum campo do PATCH é obrigatório").isFalse();
		assertThat(esquema.get("additionalProperties").asBoolean(true)).as("extra=forbid").isFalse();

		long id = novoNumero();
		// campo fora do contrato: 422 extra_forbidden
		var r = patch(id, corpoJson("instancia", "x"));
		espera422Pydantic(r, "extra_forbidden", "Extra inputs are not permitted", null, "body", "instancia");

		// cada campo do contrato é aceito, com um exemplo do seu tipo
		var nomes = new ArrayList<String>();
		propriedades.propertyNames().forEach(nomes::add);
		assertThat(nomes).containsExactlyInAnyOrder("apelido", "ativo", "bot_lid", "destino_padrao");
		for (String nome : nomes) {
			JsonNode e = propriedades.get(nome);
			Object exemplo = switch (nome) {
				case "apelido" -> "Novo";
				case "ativo" -> true;
				case "bot_lid" -> "123";
				default -> null; // destino_padrao: null limpa
			};
			assertThat(status(patch(id, corpoJson(nome, exemplo)))).as(nome).isEqualTo(200);
			if (aceitaNulo(e)) {
				assertThat(status(patch(id, "{\"" + nome + "\":null}"))).as(nome + " nulo").isEqualTo(200);
			}
			else {
				assertThat(status(patch(id, "{\"" + nome + "\":null}"))).as(nome + " não aceita nulo").isEqualTo(422);
			}
		}

		// apelido: limites do contrato
		var apelido = propriedades.get("apelido");
		assertThat(status(patch(id, corpoJson("apelido", "a".repeat(apelido.get("maxLength").asInt()))))).isEqualTo(200);
		assertThat(status(patch(id, corpoJson("apelido", "a".repeat(apelido.get("maxLength").asInt() + 1))))).isEqualTo(422);
		assertThat(status(patch(id, corpoJson("apelido", "")))).isEqualTo(422);

		// ativo é booleano, com default true que não vira escrita
		assertThat(propriedades.get("ativo").get("type").asString()).isEqualTo("boolean");
		assertThat(propriedades.get("ativo").get("default").asBoolean()).isTrue();
		assertThat(status(patch(id, corpoJson("ativo", "sim")))).isEqualTo(422);
		jdbc.sql("UPDATE numero SET ativo = FALSE WHERE id = ?").param(id).update();
		assertThat(status(patch(id, corpoJson("apelido", "Sem ativo")))).isEqualTo(200);
		assertThat(linha(id).get("ativo")).as("o default true do contrato não é gravado").isEqualTo(0);

		// bot_lid: o padrão do contrato
		var lid = Pattern.compile(semNulo(raiz, propriedades.get("bot_lid")).get("pattern").asString());
		assertThat(lid.matcher("123@lid").find()).isTrue();
		assertThat(status(patch(id, corpoJson("bot_lid", "123@lid")))).isEqualTo(200);
		for (String mau : List.of("abc", "1@LID", "", "1".repeat(31))) {
			assertThat(lid.matcher(mau).find()).isFalse();
			assertThat(status(patch(id, corpoJson("bot_lid", mau)))).as(mau).isEqualTo(422);
		}
	}

	@Test
	void ca02_16_destino_padrao_segue_o_esquema_DestinoPadraoIn_do_contrato() throws Exception {
		var raiz = contrato();
		var esquema = resolver(raiz, raiz.at("/components/schemas/DestinoPadraoIn"));
		var obrigatorios = new ArrayList<String>();
		esquema.get("required").forEach(n -> obrigatorios.add(n.asString()));
		assertThat(obrigatorios).containsExactly("tipo");
		var nomes = new ArrayList<String>();
		esquema.get("properties").propertyNames().forEach(nomes::add);
		assertThat(nomes).containsExactlyInAnyOrder("id", "modulo", "tipo");
		assertThat(aceitaNulo(esquema.get("properties").get("id"))).isTrue();
		assertThat(aceitaNulo(esquema.get("properties").get("modulo"))).isTrue();

		long numero = novoNumero();
		// tipo é obrigatório
		var r = patch(numero, "{\"destino_padrao\":{\"id\":1}}");
		espera422Pydantic(r, "missing", "Field required", null, "body", "destino_padrao", "tipo");
		// id: mínimo 1 do contrato (antes disso o erro é o do pydantic; no mínimo, o das regras de negócio)
		long minimo = semNulo(raiz, esquema.get("properties").get("id")).get("minimum").asLong();
		r = patch(numero, "{\"destino_padrao\":{\"tipo\":\"XPTO\",\"id\":" + (minimo - 1) + "}}");
		assertThat(status(r)).isEqualTo(422);
		assertThat(ehListaDoPydantic(r)).as("fora do mínimo: lista do pydantic").isTrue();
		r = patch(numero, "{\"destino_padrao\":{\"tipo\":\"XPTO\",\"id\":" + minimo + "}}");
		assertThat(status(r)).isEqualTo(422);
		assertThat(ehListaDoPydantic(r)).as("no mínimo: já é regra de negócio, texto").isFalse();
		// modulo nulo é aceito pelo esquema (o destino tipo desconhecido cai na regra de negócio)
		r = patch(numero, "{\"destino_padrao\":{\"tipo\":\"XPTO\",\"modulo\":null}}");
		assertThat(ehListaDoPydantic(r)).isFalse();
	}

	@Test
	void ca02_16_as_respostas_do_contrato_o_codigo_de_sucesso_de_cada_rota_e_o_422_do_pydantic() throws Exception {
		var raiz = contrato();
		var validacao = raiz.at("/components/schemas/HTTPValidationError");
		var erro = raiz.at("/components/schemas/ValidationError");
		var obrigatoriosDoErro = new ArrayList<String>();
		erro.get("required").forEach(n -> obrigatoriosDoErro.add(n.asString()));
		assertThat(validacao.get("properties").get("detail").get("items").get("$ref").asString())
				.endsWith("/ValidationError");

		for (String[] rota : ROTAS) {
			var respostas = raiz.get("paths").get(rota[0]).get(rota[1]).get("responses");
			var codigos = new ArrayList<String>();
			respostas.propertyNames().forEach(codigos::add);
			assertThat(codigos).as(rota[0] + " " + rota[1]).contains("422");
			// o 409 do limite de números e do aceite pendente (spec C, C1, D14) é do cliente que não é o da instalação: documentado, além do sucesso e do 422
			// e o 403 do limite de números (spec O, O7)
			var sem409 = codigos.stream().filter(c -> !c.equals("409") && !c.equals("403")).toList();
			assertThat(sem409).as(rota[0] + " " + rota[1] + " sem o 409").hasSize(2);
			String sucesso = sem409.stream().filter(c -> !c.equals("422")).findFirst().orElseThrow();
			long id = novoNumero();
			var r = chamar(rota[0], rota[1], id, corpoValidoDe(rota[0], rota[1]));
			assertThat(String.valueOf(status(r))).as(rota[1] + " " + rota[0] + ": " + texto(r)).isEqualTo(sucesso);
		}
		// o 422 de verdade tem a forma do esquema do contrato
		var r = post("/api/numeros", corpoJson("instancia", "INVALIDA", "apelido", ""));
		assertThat(status(r)).isEqualTo(422);
		for (JsonNode item : corpo(r).get("detail")) {
			for (String chave : obrigatoriosDoErro) {
				assertThat(item.has(chave)).as(chave).isTrue();
			}
			assertThat(item.get("loc").isArray()).isTrue();
			assertThat(item.get("msg").isString()).isTrue();
		}
	}
}
