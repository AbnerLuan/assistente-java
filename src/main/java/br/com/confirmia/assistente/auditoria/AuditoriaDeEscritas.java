package br.com.confirmia.assistente.auditoria;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;
import org.springframework.web.servlet.HandlerMapping;

import br.com.confirmia.assistente.base.equipe.AcessosDaEquipe;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Uma linha em painel_auditoria por escrita (POST/PUT/PATCH/DELETE) autenticada, depois da resposta, com o status
 * real (inclusive 403, 422 e 500), a rota-modelo e nunca o corpo (o middleware Auditoria do Python, main.py:190-216,
 * e rotas.auditar). O `alvo` leva só os ids do caminho. Sem sessão (token ausente ou inválido), nada é gravado. A
 * falha ao gravar vira log e não muda a resposta.
 */
@Component
class AuditoriaDeEscritas extends OncePerRequestFilter {

	private static final Logger log = LoggerFactory.getLogger(AuditoriaDeEscritas.class);
	private static final Set<String> ESCRITAS = Set.of("POST", "PUT", "PATCH", "DELETE");
	/** Spec 41 do Python: renovar a sessão não muda dado nenhum, então não vira linha. */
	private static final String ROTA_SEM_AUDITORIA = "/api/auth/renovar";
	/**
	 * As rotas do acesso da equipe gravam a própria linha, na auditoria do cliente acessado (abertura e encerramento, spec F4, D10): o filtro, que grava no cliente do
	 * pedido (o da instalação), não as repete quando deram certo (201 e 204; a recusa e a falha não deixam linha no cliente acessado e ficam aqui, na instalação do membro) (só para o membro na instalação dele: a recusa de um usuário do painel ou de uma sessão de acesso fica na auditoria do cliente deles como qualquer escrita).
	 */
	private static final Set<String> ROTAS_QUE_SE_AUDITAM = Set.of(AcessosDaEquipe.ROTA_DA_ABERTURA, AcessosDaEquipe.ROTA_DO_ENCERRAMENTO);
	/**
	 * A única leitura que vira linha (spec P, D17.4, exceção à F4 D10): abrir o detalhe de uma conversa numa sessão de acesso da equipe ao cliente, porque há dado de saúde nas conversas de
	 * estética. A lista e as outras consultas continuam sem linha, e o detalhe consultado de novo (a tela o consulta a cada 10 s) não repete a linha dentro de 30 min.
	 */
	private static final String LEITURA_AUDITADA_NO_ACESSO = "/api/atendimento/conversas/{conversa_id}";
	/** Uma linha por (quem acessa, conversa) nesta janela: a tela consulta o detalhe a cada 10 s. */
	private static final java.time.Duration JANELA_DA_LEITURA = java.time.Duration.ofMinutes(30);
	private static final Pattern PARAMETRO_DE_ID = Pattern.compile("id|[a-z_]+_id");
	private static final Pattern VALOR_DE_ID = Pattern.compile("[0-9]{1,18}");
	/** Spec U5, U27: a função extra do caminho das rotas de acesso da equipe ({@code .../acessos/{funcao}}): texto curto do catálogo, nunca dado do cliente. */
	private static final Pattern VALOR_DE_FUNCAO = Pattern.compile("[a-z][a-z0-9_]{0,39}");

	private final Auditoria auditoria;

