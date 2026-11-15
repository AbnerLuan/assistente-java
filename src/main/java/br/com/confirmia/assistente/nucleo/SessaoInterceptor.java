package br.com.confirmia.assistente.nucleo;

import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Antes do controller (e, como no FastAPI, antes da validação dos parâmetros): token, depois permissão.
 * Registra a sessão no pedido para a auditoria.
 */
@Component
class SessaoInterceptor implements HandlerInterceptor {

	private final ServicoDeToken token;
	private final Permissoes permissoes;

	SessaoInterceptor(ServicoDeToken token, Permissoes permissoes) {
		this.token = token;
		this.permissoes = permissoes;
	}

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		if (!(handler instanceof HandlerMethod metodo)) {
			return true;
		}
		if (metodo.hasMethodAnnotation(SemSessao.class)) {
			return true;
		}
		Sessao sessao = token.sessaoDoCabecalho(request.getHeader("Authorization"));
		request.setAttribute(Sessao.ATRIBUTO, sessao);
		ExigePermissao exigida = metodo.getMethodAnnotation(ExigePermissao.class);
		if (exigida == null) {
			// A segunda trava do Python: rota de /api fora do catálogo nunca nasce aberta
			throw new ErroHttp(403, "fora_do_catalogo");
		}
		permissoes.conferir(sessao, exigida.funcao(), exigida.nivel());
		return true;
	}
}
