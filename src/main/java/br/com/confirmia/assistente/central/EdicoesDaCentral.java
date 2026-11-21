package br.com.confirmia.assistente.central;

import static br.com.confirmia.assistente.central.ValidadoresDaCentral.informado;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import tools.jackson.databind.JsonNode;

/** Edições do dia a dia (spec 47 do Python, central.py:1239-1461): lançamento, pendência, conta nova e compra. */
final class EdicoesDaCentral {

	private final GravacaoNaCentral gravacao;
	private final PendenciasDaCentral pendencias;
	private final Supplier<TurnoDaCentral> turno;

	EdicoesDaCentral(GravacaoNaCentral gravacao, PendenciasDaCentral pendencias, Supplier<TurnoDaCentral> turno) {
		this.gravacao = gravacao;
		this.pendencias = pendencias;
		this.turno = turno;
	}

	private static void limpando(Map<String, Object> corpo, List<String> nomes) {
		for (String nome : nomes) {
			corpo.put(nome, null);
		}
	}

	String editarLancamento(JsonNode idDoModelo, Map<String, JsonNode> campos) {
		ValidadoresDaCentral.camposAceitos(campos, Set.of("valor", "data", "competencia", "categoria", "conta", "descricao", "obs",
				"formaPagamento", "limpar"));
		long id = ValidadoresDaCentral.idDoItem(idDoModelo, "do lançamento", "central_lancamentos");
		var limpar = ValidadoresDaCentral.limpar(campos.get("limpar"), ValidadoresDaCentral.LIMPAR_LANC, campos);
		if (informado(campos.get("categoria")) && informado(campos.get("conta"))) {
			throw new ErroCentral("Mande categoria ou conta, não as duas: a conta já define a categoria.");
		}
		var corpo = new LinkedHashMap<String, Object>();
		if (informado(campos.get("valor"))) {
			corpo.put("valor", ValidadoresDaCentral.valorDaConta(campos.get("valor"), "do lançamento"));
		}
		if (informado(campos.get("data"))) {
			corpo.put("data", ValoresDaCentral.dataIso(campos.get("data")));
		}
		if (informado(campos.get("competencia"))) {
			corpo.put("competencia", ValoresDaCentral.competencia(campos.get("competencia")));
		}
		if (informado(campos.get("categoria"))) {
			corpo.put("categoria", ValidadoresDaCentral.textoLivre("Categoria", campos.get("categoria"),
					ValidadoresDaCentral.LIMITE_TEXTO_CURTO, false));
		}
		if (informado(campos.get("conta"))) {
			corpo.put("conta", ValidadoresDaCentral.conta(campos.get("conta")));
		}
		if (informado(campos.get("descricao"))) {
			corpo.put("descricao", ValidadoresDaCentral.textoLivre("Descrição", campos.get("descricao"),
					ValidadoresDaCentral.LIMITE_DESCRICAO, false));
		}
		if (informado(campos.get("obs"))) {
			corpo.put("obs", ValidadoresDaCentral.textoLivre("Obs", campos.get("obs"), ValidadoresDaCentral.LIMITE_OBSERVACAO, true));
		}
		if (informado(campos.get("formaPagamento"))) {
			corpo.put("formaPagamento", ValidadoresDaCentral.textoLivre("Forma de pagamento", campos.get("formaPagamento"),
					ValidadoresDaCentral.LIMITE_TEXTO_CURTO, false));
		}
		limpando(corpo, limpar);
		if (corpo.isEmpty()) {
			throw new ErroCentral("Nada a alterar: informe o que muda no lançamento (valor, data, competência, categoria ou conta, "
					+ "descrição, obs, forma de pagamento) ou o que limpar (obs, formaPagamento).");
		}
		return ResultadoDeEscrita.de(gravacao.gravar("PATCH", "/lancamentos/" + id, "/lancamentos/{id}", corpo), "lançamento corrigido");
	}

	String excluirLancamento(JsonNode idDoModelo) {
		long id = ValidadoresDaCentral.idDoItem(idDoModelo, "do lançamento", "central_lancamentos");
		return ResultadoDeEscrita.de(gravacao.gravar("DELETE", "/lancamentos/" + id, "/lancamentos/{id}", null), "lançamento excluído");
	}

