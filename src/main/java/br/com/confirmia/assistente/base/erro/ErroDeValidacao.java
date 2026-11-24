package br.com.confirmia.assistente.base.erro;

import java.util.List;

/** 422 de corpo/caminho no formato do FastAPI: {"detail": [{"type", "loc", "msg", "input", "ctx"?}, ...]}. */
public class ErroDeValidacao extends RuntimeException {

	private final List<ErroDeCampo> erros;

	public ErroDeValidacao(List<ErroDeCampo> erros) {
		super("Erro de validação");
		this.erros = List.copyOf(erros);
	}

	public List<ErroDeCampo> erros() {
		return erros;
	}
}
