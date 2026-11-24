package br.com.confirmia.assistente.servicos;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.conversas.DestinosEmUso;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.json.JsonDoPython;
import br.com.confirmia.assistente.base.seguranca.Permissoes;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.banco.TextoParaBanco;
import br.com.confirmia.assistente.servicos.ModelosDeServico.ServicoIn;
import br.com.confirmia.assistente.servicos.ModelosDeServico.ServicoTesteIn;
import br.com.confirmia.assistente.servicos.infra.RepositorioDeServicos;
import br.com.confirmia.assistente.servicos.infra.RepositorioDeServicos.Servico;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** /api/servicos (rotas.py:1206-1340): CRUD e os dois testes (com id e com os valores do formulário). */
@RestController
class ServicosController {

	private static final String ROTA = "/api/servicos";
	private static final String NOME_REPETIDO = "Já existe um serviço com esse nome";
	/** Spec 13 do Python: quem só vê os serviços não recebe os valores dos cabeçalhos (podem levar credenciais). */
	private static final String VALOR_MASCARADO = "••••••";
	private static final JsonMapper JSON = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

	private final RepositorioDeServicos repositorio;
	private final DestinosEmUso emUso;
	private final Permissoes permissoes;
	private final TestadorDeServico testador;

	ServicosController(RepositorioDeServicos repositorio, DestinosEmUso emUso, Permissoes permissoes,
			TestadorDeServico testador) {
		this.repositorio = repositorio;
		this.emUso = emUso;
		this.permissoes = permissoes;
		this.testador = testador;
	}

	@GetMapping(ROTA)
	@ExigePermissao(funcao = "servicos", nivel = "ver")
	List<Map<String, Object>> listar(@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		boolean mascarar = mascararHeaders(sessao);
		return repositorio.listar().stream().map(s -> saida(s, mascarar)).collect(Collectors.toList());
	}

	@GetMapping(ROTA + "/{id}")
	@ExigePermissao(funcao = "servicos", nivel = "ver")
	Map<String, Object> obter(@PathVariable("id") String idBruto, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		return saida(existente(idDoCaminho(idBruto)), mascararHeaders(sessao));
	}

	@PostMapping(ROTA)
	@ExigePermissao(funcao = "servicos", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> criar(HttpServletRequest requisicao,
			@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros);
		ServicoIn corpo = ModelosDeServico.lerServicoIn(corpoJson, erros);
		erros.lancarSeHouver();

		boolean libera = Boolean.TRUE.equals(corpo.permiteRedeInterna()) && sessao.dono();
		TextoParaBanco.exigirGravavel(corpo.nome(), corpo.webhookUrl());
		long id;
		try {
			id = repositorio.inserir(corpo.nome(), corpo.webhookUrl(), JsonDoPython.objeto(corpo.headers()), corpo.ativo(),
					libera);
		}
		catch (RepositorioDeServicos.NomeRepetido repetido) {
			throw new ErroHttp(409, NOME_REPETIDO);
		}
		// O Python devolve a linha sem mascarar (quem criou acabou de mandar os valores)
		return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
				.body(saida(existente(id), false));
	}

	@PutMapping(ROTA + "/{id}")
	@ExigePermissao(funcao = "servicos", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> atualizar(@PathVariable("id") String idBruto, HttpServletRequest requisicao,
			@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros);
		ServicoIn corpo = ModelosDeServico.lerServicoIn(corpoJson, erros);
		erros.lancarSeHouver();

		Servico servico = existente(id);
		boolean libera = servico.permiteRedeInterna();
		if (sessao.dono() && corpo.permiteRedeInterna() != null) {
			libera = corpo.permiteRedeInterna();
		}
		else if (!corpo.webhookUrl().equals(servico.webhookUrl())) {
			// A liberação do dono vale só para o endereço que ele viu: outro endereço, por outra sessão, a derruba
			libera = false;
		}
		// Só ao desativar, como no agente: o roteamento ignora serviço inativo e a conversa ficaria muda
		if (servico.ativo() && !corpo.ativo()) {
			emUso.recusarSeEmUso("SERVICO", id);
		}
		TextoParaBanco.exigirGravavel(corpo.nome(), corpo.webhookUrl());
		try {
			repositorio.atualizar(id, corpo.nome(), corpo.webhookUrl(), JsonDoPython.objeto(corpo.headers()), corpo.ativo(),
					libera);
		}
		catch (RepositorioDeServicos.NomeRepetido repetido) {
			throw new ErroHttp(409, NOME_REPETIDO);
		}
		return saida(existente(id), false);
	}

