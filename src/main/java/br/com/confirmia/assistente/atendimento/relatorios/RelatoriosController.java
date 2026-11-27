package br.com.confirmia.assistente.atendimento.relatorios;

import java.util.List;
import java.util.Set;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoComPainelDoCliente;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Os relatórios do cliente (spec R, D9): lista, prévia ao vivo, emitir de período livre e abrir um emitido. Função {@code cliente_relatorio}: quem não a tem (a
 * "Recepção") recebe 403; a sessão de acesso da equipe lê em {@code ver} e emite em {@code editar} (em {@code ver} o interceptor recusa a escrita com
 * {@code somente_leitura}). Toda resposta leva {@code Cache-Control: no-store} (D12). Com a chave desligada o controller nem sobe e a rota dá 404.
 */
@RestController
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.relatorios.ativo", havingValue = "true")
class RelatoriosController {

	private static final String ROTA = "/api/cliente/relatorios";
	private static final int LIMITE_DATA = 40;

	private final Relatorios relatorios;

	RelatoriosController(Relatorios relatorios) {
		this.relatorios = relatorios;
	}

	private static <T> ResponseEntity<T> semCache(HttpStatus status, T corpo) {
		return ResponseEntity.status(status).header("Cache-Control", "no-store").contentType(MediaType.APPLICATION_JSON).body(corpo);
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@SoComPainelDoCliente
	@ExigePermissao(funcao = "cliente_relatorio", nivel = "ver")
	ResponseEntity<List<Relatorios.Item>> listar() {
		return semCache(HttpStatus.OK, relatorios.listar());
	}

	@GetMapping(ROTA + "/previa")
	@SoNoAtendimento
	@SoComPainelDoCliente
	@ExigePermissao(funcao = "cliente_relatorio", nivel = "ver")
	ResponseEntity<Relatorios.Relatorio> previa(HttpServletRequest requisicao) {
		var erros = new Erros();
		String desde = Pydantic.textoDaConsulta(requisicao, erros, "desde", LIMITE_DATA);
		String ate = Pydantic.textoDaConsulta(requisicao, erros, "ate", LIMITE_DATA);
		erros.lancarSeHouver();
		return semCache(HttpStatus.OK, relatorios.previa(relatorios.calculo().periodo(desde, ate)));
	}

	@PostMapping(ROTA)
	@SoNoAtendimento
	@SoComPainelDoCliente
	@ExigePermissao(funcao = "cliente_relatorio", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Relatorios.Relatorio> emitir(HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		var corpo = Pydantic.objeto(erros, Pydantic.loc("body"), Pydantic.corpoJson(requisicao, erros));
		String desde = "";
		String ate = "";
		if (corpo != null) {
			Pydantic.extraProibido(erros, Pydantic.loc("body"), corpo, Set.of("desde", "ate"));
			desde = data(erros, corpo, "desde");
			ate = data(erros, corpo, "ate");
		}
		erros.lancarSeHouver();
		var periodo = relatorios.calculo().periodo(desde, ate);
		return semCache(HttpStatus.CREATED, relatorios.emitirPeriodo(periodo, emitidoPor(sessao)));
	}

	@GetMapping(ROTA + "/{id}")
	@SoNoAtendimento
	@SoComPainelDoCliente
	@ExigePermissao(funcao = "cliente_relatorio", nivel = "ver")
	ResponseEntity<Relatorios.Relatorio> abrir(@PathVariable("id") String idBruto) {
		if ("config".equals(idBruto)) {
			// A rota da config (R3) só existe com a chave da conta em reais: sem ela, "config" não é id, é rota que não existe
			throw new ErroHttp(404, "Not Found");
		}
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		return semCache(HttpStatus.OK, relatorios.abrir(id).orElseThrow(() -> new ErroHttp(404, "Relatório não encontrado")));
	}

	/** {@code equipe:<login>} (o login da sessão da equipe já vem assim) ou {@code usuario:<id>}. */
	static String emitidoPor(Sessao sessao) {
		return sessao.daEquipe() ? sessao.login() : "usuario:" + sessao.usuarioId();
	}

	/** Uma data do corpo, obrigatória, como texto (o formato e o intervalo são conferidos pelo cálculo, com o 422 da spec 15). */
	private static String data(Erros erros, tools.jackson.databind.JsonNode corpo, String nome) {
		var no = corpo.get(nome);
		if (no == null) {
			Pydantic.faltando(erros, Pydantic.loc("body", nome));
			return "";
		}
		String texto = Pydantic.texto(erros, Pydantic.loc("body", nome), no, true, 1, LIMITE_DATA, null);
		return texto == null ? "" : texto;
	}
}
