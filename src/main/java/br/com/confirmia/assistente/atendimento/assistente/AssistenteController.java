package br.com.confirmia.assistente.atendimento.assistente;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.seguranca.Permissoes;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * A API da assistente técnica para o painel (rotas_assistente.py, spec 42): só existe no ATENDIMENTO. O {@code detail} dos erros é só o
 * texto fixo: nunca a pergunta, a resposta nem a saída das ferramentas. Cada pessoa vê só os próprios fios. As permissões vão para o
 * laço: a ferramenta só é oferecida e executada com a função de quem pergunta, lida na hora da pergunta.
 */
@RestController
@NoPerfilAtendimento
class AssistenteController {

	private static final String FUNCAO = "atendimento_assistente";
	private static final Set<String> CAMPOS = Set.of("fio_id", "pergunta");

	private final AssistenteTecnica assistente;
	private final Permissoes permissoes;

	AssistenteController(AssistenteTecnica assistente, Permissoes permissoes) {
		this.assistente = assistente;
		this.permissoes = permissoes;
	}

	/** O {@code _quem}: o dono é {@code usuario_id} nulo e login {@code master}. */
	private AssistenteTecnica.Quem quem(HttpServletRequest requisicao) {
		var sessao = (Sessao) requisicao.getAttribute(Sessao.ATRIBUTO);
		if (sessao == null || sessao.usuarioId() == null) {
			return new AssistenteTecnica.Quem(null, Sessao.LOGIN_MASTER, permissoes.doMaster());
		}
		return new AssistenteTecnica.Quem(sessao.usuarioId(), sessao.login(), permissoes.efetivas(sessao.usuarioId()));
	}

	@GetMapping("/api/atendimento/assistente")
	@SoNoAtendimento
	@ExigePermissao(funcao = FUNCAO, nivel = "ver")
	Map<String, Object> situacao() {
		return assistente.situacao();
	}

	@GetMapping("/api/atendimento/assistente/fios")
	@SoNoAtendimento
	@ExigePermissao(funcao = FUNCAO, nivel = "ver")
	List<Map<String, Object>> listarFios(HttpServletRequest requisicao) {
		return assistente.listarFios(quem(requisicao));
	}

	@GetMapping("/api/atendimento/assistente/fios/{fio_id}")
	@SoNoAtendimento
	@ExigePermissao(funcao = FUNCAO, nivel = "ver")
	Map<String, Object> mensagensDoFio(@PathVariable("fio_id") String fioId, HttpServletRequest requisicao) {
		var quem = quem(requisicao);
		if (!assistente.fioEDaPessoa(fioId, quem)) {
			throw new ErroHttp(404, AssistenteTecnica.TEXTO_FIO_INEXISTENTE);
		}
		var saida = new java.util.LinkedHashMap<String, Object>();
		saida.put("fio_id", fioId);
		saida.put("mensagens", assistente.mensagensDoFio(fioId, quem));
		return saida;
	}

	@PostMapping("/api/atendimento/assistente/perguntar")
	@SoNoAtendimento
	@ExigePermissao(funcao = FUNCAO, nivel = "ver")
	@ComCorpoJson
	Map<String, Object> perguntar(HttpServletRequest requisicao) {
		var erros = new Erros();
		var corpo = lerPerguntaIn(Pydantic.corpoJson(requisicao, erros), erros);
		erros.lancarSeHouver();
		try {
			var resposta = assistente.perguntar(quem(requisicao), corpo.fioId(), corpo.pergunta());
			var saida = new java.util.LinkedHashMap<String, Object>();
			saida.put("fio_id", resposta.fioId());
			saida.put("resposta", resposta.resposta());
			saida.put("fontes", resposta.fontes());
			return saida;
		}
		catch (ErroDaAssistente recusa) {
			throw new ErroHttp(recusa.status(), recusa.texto());
		}
	}

	private record PerguntaIn(String fioId, String pergunta) {
	}

	/** O {@code PerguntaIn}: {@code extra="forbid"}, {@code fio_id} de 1 a 64 ou nulo, {@code pergunta} de 1 a 4000 depois do strip. */
	private static PerguntaIn lerPerguntaIn(JsonNode corpo, Erros erros) {
		if (corpo == null) {
			return null;
		}
		JsonNode obj = Pydantic.objeto(erros, Pydantic.loc("body"), corpo);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		String fioId = null;
		JsonNode no = obj.get("fio_id");
		if (no != null && !no.isNull()) {
			fioId = texto(erros, Pydantic.loc("body", "fio_id"), no, false, 1, 64);
		}
		String pergunta = null;
		no = obj.get("pergunta");
		if (no == null) {
			Pydantic.faltando(erros, Pydantic.loc("body", "pergunta"), obj);
		}
		else {
			pergunta = texto(erros, Pydantic.loc("body", "pergunta"), no, true, 1, AssistenteTecnica.MAX_PERGUNTA);
		}
		Pydantic.extraProibido(erros, Pydantic.loc("body"), obj, CAMPOS);
		return erros.tamanho() > antes ? null : new PerguntaIn(fioId, pergunta);
	}

	/** Texto constrangido: surrogate solto é {@code string_unicode}. */
	private static String texto(Erros erros, List<Object> loc, JsonNode no, boolean strip, int minimo, int maximo) {
		if (Pydantic.surrogateSolto(erros, loc, no)) {
			return null;
		}
		return Pydantic.texto(erros, loc, no, strip, minimo, maximo, null);
	}
}
