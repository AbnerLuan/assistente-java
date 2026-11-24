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
 * Antes do controller (e, como no FastAPI, antes da validação dos parâmetros): token, depois permissão.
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
			lerCorpoAntesDoToken(request, metodo, false);
			return true;
		}
		lerCorpoAntesDoToken(request, metodo, true);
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
		return true;
	}

	/**
	 * Como o FastAPI, o corpo de escrita é lido e, sendo JSON, decodificado antes das dependências: bytes que não são UTF-8
	 * dão o 400 "There was an error parsing the body" e JSON malformado dá o 422 json_invalid, sem passar pelo 401 nem pelo
	 * 403. A auditoria ainda grava esses erros se o token é válido (o `quem_pelo_token` do Python), então a sessão é lida
	 * aqui sem conferir permissão. A validação do modelo fica para o controller, depois do token e da permissão.
	 */
	private void lerCorpoAntesDoToken(HttpServletRequest request, HandlerMethod metodo, boolean comSessao) {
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
		if (!corpo.json()) {
			return;
		}
		var erros = new Erros();
		try {
			Pydantic.corpoJson(corpo.texto(), erros);
		}
		catch (ErroHttp corpoIlegivel) {
			registrarQuemEnviou(request, comSessao);
			throw corpoIlegivel;
		}
		if (!erros.vazio() && erros.tamanho() == 1) {
			registrarQuemEnviou(request, comSessao);
			erros.lancarSeHouver();
		}
	}

	private void registrarQuemEnviou(HttpServletRequest request, boolean comSessao) {
		if (!comSessao) {
			return;
		}
		try {
			request.setAttribute(Sessao.ATRIBUTO, token.sessaoDoCabecalho(request.getHeader("Authorization")));
		}
		catch (ErroHttp semSessao) {
			// sem token válido: o erro sai igual e nada é auditado
		}
		catch (RuntimeException falha) {
			// o Python confere o token só para auditar, depois da resposta, e a falha vira log (rotas.py:200-208):
			// o erro sai igual, sem auditoria, e nunca um 500
			org.slf4j.LoggerFactory.getLogger(SessaoInterceptor.class)
					.warn("Falha ao identificar quem enviou o corpo inválido: {}", falha.getClass().getSimpleName());
		}
	}

	private static boolean temCorpo(HandlerMethod metodo) {
		return metodo.hasMethodAnnotation(ComCorpoJson.class);
	}
}
