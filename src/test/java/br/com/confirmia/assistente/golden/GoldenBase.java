package br.com.confirmia.assistente.golden;

import static br.com.confirmia.assistente.golden.JsonComparador.assertJsonIgual;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.nucleo.TesteBase;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec 22c: golden de resposta por rota. O cenário é o {@link CenarioSintetico}; cada rota do contrato do perfil
 * ({@code docs/contrato/openapi-<perfil>.json}) está num de três lugares: {@link #gets()} (um GET que devolve JSON),
 * {@link #erros()} (rota de escrita com o caso de erro) ou {@link #excluidas()} (com o motivo). Rota nova no contrato
 * sem lugar nenhum reprova pedindo o golden (CA22c.6). O golden é um arquivo por caso em
 * {@code src/test/resources/golden/<perfil>/}; a comparação é por árvore JSON, sem ordem de chaves. Para gravar ou
 * regravar (só com o motivo no PR): {@code -Dgolden.gravar=true}.
 */
abstract class GoldenBase extends TesteBase {

	private static final boolean GRAVAR = Boolean.getBoolean("golden.gravar");
	private static final ObjectMapper BONITO = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();
	/** Id que nunca existe no cenário. */
	static final String INEXISTENTE = "999999";

	/** Um caso de erro de uma rota de escrita: a operação do contrato, um rótulo e o pedido. */
	record Erro(String operacao, String rotulo, String metodo, String url, String corpo) {
	}

	abstract String perfil();

	/** O ATENDIMENTO só opera instâncias {@code atend-*} e o PESSOAL as outras. */
	String prefixoDaInstancia() {
		return "instancia-sintetica";
	}

	/** Caminho do contrato (com {chaves}) -> URL concreta do GET, para os GET que devolvem JSON. */
	abstract Map<String, String> gets();

	abstract List<Erro> erros();

	/** "METODO caminho" do contrato -> motivo de não ter golden JSON. */
	abstract Map<String, String> excluidas();

	@BeforeEach
	void semearCenario() {
		CenarioSintetico.semear(jdbc, prefixoDaInstancia());
	}

	@Test
	void ca22c_2_e_3_cada_get_json_do_contrato_bate_com_o_golden() throws Exception {
		var problemas = new ArrayList<String>();
		gets().forEach((caminho, url) -> conferir("GET " + caminho, "get", url, "GET", null, problemas));
		assertThat(problemas).as("goldens de GET do perfil %s", perfil()).isEmpty();
	}

	@Test
	void ca22c_4_erros_de_escrita_batem_com_o_golden() throws Exception {
		var problemas = new ArrayList<String>();
		for (Erro e : erros()) {
			conferir(e.operacao(), e.rotulo(), e.url(), e.metodo(), e.corpo(), problemas);
		}
		assertThat(problemas).as("goldens de erro do perfil %s", perfil()).isEmpty();
	}

	/** CA22c.6: a lista de rotas vem do arquivo do contrato; rota sem golden nem exclusão reprova. */
	@Test
	void ca22c_6_toda_rota_do_contrato_tem_golden_ou_exclusao_explicita() throws Exception {
		var doContrato = operacoesDoContrato();
		var cobertas = new LinkedHashSet<String>();
		gets().keySet().forEach(c -> cobertas.add("GET " + c));
		erros().forEach(e -> cobertas.add(e.operacao()));
		cobertas.addAll(excluidas().keySet());
		var semGolden = new ArrayList<String>();
		for (String op : doContrato) {
			if (!cobertas.contains(op)) {
				semGolden.add(op);
			}
		}
		assertThat(semGolden).as("rotas de openapi-%s.json sem golden: inclua o caso em gets()/erros() e grave com "
				+ "-Dgolden.gravar=true, ou exclua com o motivo em excluidas()", perfil()).isEmpty();
		var sobrando = new ArrayList<String>(cobertas);
		sobrando.removeAll(doContrato);
		assertThat(sobrando).as("casos de golden de rotas que não estão em openapi-%s.json", perfil()).isEmpty();
	}

	private Set<String> operacoesDoContrato() throws Exception {
		var ops = new LinkedHashSet<String>();
		var paths = JSON.readTree(Files.readString(Path.of("docs/contrato/openapi-" + perfil() + ".json"))).get("paths");
		for (String caminho : paths.propertyNames()) {
			for (String metodo : paths.get(caminho).propertyNames()) {
				ops.add(metodo.toUpperCase(Locale.ROOT) + " " + caminho);
			}
		}
		return ops;
	}

	private void conferir(String operacao, String rotulo, String url, String metodo, String corpo, List<String> problemas) {
		try {
			var b = MockMvcRequestBuilders.request(HttpMethod.valueOf(metodo), url)
				.header("Authorization", "Bearer " + tokenDoDono());
			if (corpo != null) {
				b.contentType(MediaType.APPLICATION_JSON).content(corpo);
			}
			var resposta = chamar(b).getResponse();
			String texto = resposta.getContentAsString(StandardCharsets.UTF_8);
			Path arquivo = Path.of("src/test/resources/golden", perfil(), nomeDoArquivo(operacao, rotulo));
			if (url.contains(".csv")) {
				conferirTexto(arquivo, resposta.getStatus(), texto, problemas);
				return;
			}
			var envelope = new LinkedHashMap<String, Object>();
			envelope.put("status", resposta.getStatus());
			envelope.put("corpo", texto.isEmpty() ? null : JSON.readTree(texto));
			String atual = BONITO.writeValueAsString(envelope);
			if (GRAVAR) {
				Files.createDirectories(arquivo.getParent());
				Files.writeString(arquivo, atual + "\n", StandardCharsets.UTF_8);
				return;
			}
			if (!Files.exists(arquivo)) {
				problemas.add(operacao + " [" + rotulo + "]: golden ausente " + arquivo + " (grave com -Dgolden.gravar=true)");
				return;
			}
			try {
				assertJsonIgual(Files.readString(arquivo, StandardCharsets.UTF_8), atual);
			}
			catch (AssertionError diferente) {
				problemas.add(operacao + " [" + rotulo + "] (" + arquivo + "): " + diferente.getMessage());
			}
		}
		catch (Exception erro) {
			problemas.add(operacao + " [" + rotulo + "]: " + erro);
		}
	}

	/** CSV: a ordem importa, então o golden é o texto exato (CA22c.5); a primeira linha do arquivo é o status. */
	private void conferirTexto(Path arquivo, int status, String texto, List<String> problemas) throws Exception {
		if (status != 200) {
			problemas.add(arquivo + ": status " + status + " em vez de 200");
			return;
		}
		if (GRAVAR) {
			Files.createDirectories(arquivo.getParent());
			Files.write(arquivo, texto.getBytes(StandardCharsets.UTF_8));
			return;
		}
		if (!Files.exists(arquivo)) {
			problemas.add("golden ausente " + arquivo + " (grave com -Dgolden.gravar=true)");
			return;
		}
		if (!java.util.Arrays.equals(Files.readAllBytes(arquivo), texto.getBytes(StandardCharsets.UTF_8))) {
			problemas.add(arquivo + ": o CSV difere byte a byte do golden");
		}
	}

	static String nomeDoArquivo(String operacao, String rotulo) {
		String slug = operacao.toLowerCase(Locale.ROOT).replaceAll("/$", "-barra").replaceAll("[^a-z0-9]+", "-")
			.replaceAll("^-|-$", "");
		boolean csv = operacao.endsWith(".csv");
		return slug + (rotulo.equals("get") ? "" : "--" + rotulo) + (csv ? ".csv" : ".json");
	}

	/** Mapa ordenado para os subtipos montarem as tabelas. */
	static Map<String, String> mapa(String... paresCaminhoUrl) {
		var m = new TreeMap<String, String>();
		for (int i = 0; i < paresCaminhoUrl.length; i += 2) {
			m.put(paresCaminhoUrl[i], paresCaminhoUrl[i + 1]);
		}
		return m;
	}
}
