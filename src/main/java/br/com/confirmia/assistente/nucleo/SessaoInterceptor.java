package br.com.confirmia.assistente.nucleo;

import java.util.Set;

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

	private static final Set<String> ESCRITAS_COM_CORPO = Set.of("POST", "PUT", "PATCH");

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
		lerCorpoAntesDoToken(request, metodo);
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

	/**
	 * Como o FastAPI, o corpo de escrita é lido e, sendo JSON, decodificado antes das dependências: JSON malformado
	 * dá o 422 json_invalid sem passar pelo 401 nem pelo 403. A auditoria ainda grava o 422 se o token é válido
	 * (o `quem_pelo_token` do Python), então a sessão é lida aqui sem conferir permissão. A validação do modelo
	 * fica para o controller, depois do token e da permissão.
	 */
	private void lerCorpoAntesDoToken(HttpServletRequest request, HandlerMethod metodo) {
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
		if (corpo.json()) {
			var erros = new Erros();
			Pydantic.corpoJson(corpo.bytes(), erros);
			if (!erros.vazio() && erros.tamanho() == 1) {
				try {
					request.setAttribute(Sessao.ATRIBUTO, token.sessaoDoCabecalho(request.getHeader("Authorization")));
				}
				catch (ErroHttp semSessao) {
					// sem token válido: o 422 sai igual e nada é auditado
				}
				catch (RuntimeException falha) {
					// o Python confere o token só para auditar, depois da resposta, e a falha vira log (rotas.py:200-208):
					// o 422 sai igual, sem auditoria, e nunca um 500
					org.slf4j.LoggerFactory.getLogger(SessaoInterceptor.class)
						.warn("Falha ao identificar quem enviou o corpo inválido: {}", falha.getClass().getSimpleName());
				}
				erros.lancarSeHouver();
			}
		}
	}

	private static boolean temCorpo(HandlerMethod metodo) {
		return metodo.hasMethodAnnotation(ComCorpoJson.class);
	}
}
