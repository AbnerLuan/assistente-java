package br.com.confirmia.assistente.central;

import static br.com.confirmia.assistente.central.ValidadoresDaCentral.informado;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import tools.jackson.databind.JsonNode;

/** Investimentos (spec 48 do Python, central.py:1464-1691): movimentações, saldo manual, snapshot, simulação e independência. */
final class InvestimentosDaCentral {

	private final GravacaoNaCentral gravacao;
	private final ConsultasDaCentral consultas;
	private final Supplier<TurnoDaCentral> turno;

	InvestimentosDaCentral(GravacaoNaCentral gravacao, ConsultasDaCentral consultas, Supplier<TurnoDaCentral> turno) {
		this.gravacao = gravacao;
		this.consultas = consultas;
		this.turno = turno;
	}

	/** Os campos em comum do lançar e do editar, já validados e canônicos (central.py:1544). */
	private static void grandezasETextos(Map<String, JsonNode> campos, Map<String, Object> corpo) {
		for (String nome : List.of("quantidade", "precoUnitario", "taxas")) {
			if (informado(campos.get(nome))) {
				corpo.put(nome, ValidadoresDaCentral.grandeza(nome, campos.get(nome), false));
			}
		}
		if (informado(campos.get("valor"))) {
			corpo.put("valor", ValidadoresDaCentral.grandeza("valor", campos.get("valor"), true));
		}
		if (informado(campos.get("subtipo"))) {
			corpo.put("subtipo", ValidadoresDaCentral.subtipo(campos.get("subtipo")));
		}
		if (informado(campos.get("obs"))) {
			corpo.put("obs", ValidadoresDaCentral.textoLivre("Obs", campos.get("obs"), ValidadoresDaCentral.LIMITE_OBSERVACAO, true));
		}
	}

	String lancar(Map<String, JsonNode> campos) {
		ValidadoresDaCentral.camposAceitos(campos,
				Set.of("tipo", "ativo", "data", "quantidade", "precoUnitario", "valor", "taxas", "subtipo", "obs"));
		String tipo = ValidadoresDaCentral.tipoDaMovimentacao(campos.get("tipo"), ValidadoresDaCentral.TIPOS_MOVIMENTACAO);
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("tipo", tipo);
		corpo.put("ativo", ValidadoresDaCentral.ativo(campos.get("ativo")));
		corpo.put("data", ValidadoresDaCentral.dataOuHoje(campos.get("data"), turno.get().hoje));
		grandezasETextos(campos, corpo);
		if (tipo.equals("COMPRA") || tipo.equals("VENDA")) {
			int grandezas = (corpo.containsKey("quantidade") ? 1 : 0) + (corpo.containsKey("precoUnitario") ? 1 : 0)
					+ (corpo.containsKey("valor") ? 1 : 0);
			if (grandezas < 2) {
				throw new ErroCentral(tipo + " precisa de pelo menos duas destas três grandezas: quantidade, preço unitário e valor total. "
						+ "Se o usuário disse só o valor, pergunte o preço pago ou a quantidade recebida; só se ele mandar "
						+ "usar a cotação, pegue o preço em central_carteira e confirme com ele antes de gravar. Não estime.");
			}
		}
		else {
			if (corpo.containsKey("quantidade") || corpo.containsKey("precoUnitario")) {
				throw new ErroCentral("Em " + tipo.toLowerCase(java.util.Locale.ROOT)
						+ " mande só o valor em reais: quantidade e preço unitário são de compra e venda.");
			}
			if (!corpo.containsKey("valor")) {
				throw new ErroCentral(tipo + " precisa do valor em reais.");
			}
		}
		if (corpo.containsKey("subtipo") && !tipo.equals("PROVENTO")) {
			throw new ErroCentral("O subtipo só vale em PROVENTO (dividendo, JCP, rendimento...).");
		}
		return ResultadoDeEscrita.de(gravacao.gravar("POST", "/movimentacoes", "/movimentacoes", corpo), "movimentação registrada");
	}

	String consultar(Map<String, JsonNode> args) {
		var params = new LinkedHashMap<String, String>();
		if (informado(args.get("ativo"))) {
			params.put("ativo", ValidadoresDaCentral.textoLivre("Ativo", args.get("ativo"), ValidadoresDaCentral.LIMITE_ATIVO, false));
		}
		if (informado(args.get("desde"))) {
			params.put("desde", ValoresDaCentral.dataIso(args.get("desde")));
		}
		if (informado(args.get("ate"))) {
			params.put("ate", ValoresDaCentral.dataIso(args.get("ate")));
		}
		if (params.containsKey("desde") && params.containsKey("ate") && params.get("desde").compareTo(params.get("ate")) > 0) {
			throw new ErroCentral("Período inválido: desde (" + params.get("desde") + ") é depois de ate (" + params.get("ate") + ").");
		}
		if (informado(args.get("tipo"))) {
			params.put("tipo", ValidadoresDaCentral.tipoDaMovimentacao(args.get("tipo"), ValidadoresDaCentral.TIPOS_DA_CONSULTA));
		}
		if (informado(args.get("limite"))) {
			params.put("limite", String.valueOf(ValoresDaCentral.inteiro("Limite", args.get("limite"), 1,
					ValidadoresDaCentral.LIMITE_MOVIMENTACOES)));
		}
		return consultas.consultaNova("/movimentacoes", params);
	}