	@DeleteMapping(ROTA + "/{id}")
	@ExigePermissao(funcao = "servicos", nivel = "editar")
	ResponseEntity<Void> excluir(@PathVariable("id") String idBruto) {
		long id = idDoCaminho(idBruto);
		existente(id);
		emUso.recusarSeEmUso("SERVICO", id);
		repositorio.excluir(id);
		return ResponseEntity.noContent().build();
	}

	/** Spec 40 D7 do Python: testa com os valores do formulário, pelas mesmas regras e o mesmo prazo do teste salvo. */
	@PostMapping(ROTA + "/testar")
	@ExigePermissao(funcao = "servicos", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> testarSemSalvar(HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros);
		ServicoTesteIn corpo = ModelosDeServico.lerServicoTesteIn(corpoJson, erros);
		erros.lancarSeHouver();

		// A liberação só vale se a sessão for do dono
		boolean libera = Boolean.TRUE.equals(corpo.permiteRedeInterna()) && sessao.dono();
		String nome = corpo.nome().isEmpty() ? "(sem nome)" : corpo.nome();
		return testador.testar(nome, corpo.webhookUrl(), corpo::headers, libera);
	}

	@PostMapping(ROTA + "/{id}/testar")
	@ExigePermissao(funcao = "servicos", nivel = "editar")
	Map<String, Object> testar(@PathVariable("id") String idBruto) {
		Servico servico = existente(idDoCaminho(idBruto));
		return testador.testar(servico.nome(), servico.webhookUrl(), () -> headersDoBanco(servico.headersJson()),
				servico.permiteRedeInterna());
	}

	// --- apoio ---

	private static long idDoCaminho(String bruto) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", bruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		return id;
	}

	private Servico existente(long id) {
		return repositorio.achar(id).orElseThrow(() -> new ErroHttp(404, "Serviço não encontrado"));
	}

	private boolean mascararHeaders(Sessao sessao) {
		if (sessao.dono()) {
			return false;
		}
		return !CatalogoDePermissoes.EDITAR.equals(permissoes.efetivas(sessao.usuarioId()).get("servicos"));
	}

	/** O {@code json.loads(headers_json or "{}")}: falha de leitura sobe e vira o {@code erro} do teste. */
	private static Map<String, String> headersDoBanco(String bruto) {
		JsonNode no = JSON.readTree(bruto == null || bruto.isEmpty() ? "{}" : bruto);
		if (!no.isObject()) {
			throw new ClassCastException("headers_json não é um objeto");
		}
		var headers = new LinkedHashMap<String, String>();
		for (String chave : no.propertyNames()) {
			if (!no.get(chave).isString()) {
				throw new ClassCastException("header que não é texto");
			}
			headers.put(chave, no.get(chave).asString());
		}
		return headers;
	}

	/** servico_saida: sem headers_json, com os cabeçalhos (mascarados para quem só vê) e os bools como bool. */
	private Map<String, Object> saida(Servico s, boolean mascarar) {
		Map<String, String> headers;
		try {
			headers = headersDoBanco(s.headersJson());
		}
		catch (RuntimeException ilegivel) {
			headers = Map.of();
		}
		var visiveis = new LinkedHashMap<String, String>();
		headers.forEach((nome, valor) -> visiveis.put(nome, mascarar ? VALOR_MASCARADO : valor));
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("id", s.id());
		corpo.put("nome", s.nome());
		corpo.put("webhook_url", s.webhookUrl());
		corpo.put("ativo", s.ativo());
		corpo.put("criado_em", s.criadoEm());
		corpo.put("permite_rede_interna", s.permiteRedeInterna());
		corpo.put("headers", visiveis);
		return corpo;
	}
}
