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
	private String texto;

	CorpoDoPedido(byte[] bytes, boolean json) {
		this.bytes = bytes;
		this.json = json;
	}

	byte[] bytes() {
		return bytes;
	}

	/**
	 * O corpo decodificado como o {@code json.loads(bytes)} do Python (D7 da spec 04): UTF-8 estrito, com BOM aparado e
	 * surrogate solto aceito (surrogatepass). Bytes que não decodificam são o 400 do FastAPI (routing.py:469-473).
	 */
	String texto() {
		if (texto == null) {
			texto = decodificar(bytes);
		}
		return texto;
	}

	static String decodificar(byte[] b) {
		var saida = new StringBuilder(b.length);
		int i = b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF ? 3 : 0;
		while (i < b.length) {
			int c = b[i] & 0xFF;
			int ponto;
			int tamanho;
			if (c < 0x80) {
				ponto = c;
				tamanho = 1;
			}
			else if (c >= 0xC2 && c <= 0xDF) {
				ponto = c & 0x1F;
				tamanho = 2;
			}
			else if (c >= 0xE0 && c <= 0xEF) {
				ponto = c & 0x0F;
				tamanho = 3;
			}
			else if (c >= 0xF0 && c <= 0xF4) {
				ponto = c & 0x07;
				tamanho = 4;
			}
			else {
				throw corpoIlegivel();
			}
			if (i + tamanho > b.length) {
				throw corpoIlegivel();
			}
			for (int k = 1; k < tamanho; k++) {
				int continuacao = b[i + k] & 0xFF;
				if ((continuacao & 0xC0) != 0x80) {
					throw corpoIlegivel();
				}
				ponto = (ponto << 6) | (continuacao & 0x3F);
			}
			// Sem sequências longas demais, nem acima de U+10FFFF; o surrogate (ED A0..BF) vale, como no surrogatepass
			if ((tamanho == 3 && ponto < 0x800) || (tamanho == 4 && (ponto < 0x10000 || ponto > 0x10FFFF))) {
				throw corpoIlegivel();
			}
			saida.appendCodePoint(ponto);
			i += tamanho;
		}
		return saida.toString();
	}

	private static ErroHttp corpoIlegivel() {
		return new ErroHttp(400, "There was an error parsing the body");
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
