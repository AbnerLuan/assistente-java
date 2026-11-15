package br.com.confirmia.assistente.nucleo;

import java.util.Locale;

import jakarta.servlet.http.HttpServletRequest;

/**
 * O corpo de um POST/PUT/PATCH lido uma vez, antes do token, como o FastAPI (routing.py:416-465): só vale como JSON
 * com Content-Type application/json ou application/*+json (strict_content_type); sem Content-Type ou com outro
 * tipo, o corpo segue como bytes e a validação do modelo reclama (model_attributes_type). JSON malformado já é
 * barrado pelo {@link SessaoInterceptor} com o 422 json_invalid, antes de token e permissão.
 */
final class CorpoDoPedido {

	static final String ATRIBUTO = "assistente.corpo";

	/**
	 * Teto de 1 MiB para o corpo das rotas de escrita do painel. Desvio consciente do Python (que não limita): o corpo
	 * é lido e decodificado antes do token, então um anônimo com corpo enorme esgotaria a memória.
	 */
	static final int TETO_DO_CORPO = 1_048_576;

	private final byte[] bytes;
	private final boolean json;

	CorpoDoPedido(byte[] bytes, boolean json) {
		this.bytes = bytes;
		this.json = json;
	}

	byte[] bytes() {
		return bytes;
	}

	/** O corpo é para ser lido como JSON (há bytes e o Content-Type é de JSON). */
	boolean json() {
		return json && bytes.length > 0;
	}

	static boolean contentTypeDeJson(String contentType) {
		if (contentType == null || contentType.isBlank()) {
			return false;
		}
		String tipo = contentType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
		int barra = tipo.indexOf('/');
		if (barra < 0 || !tipo.substring(0, barra).equals("application")) {
			return false;
		}
		String sub = tipo.substring(barra + 1);
		return sub.equals("json") || sub.endsWith("+json");
	}

	static CorpoDoPedido de(HttpServletRequest request) throws java.io.IOException {
		// Content-Length acima do teto: 413 sem ler nada; chunked ou sem Content-Length: leitura limitada
		if (request.getContentLengthLong() > TETO_DO_CORPO) {
			throw new ErroHttp(413, "Corpo grande demais");
		}
		byte[] lido = request.getInputStream().readNBytes(TETO_DO_CORPO + 1);
		if (lido.length > TETO_DO_CORPO) {
			throw new ErroHttp(413, "Corpo grande demais");
		}
		return new CorpoDoPedido(lido, contentTypeDeJson(request.getContentType()));
	}

	static CorpoDoPedido doAtributo(HttpServletRequest request) {
		return request.getAttribute(ATRIBUTO) instanceof CorpoDoPedido c ? c : null;
	}
}
