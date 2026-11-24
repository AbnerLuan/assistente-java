package br.com.confirmia.assistente.agentes;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.agentes.ModelosDeAgente.AgenteIn;
import br.com.confirmia.assistente.agentes.infra.RepositorioDeAgentes;
import br.com.confirmia.assistente.agentes.infra.RepositorioDeAgentes.Agente;
import br.com.confirmia.assistente.conversas.ConsultaDeConversas;
import br.com.confirmia.assistente.conversas.ConversaSaida;
import br.com.confirmia.assistente.conversas.DestinosEmUso;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.json.JsonDoPython;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.banco.TextoParaBanco;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** /api/agentes (rotas.py:1088-1200): CRUD, duplicar e as conversas do agente. */
@RestController
class AgentesController {

	private static final Logger log = LoggerFactory.getLogger("assistente");
	private static final String ROTA = "/api/agentes";
	private static final String NOME_REPETIDO = "Já existe um agente com esse nome";
	/** Duplicar lê o nome livre e grava: serializado, para 10 pedidos juntos darem 10 nomes distintos. */
	private static final ReentrantLock DUPLICAR = new ReentrantLock();
	private static final JsonMapper JSON = JsonMapper.builder()
			.enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
			.build();

	private final RepositorioDeAgentes repositorio;
	private final FerramentasDoPerfil ferramentas;
	private final DestinosEmUso emUso;
	private final ConsultaDeConversas conversas;

	AgentesController(RepositorioDeAgentes repositorio, FerramentasDoPerfil ferramentas, DestinosEmUso emUso,
			ConsultaDeConversas conversas) {
		this.repositorio = repositorio;
		this.ferramentas = ferramentas;
		this.emUso = emUso;
		this.conversas = conversas;
	}

	@GetMapping(ROTA)
	@ExigePermissao(funcao = "agentes", nivel = "ver")
	List<Map<String, Object>> listar() {
		return repositorio.listar().stream().map(this::saida).collect(Collectors.toList());
	}

	@GetMapping(ROTA + "/{id}")
	@ExigePermissao(funcao = "agentes", nivel = "ver")
	Map<String, Object> obter(@PathVariable("id") String idBruto) {
		return saida(existente(idDoCaminho(idBruto)));
	}

	@PostMapping(ROTA)
	@ExigePermissao(funcao = "agentes", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> criar(HttpServletRequest requisicao) {
		var erros = new Erros();
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros);
		AgenteIn corpo = ModelosDeAgente.lerAgenteIn(corpoJson, erros);
		erros.lancarSeHouver();

		String json = validarFerramentas(corpo.ferramentas());
		TextoParaBanco.exigirGravavel(corpo.nome(), corpo.systemPrompt(), corpo.modelo());
		long id;
		try {
			id = repositorio.inserir(corpo.nome(), corpo.systemPrompt(), corpo.modelo(), json, corpo.ativo());
		}
		catch (RepositorioDeAgentes.NomeRepetido repetido) {
			throw new ErroHttp(409, NOME_REPETIDO);
		}
		return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
				.body(saida(existente(id)));
	}

	@PutMapping(ROTA + "/{id}")
	@ExigePermissao(funcao = "agentes", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> atualizar(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros);
		AgenteIn corpo = ModelosDeAgente.lerAgenteIn(corpoJson, erros);
		erros.lancarSeHouver();

		Agente agente = existente(id);
		String json = validarFerramentas(corpo.ferramentas());
		// Só ao desativar: um agente que já estava inativo continua editável
		if (agente.ativo() && !corpo.ativo()) {
			emUso.recusarSeEmUso("AGENTE", id);
		}
		TextoParaBanco.exigirGravavel(corpo.nome(), corpo.systemPrompt(), corpo.modelo());
		try {
			repositorio.atualizar(id, corpo.nome(), corpo.systemPrompt(), corpo.modelo(), json, corpo.ativo());
		}
		catch (RepositorioDeAgentes.NomeRepetido repetido) {
			throw new ErroHttp(409, NOME_REPETIDO);
		}
		return saida(existente(id));
	}