	AuditoriaDeEscritas(Auditoria auditoria) {
		this.auditoria = auditoria;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain cadeia)
			throws ServletException, IOException {
		if ("GET".equals(request.getMethod()) && podeSerODetalhe(request.getRequestURI())) {
			// A decisão de gravar é do padrão que o Spring resolveu (auditarLeituraNoAcesso), não da forma crua da URI; aqui só se retém o corpo, de forma larga o bastante
			// para cobrir barra dupla, ';x=1', '/./' e encoding. O corpo fica retido até a linha de auditoria ser gravada: se a gravação falhar, o conteúdo não sai (spec P, D17.4)
			var retida = new ContentCachingResponseWrapper(response);
			cadeia.doFilter(request, retida);
			if (retida.getStatus() / 100 == 2 && !auditarLeituraNoAcesso(request, retida.getStatus())) {
				retida.resetBuffer();
				retida.setStatus(500);
				retida.setContentType("application/json");
				retida.getOutputStream().write("{\"detail\":\"Internal Server Error\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
			}
			retida.copyBodyToResponse();
			return;
		}
		if ("GET".equals(request.getMethod())) {
			cadeia.doFilter(request, response);
			return;
		}
		if (!ESCRITAS.contains(request.getMethod())) {
			cadeia.doFilter(request, response);
			return;
		}
		int status = 500;
		try {
			cadeia.doFilter(request, response);
			status = response.getStatus();
		}
		finally {
			// Exceção não tratada vira 500 no contêiner, por fora deste filtro
			auditar(request, status);
		}
	}

	/** Pode chegar ao handler do detalhe (só decide reter o corpo): fala em conversas, ou tem encoding (que pode esconder o nome). */
	private static boolean podeSerODetalhe(String uri) {
		return uri != null && (uri.indexOf('%') >= 0 || uri.toLowerCase(java.util.Locale.ROOT).contains("conversas"));
	}

	/** Grava a linha do detalhe no acesso da equipe; {@code false} só quando devia gravar e falhou (fail-closed, como a auditoria da abertura do acesso, CAF4.20). */
	private boolean auditarLeituraNoAcesso(HttpServletRequest request, int status) {
		Object sessao = request.getAttribute(Sessao.ATRIBUTO);
		Object modelo = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
		if (!(sessao instanceof Sessao quem) || quem.equipe() == null || !quem.equipe().comAcesso() || modelo == null
				|| !LEITURA_AUDITADA_NO_ACESSO.equals(modelo.toString())) {
			return true;
		}
		try {
			auditoria.registrarLeituraDoAcesso(quem, request.getMethod(), modelo.toString(), alvo(request), status, JANELA_DA_LEITURA);
			return true;
		}
		catch (Exception erro) {
			log.error("Falha ao gravar a auditoria de {} {}", request.getMethod(), modelo, erro);
			return false;
		}
	}

	private void auditar(HttpServletRequest request, int status) {
		Object sessao = request.getAttribute(Sessao.ATRIBUTO);
		Object modelo = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
		if (!(sessao instanceof Sessao quem) || modelo == null || ROTA_SEM_AUDITORIA.equals(modelo.toString())
				|| (ROTAS_QUE_SE_AUDITAM.contains(modelo.toString()) && quem.equipe() != null && !quem.equipe().comAcesso()
						&& (status == 201 || status == 204))) {
			return;
		}
		try {
			auditoria.registrar(quem, request.getMethod(), modelo.toString(), alvo(request), status);
		}
		catch (Exception erro) {
			log.error("Falha ao gravar a auditoria de {} {}", request.getMethod(), modelo, erro);
		}
	}

	/** O json.dumps do Python: {"id": 5}; só parâmetro de id com 1 a 18 dígitos. Sem nenhum, null. */
	@SuppressWarnings("unchecked")
	private static String alvo(HttpServletRequest request) {
		var variaveis = (Map<String, String>) request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
		if (variaveis == null) {
			return null;
		}
		var json = new StringBuilder();
		variaveis.forEach((nome, valor) -> {
			if (PARAMETRO_DE_ID.matcher(nome).matches() && valor != null && VALOR_DE_ID.matcher(valor).matches()) {
				json.append(json.isEmpty() ? "{" : ", ").append('"').append(nome).append("\": ")
						.append(Long.parseLong(valor));
			}
			else if (nome.equals("funcao") && valor != null && VALOR_DE_FUNCAO.matcher(valor).matches()) {
				json.append(json.isEmpty() ? "{" : ", ").append("\"funcao\": \"").append(valor).append('"');
			}
		});
		return json.isEmpty() ? null : json.append('}').toString();
	}
}
