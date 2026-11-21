package br.com.confirmia.assistente.central;

import static br.com.confirmia.assistente.central.ValidadoresDaCentral.informado;

import java.math.BigInteger;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import tools.jackson.databind.JsonNode;

/** Gastos fixos (spec 46 do Python, central.py:1135-1236): ajustar e encerrar (a consulta é uma da RN-97). O criar fica com as edições (spec 47). */
final class ContasDaCentral {

	private static final DateTimeFormatter ANO_MES = DateTimeFormatter.ofPattern("uuuu-MM");

	private final GravacaoNaCentral gravacao;
	private final Supplier<TurnoDaCentral> turno;

	ContasDaCentral(GravacaoNaCentral gravacao, Supplier<TurnoDaCentral> turno) {
		this.gravacao = gravacao;
		this.turno = turno;
	}

	static String mesDe(TurnoDaCentral turno) {
		return ANO_MES.format(turno.hoje);
	}

	String ajustar(Map<String, JsonNode> campos) {
		ValidadoresDaCentral.camposAceitos(campos, Set.of("conta", "valor", "diaVencimento", "aPartirDe", "escopo"));
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("conta", ValidadoresDaCentral.conta(campos.get("conta")));
		if (informado(campos.get("valor"))) {
			corpo.put("valor", ValidadoresDaCentral.valorDaConta(campos.get("valor"), "da conta"));
		}
		if (informado(campos.get("diaVencimento"))) {
			corpo.put("diaVencimento", BigInteger.valueOf(ValoresDaCentral.inteiro("Dia de vencimento", campos.get("diaVencimento"), 1, 31)));
		}
		if (!corpo.containsKey("valor") && !corpo.containsKey("diaVencimento")) {
			throw new ErroCentral("Nada a ajustar: informe o novo valor e/ou o novo dia de vencimento da conta.");
		}
		// Sempre os dois, com os padrões da Central: pedidos equivalentes têm o mesmo corpo, a mesma assinatura e a mesma chave
		corpo.put("aPartirDe", informado(campos.get("aPartirDe")) ? ValoresDaCentral.competencia(campos.get("aPartirDe"))
				: mesDe(turno.get()));
		corpo.put("escopo", informado(campos.get("escopo")) ? ValidadoresDaCentral.escopo(campos.get("escopo")) : "DAQUI_EM_DIANTE");
		if ("MES".equals(corpo.get("escopo")) && corpo.containsKey("diaVencimento")) {
			throw new ErroCentral(
					"O dia de vencimento não muda só em um mês: use DAQUI_EM_DIANTE (omita o escopo) para mudar o dia.");
		}
		return ResultadoDeEscrita.de(gravacao.gravar("POST", "/contas-orcamento/ajustar", "/contas-orcamento/ajustar", corpo),
				"conta fixa atualizada");
	}

	String encerrar(Map<String, JsonNode> campos) {
		ValidadoresDaCentral.camposAceitos(campos, Set.of("conta", "aPartirDe"));
		if (!informado(campos.get("aPartirDe"))) {
			throw new ErroCentral("Informe aPartirDe (AAAA-MM): o primeiro mês sem a conta. Sem o mês dito, use o mês seguinte ao do "
					+ "carimbo da última mensagem.");
		}
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("conta", ValidadoresDaCentral.conta(campos.get("conta")));
		corpo.put("aPartirDe", ValoresDaCentral.competencia(campos.get("aPartirDe")));
		return ResultadoDeEscrita.de(gravacao.gravar("POST", "/contas-orcamento/encerrar", "/contas-orcamento/encerrar", corpo),
				"conta fixa atualizada");
	}
}
