package br.com.confirmia.assistente.atendimento.nicho;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.retomada.TentativaDaRetomada;
import br.com.confirmia.assistente.atendimento.retomada.ValidacaoDaRetomada;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Os modelos de nicho do repositório (D9), hoje só a semente e a fonte da cópia para o número ({@link AplicacaoDoModelo}, que a I3 passa a fazer do banco): lê {@code <local>/<nicho>/{modelo.json, instrucoes.md, base.md, retomadas.json, mensagem_transferencia.txt,
 * regras.md}} uma vez, na subida. Um modelo malformado (JSON inválido, arquivo faltando ou vazio, versão ausente, nome de pasta diferente do nicho,
 * retomada que a D3 recusaria) derruba a subida: um modelo quebrado nunca chega a um cliente. As regras do segmento que a IA recebe não saem daqui: saem da versão
 * publicada no banco (spec I1, {@code CamadasDaIa}), e um teste confere que a carga da V34 é igual a estes arquivos.
 */
@Component
@NoPerfilAtendimento
public class ModelosDeNicho {

	static final List<String> ARQUIVOS = List.of("modelo.json", "instrucoes.md", "base.md", "retomadas.json", "mensagem_transferencia.txt", "regras.md");
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final Map<String, ModeloDeNicho> modelos;

	@Autowired
	ModelosDeNicho(PropriedadesDoNicho propriedades) {
		this(propriedades.local());
	}

	/** Para os testes: uma pasta de modelos qualquer. */
	public ModelosDeNicho(String local) {
		this.modelos = Collections.unmodifiableMap(carregar(local));
	}

	/** Um item de {@code GET /api/atendimento/nichos}. */
	@JsonPropertyOrder({"nicho", "versao", "nome"})
	public record ItemDaLista(@JsonProperty("nicho") String nicho, @JsonProperty("versao") int versao, @JsonProperty("nome") String nome) {
	}

	/** Os modelos na ordem do nome do nicho. */
	public List<ItemDaLista> lista() {
		return modelos.values().stream().map(m -> new ItemDaLista(m.nicho(), m.versao(), m.nome())).toList();
	}

	public Optional<ModeloDeNicho> modelo(String nicho) {
		return Optional.ofNullable(modelos.get(nicho));
	}

	private static Map<String, ModeloDeNicho> carregar(String local) {
		var arquivos = new TreeMap<String, Map<String, Resource>>();
		try {
			for (Resource r : new PathMatchingResourcePatternResolver().getResources(local + "/*/*")) {
				if (!r.isReadable() || r.getFilename() == null) {
					continue;
				}
				// A pasta é o penúltimo segmento do caminho (no disco e dentro do jar)
				String caminho = r.getURL().getPath();
				int ultima = caminho.lastIndexOf('/');
				int penultima = ultima > 0 ? caminho.lastIndexOf('/', ultima - 1) : -1;
				if (penultima >= 0) {
					arquivos.computeIfAbsent(caminho.substring(penultima + 1, ultima), k -> new LinkedHashMap<>()).put(r.getFilename(), r);
				}
			}
		}
		catch (IOException erro) {
			throw new IllegalStateException("modelos de nicho: não consegui listar " + local, erro);
		}
		var saida = new TreeMap<String, ModeloDeNicho>();
		arquivos.forEach((pasta, itens) -> saida.put(pasta, ler(pasta, itens)));
		return saida;
	}

	private static ModeloDeNicho ler(String pasta, Map<String, Resource> itens) {
		for (String nome : ARQUIVOS) {
			if (!itens.containsKey(nome)) {
				throw new IllegalStateException("modelo de nicho '" + pasta + "': falta o arquivo " + nome);
			}
		}
		JsonNode cabecalho = json(pasta, "modelo.json", itens);
		String nicho = cabecalho.path("nicho").isString() ? cabecalho.path("nicho").asString() : "";
		String nome = cabecalho.path("nome").isString() ? cabecalho.path("nome").asString().strip() : "";
		JsonNode versao = cabecalho.path("versao");
		if (!nicho.equals(pasta) || nome.isEmpty() || !versao.isIntegralNumber() || !versao.canConvertToInt() || versao.intValue() < 1) {
			throw new IllegalStateException("modelo de nicho '" + pasta + "': modelo.json precisa de nicho (igual à pasta), nome e versao inteira >= 1");
		}
		JsonNode retomadas = json(pasta, "retomadas.json", itens);
		if (!retomadas.isArray()) {
			throw new IllegalStateException("modelo de nicho '" + pasta + "': retomadas.json precisa ser uma lista");
		}
		var tentativas = new ArrayList<TentativaDaRetomada>();
		for (JsonNode t : retomadas) {
			if (!t.path("apos_dias").isIntegralNumber() || !t.path("apos_dias").canConvertToInt() || !t.path("texto").isString()) {
				throw new IllegalStateException("modelo de nicho '" + pasta + "': retomadas.json com item sem apos_dias ou texto");
			}
			tentativas.add(new TentativaDaRetomada(t.path("apos_dias").intValue(), t.path("texto").asString()));
		}
		List<TentativaDaRetomada> limpas;
		try {
			limpas = ValidacaoDaRetomada.tentativas(tentativas, true);
		}
		catch (ErroHttp recusa) {
			throw new IllegalStateException("modelo de nicho '" + pasta + "': retomadas.json recusada pela regra da retomada (" + recusa.getMessage() + ")");
		}
		return new ModeloDeNicho(nicho, versao.intValue(), nome, texto(pasta, "instrucoes.md", itens), texto(pasta, "base.md", itens), limpas,
				texto(pasta, "mensagem_transferencia.txt", itens), texto(pasta, "regras.md", itens));
	}

	private static String texto(String pasta, String arquivo, Map<String, Resource> itens) {
		try {
			String lido = new String(Objects.requireNonNull(itens.get(arquivo)).getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
			if (lido.isEmpty()) {
				throw new IllegalStateException("modelo de nicho '" + pasta + "': o arquivo " + arquivo + " está vazio");
			}
			return lido;
		}
		catch (IOException erro) {
			throw new IllegalStateException("modelo de nicho '" + pasta + "': não consegui ler " + arquivo, erro);
		}
	}

	private static JsonNode json(String pasta, String arquivo, Map<String, Resource> itens) {
		try {
			return JSON.readTree(texto(pasta, arquivo, itens));
		}
		catch (RuntimeException invalido) {
			if (invalido instanceof IllegalStateException estado) {
				throw estado;
			}
			throw new IllegalStateException("modelo de nicho '" + pasta + "': " + arquivo + " não é um JSON válido", invalido);
		}
	}
}