	String editarPendencia(JsonNode idDoModelo, Map<String, JsonNode> campos) {
		ValidadoresDaCentral.camposAceitos(campos, Set.of("titulo", "observacao", "prazo", "prioridade", "lembrarEm", "limpar"));
		long id = PendenciasDaCentral.idDaPendencia(idDoModelo);
		var limpar = ValidadoresDaCentral.limpar(campos.get("limpar"), ValidadoresDaCentral.LIMPAR_PEND, campos);
		var corpo = new LinkedHashMap<String, Object>();
		if (informado(campos.get("titulo"))) {
			corpo.put("titulo", PendenciasDaCentral.titulo(campos.get("titulo")));
		}
		if (informado(campos.get("observacao"))) {
			ValidadoresDaCentral.textoLivre("Observação", campos.get("observacao"), ValidadoresDaCentral.LIMITE_OBSERVACAO, true);
			corpo.put("observacao", PendenciasDaCentral.observacao(campos.get("observacao")));
		}
		if (informado(campos.get("prazo"))) {
			corpo.put("prazo", ValoresDaCentral.dataIso(campos.get("prazo")));
		}
		if (informado(campos.get("prioridade"))) {
			corpo.put("prioridade", PendenciasDaCentral.prioridade(campos.get("prioridade")));
		}
		if (informado(campos.get("lembrarEm"))) {
			corpo.put("lembrarEm", pendencias.lembrarEm(campos.get("lembrarEm")));
		}
		limpando(corpo, limpar);
		if (corpo.isEmpty()) {
			throw new ErroCentral("Nada a alterar: informe o que muda na pendência (título, observação, prazo, prioridade, lembrete) "
					+ "ou o que limpar (observacao, prazo, lembrarEm).");
		}
		return ResultadoDeEscrita.de(gravacao.gravar("PATCH", "/pendencias/" + id, "/pendencias/{id}", corpo), "pendência editada");
	}

	String criarConta(Map<String, JsonNode> campos) {
		ValidadoresDaCentral.camposAceitos(campos, Set.of("nome", "valor", "categoria", "diaVencimento", "aPartirDe", "ateMes", "recorrente"));
		if (!informado(campos.get("nome"))) {
			throw new ErroCentral("Informe o nome da conta fixa nova (ex.: 'Internet').");
		}
		String nome = ValidadoresDaCentral.textoLivre("Nome da conta", campos.get("nome"), ValidadoresDaCentral.LIMITE_NOME_CONTA, false);
		if (!informado(campos.get("valor"))) {
			throw new ErroCentral("Informe o valor mensal da conta fixa nova.");
		}
		if (!informado(campos.get("categoria"))) {
			throw new ErroCentral("Informe a categoria da conta fixa nova (se não souber o nome, consulte central_catalogo).");
		}
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("nome", nome);
		corpo.put("valor", ValidadoresDaCentral.valorDaConta(campos.get("valor"), "da conta"));
		corpo.put("categoria", ValidadoresDaCentral.textoLivre("Categoria", campos.get("categoria"),
				ValidadoresDaCentral.LIMITE_CATEGORIA_CONTA, false));
		if (informado(campos.get("diaVencimento"))) {
			corpo.put("diaVencimento", BigInteger.valueOf(ValoresDaCentral.inteiro("Dia de vencimento", campos.get("diaVencimento"), 1, 31)));
		}
		corpo.put("aPartirDe", informado(campos.get("aPartirDe")) ? ValoresDaCentral.competencia(campos.get("aPartirDe"))
				: ContasDaCentral.mesDe(turno.get()));
		JsonNode recorrente = campos.get("recorrente");
		corpo.put("recorrente", recorrente != null && !recorrente.isNull() ? ValidadoresDaCentral.booleano("Recorrente", recorrente) : Boolean.TRUE);
		if (informado(campos.get("ateMes"))) {
			String ate = ValoresDaCentral.competencia(campos.get("ateMes"));
			corpo.put("ateMes", ate);
			if (ate.compareTo((String) corpo.get("aPartirDe")) < 0) {
				throw new ErroCentral("ateMes não pode ser antes de aPartirDe: o último mês da conta vem depois do primeiro.");
			}
		}
		return ResultadoDeEscrita.de(gravacao.gravar("POST", "/contas-orcamento", "/contas-orcamento", corpo), "conta fixa criada");
	}

	String comprar(JsonNode idDoModelo, Map<String, JsonNode> campos) {
		ValidadoresDaCentral.camposAceitos(campos, Set.of("valorPago", "dataCompra", "loja", "obs", "geraLancamento"));
		long id = ValidadoresDaCentral.idDoItem(idDoModelo, "do item de compra", "central_compras");
		if (!informado(campos.get("valorPago"))) {
			throw new ErroCentral("Informe o valor pago na compra.");
		}
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("valorPago", ValidadoresDaCentral.valorDaConta(campos.get("valorPago"), "pago"));
		// Sempre preenchida com o padrão da Central (hoje): a retentativa depois de um timeout usa a mesma chave
		corpo.put("dataCompra", informado(campos.get("dataCompra")) ? ValoresDaCentral.dataIso(campos.get("dataCompra"))
				: turno.get().hoje.toString());
		if (informado(campos.get("loja"))) {
			corpo.put("loja", ValidadoresDaCentral.textoLivre("Loja", campos.get("loja"), ValidadoresDaCentral.LIMITE_LOJA, false));
		}
		if (informado(campos.get("obs"))) {
			corpo.put("obs", ValidadoresDaCentral.textoLivre("Obs", campos.get("obs"), ValidadoresDaCentral.LIMITE_OBSERVACAO, true));
		}
		JsonNode gera = campos.get("geraLancamento");
		if (gera != null && !gera.isNull()) {
			corpo.put("geraLancamento", ValidadoresDaCentral.booleano("geraLancamento", gera));
		}
		return ResultadoDeEscrita.de(gravacao.gravar("POST", "/compras/" + id + "/comprar", "/compras/{id}/comprar", corpo),
				"item comprado");
	}
}
