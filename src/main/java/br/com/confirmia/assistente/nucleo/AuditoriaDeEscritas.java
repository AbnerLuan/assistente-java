package br.com.confirmia.assistente.nucleo;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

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
	private static final Pattern PARAMETRO_DE_ID = Pattern.compile("id|[a-z_]+_id");
	private static final Pattern VALOR_DE_ID = Pattern.compile("[0-9]{1,18}");

	private final Auditoria auditoria;

	AuditoriaDeEscritas(Auditoria auditoria) {
		this.auditoria = auditoria;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain cadeia)
			throws ServletException, IOException {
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

	private void auditar(HttpServletRequest request, int status) {
		Object sessao = request.getAttribute(Sessao.ATRIBUTO);
		Object modelo = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
		if (!(sessao instanceof Sessao quem) || modelo == null || ROTA_SEM_AUDITORIA.equals(modelo.toString())) {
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
		});
		return json.isEmpty() ? null : json.append('}').toString();
	}
}