	String editar(JsonNode idDoModelo, Map<String, JsonNode> campos) {
		JsonNode tipo = campos.get("tipo");
		if (tipo == null || tipo.isNull()) {
			campos.remove("tipo");
		}
		else {
			throw new ErroCentral("O tipo não muda; para corrigir os outros campos, mande-os sem o tipo (para trocar o tipo, exclua "
					+ "com central_movimentacao_excluir e lance de novo).");
		}
		ValidadoresDaCentral.camposAceitos(campos,
				Set.of("ativo", "data", "quantidade", "precoUnitario", "valor", "taxas", "subtipo", "obs", "limpar"));
		long id = ValidadoresDaCentral.idDoItem(idDoModelo, "da movimentação", "central_movimentacoes");
		var limpar = ValidadoresDaCentral.limpar(campos.get("limpar"), ValidadoresDaCentral.LIMPAR_MOV, campos);
		var corpo = new LinkedHashMap<String, Object>();
		if (informado(campos.get("ativo"))) {
			corpo.put("ativo", ValidadoresDaCentral.ativo(campos.get("ativo")));
		}
		if (informado(campos.get("data"))) {
			corpo.put("data", ValidadoresDaCentral.dataNaoFutura(campos.get("data"), turno.get().hoje));
		}
		grandezasETextos(campos, corpo);
		for (String nome : limpar) {
			corpo.put(nome, null);
		}
		if (corpo.isEmpty()) {
			throw new ErroCentral("Nada a alterar: informe o que muda na movimentação (ativo, data, quantidade, preço, valor, taxas, "
					+ "subtipo, obs) ou o que limpar (obs, taxas).");
		}
		return ResultadoDeEscrita.de(gravacao.gravar("PATCH", "/movimentacoes/" + id, "/movimentacoes/{id}", corpo),
				"movimentação corrigida");
	}

	String excluir(JsonNode idDoModelo) {
		long id = ValidadoresDaCentral.idDoItem(idDoModelo, "da movimentação", "central_movimentacoes");
		return ResultadoDeEscrita.de(gravacao.gravar("DELETE", "/movimentacoes/" + id, "/movimentacoes/{id}", null),
				"movimentação excluída");
	}

	private static String saldo(JsonNode valor) {
		String sinal = ValidadoresDaCentral.sinal(valor);
		if ("zero".equals(sinal)) {
			return "0";
		}
		if ("negativo".equals(sinal)) {
			throw new ErroCentral("Saldo " + PyValor.repr(valor) + " inválido: não pode ser negativo (zero vale: resgate total).");
		}
		return ValidadoresDaCentral.grandeza("valor", valor, true);
	}

	String saldoManual(Map<String, JsonNode> campos) {
		ValidadoresDaCentral.camposAceitos(campos, Set.of("ativo", "valor", "data"));
		String ativo = ValidadoresDaCentral.ativo(campos.get("ativo"));
		if (!informado(campos.get("valor"))) {
			throw new ErroCentral("Informe o saldo do ativo em reais (0 se resgatou tudo).");
		}
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("ativo", ativo);
		corpo.put("valor", saldo(campos.get("valor")));
		corpo.put("data", ValidadoresDaCentral.dataOuHoje(campos.get("data"), turno.get().hoje));
		return ResultadoDeEscrita.de(gravacao.gravar("PUT", "/saldos-manuais", "/saldos-manuais", corpo), "saldo registrado");
	}

	String snapshot(Map<String, JsonNode> campos) {
		ValidadoresDaCentral.camposAceitos(campos, Set.of("data", "atualizarCotacoes"));
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("data", ValidadoresDaCentral.dataOuHoje(campos.get("data"), turno.get().hoje));
		JsonNode atualizar = campos.get("atualizarCotacoes");
		corpo.put("atualizarCotacoes", atualizar != null && !atualizar.isNull()
				? ValidadoresDaCentral.booleano("atualizarCotacoes", atualizar) : Boolean.TRUE);
		return ResultadoDeEscrita.de(gravacao.gravar("POST", "/snapshots", "/snapshots", corpo), "snapshot gravado");
	}

	String simularAporte(JsonNode valor) {
		if (!informado(valor)) {
			throw new ErroCentral("Informe o valor do aporte em reais (ex.: 'onde coloco 3 mil?' vale 3000).");
		}
		var params = new LinkedHashMap<String, String>();
		params.put("valor", ValidadoresDaCentral.valorDaConta(valor, "do aporte"));
		return consultas.consultaNova("/carteira/simular-aporte", params);
	}

	String independencia() {
		return consultas.consultaNova("/independencia", null);
	}
}
