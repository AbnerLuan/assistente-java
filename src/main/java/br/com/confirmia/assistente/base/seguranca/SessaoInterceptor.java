package br.com.confirmia.assistente.base.seguranca;

import java.util.Set;

import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import br.com.confirmia.assistente.base.cliente.ModoDeAcesso;
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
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
	private static final Set<String> ESCRITAS = Set.of("POST", "PUT", "PATCH", "DELETE");
	/**
	 * POST que não escreve nada (o {@code renovar} só devolve outro token): no acesso o controller o recusa com o 401 de hoje, e não com {@code somente_leitura}. Entram aqui
	 * também o encerramento e o "passar a editar" do próprio acesso (spec Suporte, S3): a faixa do modo {@code ver} precisa deles, e só mexem em {@code equipe.acesso}.
	 */
	private static final Set<String> NAO_ESCREVEM = Set.of("POST /api/auth/renovar", "DELETE /api/equipe/acesso-atual", "POST /api/equipe/acesso-atual/editar");
	/** O que a sessão de acesso a um cliente nunca faz, em qualquer modo (spec F4, D11): passar para o outro painel, trocar a senha, abrir outro acesso, encerrar acesso. */
	private static final Set<String> RECUSADAS_NO_ACESSO = Set.of("POST /api/auth/passe", "POST /api/auth/senha", "POST /api/equipe/clientes/{id}/acesso",
			"DELETE /api/equipe/acessos/{id}", "POST /api/equipe/clientes", "POST /api/equipe/clientes/{id}/aceites");

	private final ServicoDeToken token;
	private final Permissoes permissoes;
	private final Perfil perfil;
	private final boolean painelDoClienteAtivo;
	private final boolean cadastroAberto;
	private final boolean googleAtivo;

	SessaoInterceptor(ServicoDeToken token, Permissoes permissoes, Perfil perfil,
			@org.springframework.beans.factory.annotation.Value("${assistente.painel-cliente.ativo:false}") boolean painelDoClienteAtivo,
			@org.springframework.beans.factory.annotation.Value("${assistente.conta.cadastro-aberto:false}") boolean cadastroAberto,
			@org.springframework.beans.factory.annotation.Value("${assistente.conta.google.ativo:false}") boolean googleAtivo) {
		this.token = token;
		this.permissoes = permissoes;
		this.perfil = perfil;
		this.painelDoClienteAtivo = painelDoClienteAtivo;
		this.cadastroAberto = cadastroAberto;
		this.googleAtivo = googleAtivo;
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
		if (metodo.hasMethodAnnotation(SoComCadastroAberto.class) && !cadastroAberto) {
			// Chave geral do cadastro desligada (spec C, D16): a rota pública não existe, nem o corpo é lido
			throw new ErroHttp(404, "Not Found");
		}
		if (metodo.hasMethodAnnotation(SoComGoogleAtivo.class) && !googleAtivo) {
			// Chave do Google desligada (spec C, C4, D16): as três rotas não existem, nem o corpo é lido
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
		recusarNoAcesso(request, sessao.equipe());
		var soComPainel = metodo.getMethodAnnotation(SoComPainelDoCliente.class);
		if (soComPainel != null && soComPainel.foraDaInstalacao() && painelDoClienteAtivo && permissoes.daInstalacao()) {
			throw new ErroHttp(404, "Not Found");
		}
		if (metodo.hasMethodAnnotation(SoComPainelDoCliente.class) && !painelDoClienteAtivo) {
			// Chave desligada: a rota não existe, nem para quem não teria a permissão (spec P, CAP.1)
			throw new ErroHttp(404, "Not Found");
		}
		ExigePermissao exigida = metodo.getMethodAnnotation(ExigePermissao.class);
		if (exigida == null) {
			// A segunda trava do Python: rota de /api fora do catálogo nunca nasce aberta
			throw new ErroHttp(403, "fora_do_catalogo");
		}
		if (request.getAttribute(br.com.confirmia.assistente.base.cliente.FiltroDoCliente.ATRIBUTO_PENDENTE) != null
				&& !CatalogoDePermissoes.LIVRE.equals(exigida.funcao())) {
			// Cliente pendente (spec C, D15): ainda não liberado pela equipe, só as rotas livres (conta, aceites, status)
			throw new ErroHttp(403, "cliente_pendente");
		}
		permissoes.conferir(sessao, request.getMethod(),
				String.valueOf(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)), exigida.funcao(),
				exigida.nivel());
		validarCorpo(request);
		return true;
	}

	/**
	 * A sessão de acesso da equipe a um cliente (F4b, D11): as rotas da equipe, o passe e a troca de senha dão {@code 403 "master"} em qualquer modo, e no modo
	 * {@code ver} toda escrita dá {@code 403 "somente_leitura"} antes do controller (a auditoria do cliente grava a recusa, pelo filtro de sempre).
	 */
	private static void recusarNoAcesso(HttpServletRequest request, @org.jspecify.annotations.Nullable SessaoDaEquipe equipe) {
		if (equipe == null || !equipe.comAcesso()) {
			return;
		}
		String metodo = request.getMethod();
		String modelo = String.valueOf(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
		if (RECUSADAS_NO_ACESSO.contains(metodo + " " + modelo)) {
			throw new ErroHttp(403, CatalogoDePermissoes.MASTER);
		}
		if (equipe.modo() == ModoDeAcesso.VER && ESCRITAS.contains(metodo) && !NAO_ESCREVEM.contains(metodo + " " + modelo)) {
			throw new ErroHttp(403, "somente_leitura");
		}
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
