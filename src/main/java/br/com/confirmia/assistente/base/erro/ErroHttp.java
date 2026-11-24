package br.com.confirmia.assistente.base.erro;

import java.util.Map;

/** Erro com o formato do FastAPI: status, {"detail": texto} e, se houver, cabeçalhos. */
public class ErroHttp extends RuntimeException {

	private final int status;
	private final Map<String, String> cabecalhos;

	public ErroHttp(int status, String detalhe) {
		this(status, detalhe, Map.of());
	}

	public ErroHttp(int status, String detalhe, Map<String, String> cabecalhos) {
		super(detalhe);
		this.status = status;
		this.cabecalhos = cabecalhos;
	}

	public int status() {
		return status;
	}

	public Map<String, String> cabecalhos() {
		return cabecalhos;
	}

	public static ErroHttp tokenInvalido() {
		return new ErroHttp(401, "Token inválido ou expirado", Map.of("WWW-Authenticate", "Bearer"));
	}

	public static ErroHttp tokenAusente() {
		return new ErroHttp(401, "Token ausente: faça login em /api/auth/login", Map.of("WWW-Authenticate", "Bearer"));
	}
}
