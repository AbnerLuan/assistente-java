package br.com.confirmia.assistente.base.seguranca;

import java.util.Set;

import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.config.Perfil;
import br.com.confirmia.assistente.base.erro.Pydantic;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Antes do controller (e antes da validação dos parâmetros): token, depois permissão, depois o corpo.
 * Registra a sessão no pedido para a auditoria.
 */
@Component
class SessaoInterceptor implements HandlerInterceptor {

	private static final Set<String> ESCRITAS_COM_CORPO = Set.of("POST", "PUT", "PATCH");

	private final ServicoDeToken token;
	private final Permissoes permissoes;
	private final Perfil perfil;

	SessaoInterceptor(ServicoDeToken token, Permissoes permissoes, Perfil perfil) {
		this.token = token;
		this.permissoes = permissoes;
		this.perfil = perfil;
	}

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		if (!(handler instanceof HandlerMethod metodo)) {
			return true;
		}
		if (metodo.hasMethodAnnotation(SoNoAtendimento.class) && !perfil.atendimento()) {
			// A rota só existe no ATENDIMENTO: o 404 do PESSOAL vem antes da sessão (rotas.py so_no_atendimento)
			throw new ErroHttp(404, "Not Found");
		}
		if (metodo.hasMethodAnnotation(SemSessao.class)) {
			// O login não tem sessão, mas o corpo é lido, decodificado e limitado como nas outras escritas (D7 e D8)
			lerCorpo(request, metodo);
			validarCorpo(request);
			return true;
		}
		// O teto de 1 MiB (413) segue valendo antes do token: é só o limite do que se lê, sem decodificar nada
		lerCorpo(request, metodo);
		Sessao sessao = token.sessaoDoCabecalho(request.getHeader("Authorization"));
		request.setAttribute(Sessao.ATRIBUTO, sessao);
		ExigePermissao exigida = metodo.getMethodAnnotation(ExigePermissao.class);
		if (exigida == null) {
			// A segunda trava do Python: rota de /api fora do catálogo nunca nasce aberta
			throw new ErroHttp(403, "fora_do_catalogo");
		}
		permissoes.conferir(sessao, request.getMethod(),
				String.valueOf(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)), exigida.funcao(),
				exigida.nivel());
		validarCorpo(request);
		return true;
	}

	/** Lê o corpo de escrita (até o teto, senão 413) e o guarda no pedido; as rotas sem corpo JSON não leem nada. */
	private static void lerCorpo(HttpServletRequest request, HandlerMethod metodo) {
		if (!ESCRITAS_COM_CORPO.contains(request.getMethod()) || !temCorpo(metodo)) {
			return;
		}
		CorpoDoPedido corpo;
		try {
			corpo = CorpoDoPedido.de(request);
		}
		catch (java.io.IOException erro) {
			throw new java.io.UncheckedIOException(erro);
		}
		request.setAttribute(CorpoDoPedido.ATRIBUTO, corpo);
	}

	/**
	 * Depois do token e da permissão (FI-1, regra 4), o corpo JSON é decodificado: bytes que não são UTF-8 dão o 400
	 * "There was an error parsing the body" e JSON malformado dá o 422, antes da validação do modelo (que fica para o
	 * controller). Sem token válido ou sem permissão, o pedido nunca chega aqui.
	 */
	private static void validarCorpo(HttpServletRequest request) {
		CorpoDoPedido corpo = CorpoDoPedido.doAtributo(request);
		if (corpo == null || !corpo.json()) {
			return;
		}
		var erros = new Erros();
		Pydantic.corpoJson(corpo.texto(), erros);
		if (erros.tamanho() == 1) {
			erros.lancarSeHouver();
		}
	}

	private static boolean temCorpo(HandlerMethod metodo) {
		return metodo.hasMethodAnnotation(ComCorpoJson.class);
	}
}
