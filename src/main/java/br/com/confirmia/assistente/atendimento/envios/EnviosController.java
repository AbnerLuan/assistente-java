package br.com.confirmia.assistente.atendimento.envios;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongConsumer;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.nucleo.ComCorpoJson;
import br.com.confirmia.assistente.nucleo.ErroHttp;
import br.com.confirmia.assistente.nucleo.Erros;
import br.com.confirmia.assistente.nucleo.ExigePermissao;
import br.com.confirmia.assistente.nucleo.NoPerfilAtendimento;
import br.com.confirmia.assistente.nucleo.Pydantic;
import br.com.confirmia.assistente.nucleo.Sessao;
import br.com.confirmia.assistente.nucleo.SoNoAtendimento;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import jakarta.servlet.http.HttpServletRequest;

/**
 * A API do envio em massa para o painel (rotas_envio.py). O {@code detail} dos erros é só o código: nunca o texto do lote, telefones nem
 * a resposta da Evolution. O {@code alvo} da auditoria leva só o id do caminho.
 */
@RestController
@NoPerfilAtendimento
class EnviosController {

	private static final String ROTA = "/api/atendimento/envios";
	private static final String PADRAO_ESTADO = "^(em_andamento|pausado|cancelado|concluido)$";
	private static final Pattern ESTADO = Pattern.compile("(em_andamento|pausado|cancelado|concluido)");
	private static final String FUNCAO = "atendimento_envio_massa";

	private final EnvioEmMassa regra;
	private final RepositorioDeNumeros numeros;

	EnviosController(EnvioEmMassa regra, RepositorioDeNumeros numeros) {
		this.regra = regra;
		this.numeros = numeros;
	}

	private static String ultimoValor(HttpServletRequest requisicao, String nome) {
		String[] valores = requisicao.getParameterValues(nome);
		return valores == null || valores.length == 0 ? null : valores[valores.length - 1];
	}

	private static ErroHttp recusa(ErroEnvio erro) {
		return new ErroHttp(erro.status(), erro.codigo());
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = FUNCAO, nivel = "ver")
	List<Map<String, Object>> listar(HttpServletRequest requisicao) {
		var erros = new Erros();
		Long numeroId = Pydantic.inteiroDaConsulta(requisicao, erros, "numero_id", 1, Long.MAX_VALUE);
		String estado = ultimoValor(requisicao, "estado");
		if (estado != null && !ESTADO.matcher(estado).matches()) {
			var ctx = new LinkedHashMap<String, Object>();
			ctx.put("pattern", PADRAO_ESTADO);
			erros.adicionar("string_pattern_mismatch", Pydantic.loc("query", "estado"),
					"String should match pattern '" + PADRAO_ESTADO + "'", estado, ctx);
		}
		Long limite = Pydantic.inteiroDaConsulta(requisicao, erros, "limite", 1, 200);
		erros.lancarSeHouver();
		return regra.listar(numeroId, estado, limite == null ? 50 : limite.intValue());
	}

	@PostMapping(ROTA + "/previa")
	@SoNoAtendimento
	@ExigePermissao(funcao = FUNCAO, nivel = "editar")
	@ComCorpoJson
	Map<String, Object> previa(HttpServletRequest requisicao) {
		var erros = new Erros();
		var corpo = ModelosDoEnvio.lerPreviaIn(Pydantic.corpoJson(requisicao, erros), erros);
		erros.lancarSeHouver();
		try {
			EnvioEmMassa.validarIntervalo(corpo.intervaloMinS(), corpo.intervaloMaxS());
			EnvioEmMassa.numeroEmCondicoes(numeros.achar(corpo.numeroId()).orElse(null));
		}
		catch (ErroEnvio erro) {
			throw recusa(erro);
		}
		var resultado = regra.normalizar(corpo.numeros());
		var saida = new LinkedHashMap<String, Object>();
		saida.put("validos", resultado.validos());
		var invalidos = new java.util.ArrayList<Map<String, Object>>();
		for (var i : resultado.invalidos()) {
			var m = new LinkedHashMap<String, Object>();
			m.put("valor", i.valor());
			m.put("motivo", i.motivo());
			invalidos.add(m);
		}
		saida.put("invalidos", invalidos);
		saida.put("duplicados", resultado.duplicados());
		saida.put("do_bot", resultado.doBot());
		saida.put("duracao_estimada_s", EnvioEmMassa.duracaoEstimadaS(resultado.validos().size(),
				((Number) corpo.intervaloMinS()).intValue(), ((Number) corpo.intervaloMaxS()).intValue()));
		return saida;
	}

	@PostMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = FUNCAO, nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> criar(HttpServletRequest requisicao) {
		var erros = new Erros();
		var corpo = ModelosDoEnvio.lerLoteIn(Pydantic.corpoJson(requisicao, erros), erros);
		erros.lancarSeHouver();
		var sessao = (Sessao) requisicao.getAttribute(Sessao.ATRIBUTO);
		Long usuarioId = sessao == null ? null : sessao.usuarioId();
		String login = usuarioId == null || sessao.login() == null ? Sessao.LOGIN_MASTER : sessao.login();
		EnvioEmMassa.Criado criado;
		try {
			criado = regra.criar(corpo.chave(), corpo.numeroId(), corpo.nome(), corpo.texto(), corpo.numeros(), corpo.intervaloMinS(),
					corpo.intervaloMaxS(), corpo.janelaInicio(), corpo.janelaFim(), corpo.aceite(), usuarioId, login);
		}
		catch (ErroEnvio erro) {
			throw recusa(erro);
		}
		return ResponseEntity.status(criado.novo() ? HttpStatus.CREATED : HttpStatus.OK).contentType(MediaType.APPLICATION_JSON)
			.body(regra.detalhe(criado.id(), 1, -1));
	}

	@GetMapping(ROTA + "/{id}")
	@SoNoAtendimento
	@ExigePermissao(funcao = FUNCAO, nivel = "ver")
	Map<String, Object> ler(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		Long limite = Pydantic.inteiroDaConsulta(requisicao, erros, "limite", 1, 200);
		Long depoisDe = Pydantic.inteiroDaConsulta(requisicao, erros, "depois_de", -1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		var lote = regra.detalhe(id, limite == null ? 50 : limite.intValue(), depoisDe == null ? -1 : depoisDe);
		if (lote == null) {
			throw new ErroHttp(404, "lote_nao_encontrado");
		}
		return lote;
	}

	private Map<String, Object> transicao(String idBruto, LongConsumer acao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		try {
			acao.accept(id);
		}
		catch (ErroEnvio erro) {
			throw recusa(erro);
		}
		return regra.detalhe(id, 1, -1);
	}

	@PostMapping(ROTA + "/{id}/pausar")
	@SoNoAtendimento
	@ExigePermissao(funcao = FUNCAO, nivel = "editar")
	@ComCorpoJson
	Map<String, Object> pausar(@PathVariable("id") String id) {
		return transicao(id, regra::pausar);
	}

	@PostMapping(ROTA + "/{id}/retomar")
	@SoNoAtendimento
	@ExigePermissao(funcao = FUNCAO, nivel = "editar")
	@ComCorpoJson
	Map<String, Object> retomar(@PathVariable("id") String id) {
		return transicao(id, regra::retomar);
	}

	@PostMapping(ROTA + "/{id}/cancelar")
	@SoNoAtendimento
	@ExigePermissao(funcao = FUNCAO, nivel = "editar")
	@ComCorpoJson
	Map<String, Object> cancelar(@PathVariable("id") String id) {
		return transicao(id, regra::cancelar);
	}
}
