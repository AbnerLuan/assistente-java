package br.com.confirmia.assistente.central;

import java.util.Map;
import java.util.Set;

/** O texto que o modelo lê quando a Central recusa (central.py:225-240), na ordem do Python. */
final class TextoDoErro {

	private static final Set<String> ERROS_COM_SUGESTOES = Set.of("categoria_desconhecida", "conta_desconhecida",
			"modalidade_desconhecida", "forma_pagamento_desconhecida", "ativo_desconhecido");

	private TextoDoErro() {
	}

	static String de(Map<String, Object> corpo, int status) {
		Object erro = corpo.get("erro");
		String mensagem = PyValor.texto(corpo.get("mensagem"));
		if (mensagem.isEmpty()) {
			mensagem = "A Central recusou o pedido (HTTP " + status + ").";
		}
		if (erro instanceof String e && ERROS_COM_SUGESTOES.contains(e)) {
			var sugestoes = PyValor.nomes(corpo.get("sugestoes"));
			String lista = sugestoes.isEmpty() ? "nenhuma" : String.join(", ", sugestoes);
			return mensagem + " Sugestões da Central: " + lista + ". Pergunte ao usuário qual usar; não escolha sozinho.";
		}
		if (status == 401 || "token_ausente".equals(erro) || "token_invalido".equals(erro)) {
			return "A Central recusou o token do assistente (confira CENTRAL_TOKEN). Nada foi gravado.";
		}
		if (status == 429 || "limite_excedido".equals(erro)) {
			return mensagem + " Muitas chamadas seguidas à Central: tente de novo daqui a pouco.";
		}
		if ("dados_invalidos".equals(erro) && !PyValor.texto(corpo.get("campo")).isEmpty()) {
			return mensagem + " (campo: " + corpo.get("campo") + ")";
		}
		if ("conta_existente".equals(erro)) {
			return mensagem + " Para mudar o valor de uma conta que já existe, use central_conta_ajustar.";
		}
		if ("lancamento_gerado".equals(erro)) {
			return mensagem + " Lançamento que veio do holerite ou de uma compra não se edita nem se exclui pelo WhatsApp; "
					+ "o de compra se corrige desfazendo a compra.";
		}
		if ("regra_negocio".equals(erro) && !PyValor.texto(corpo.get("codigo")).isEmpty()) {
			return mensagem + " (código: " + corpo.get("codigo") + ")";
		}
		return mensagem;
	}
}