	@DeleteMapping(ROTA + "/{id}")
	@ExigePermissao(funcao = "agentes", nivel = "editar")
	ResponseEntity<Void> excluir(@PathVariable("id") String idBruto) {
		long id = idDoCaminho(idBruto);
		existente(id);
		emUso.recusarSeEmUso("AGENTE", id);
		repositorio.excluir(id);
		return ResponseEntity.noContent().build();
	}

	@PostMapping(ROTA + "/{id}/duplicar")
	@ExigePermissao(funcao = "agentes", nivel = "editar")
	ResponseEntity<Map<String, Object>> duplicar(@PathVariable("id") String idBruto) {
		long id = idDoCaminho(idBruto);
		DUPLICAR.lock();
		try {
			Agente agente = existente(id);
			String nome = NomeDaCopia.de(agente.nome(), "");
			int n = 2;
			while (repositorio.nomeExiste(nome)) {
				nome = NomeDaCopia.de(agente.nome(), " " + n);
				n++;
			}
			long novo;
			try {
				novo = repositorio.inserir(nome, agente.systemPrompt(), agente.modelo(), agente.ferramentasJson(),
						agente.ativo());
			}
			catch (RepositorioDeAgentes.NomeRepetido repetido) {
				throw new ErroHttp(409, NOME_REPETIDO);
			}
			return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
					.body(saida(existente(novo)));
		}
		finally {
			DUPLICAR.unlock();
		}
	}

	@GetMapping(ROTA + "/{id}/conversas")
	@ExigePermissao(funcao = "conversas", nivel = "ver")
	List<ConversaSaida> conversasDoAgente(@PathVariable("id") String idBruto) {
		long id = idDoCaminho(idBruto);
		existente(id);
		return conversas.consultar("WHERE c.destino_tipo = 'AGENTE' AND c.destino_id = ?", id);
	}

	// --- apoio ---

	private static long idDoCaminho(String bruto) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", bruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		return id;
	}

	private Agente existente(long id) {
		return repositorio.achar(id).orElseThrow(() -> new ErroHttp(404, "Agente não encontrado"));
	}

	/** validar_ferramentas: 422 com a lista no repr do Python; o JSON sai sem repetidas, na ordem da primeira. */
	private String validarFerramentas(List<String> nomes) {
		List<String> existentes = ferramentas.nomes();
		List<String> desconhecidas = nomes.stream().filter(n -> !existentes.contains(n)).toList();
		if (!desconhecidas.isEmpty()) {
			throw new ErroHttp(422, "Ferramentas desconhecidas: " + PythonTexto.reprDaLista(desconhecidas) + ". Existem: "
					+ PythonTexto.reprDaLista(existentes));
		}
		return JsonDoPython.lista(nomes.stream().distinct().toList());
	}

	/** agente_saida: sem ferramentas_json, com as ferramentas do perfil que o banco tem e ativo como bool. */
	private Map<String, Object> saida(Agente a) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("id", a.id());
		corpo.put("nome", a.nome());
		corpo.put("system_prompt", a.systemPrompt());
		corpo.put("modelo", a.modelo());
		corpo.put("ativo", a.ativo());
		corpo.put("criado_em", a.criadoEm());
		corpo.put("atualizado_em", a.atualizadoEm());
		corpo.put("ferramentas", nomesDasFerramentas(a));
		return corpo;
	}

	/** agentes.nomes_das_ferramentas: JSON ruim ou que não é lista dá vazio; só as que existem no perfil. */
	private List<String> nomesDasFerramentas(Agente a) {
		String bruto = a.ferramentasJson() == null || a.ferramentasJson().isEmpty() ? "[]" : a.ferramentasJson();
		JsonNode nos;
		try {
			nos = JSON.readTree(bruto);
		}
		catch (RuntimeException invalido) {
			log.error("ferramentas_json inválido no agente {}", a.id());
			return List.of();
		}
		if (nos == null || !nos.isArray()) {
			return List.of();
		}
		var nomes = new java.util.ArrayList<String>();
		for (JsonNode no : nos) {
			if (no.isString() && ferramentas.nomes().contains(no.asString())) {
				nomes.add(no.asString());
			}
		}
		return nomes;
	}
}
