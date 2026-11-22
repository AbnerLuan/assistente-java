package br.com.confirmia.assistente.atendimento;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * O pedido do contrato v2 a partir do pedido v1 já montado pela 12b (gateway.py:431-465), sem nova leitura do banco. Sem {@code jid};
 * sem {@code numeroColaborador} quando o número não tem telefone gravado. Não altera a entrada.
 */
public final class EnvelopeDoGateway {

	public static final int VERSAO_CONTRATO = 2;
	public static final String ACAO_PEDIDO = "RECEBER_MENSAGEM_WHATSAPP";

	private EnvelopeDoGateway() {
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> mapa(Object valor) {
		return valor instanceof Map<?, ?> m && !m.isEmpty() ? (Map<String, Object>) m : Map.of();
	}

	/** A verdade do Python: nem None, nem "", nem 0, nem False, nem coleção vazia. */
	private static boolean verdadeiro(Object valor) {
		if (valor == null) {
			return false;
		}
		if (valor instanceof String s) {
			return !s.isEmpty();
		}
		if (valor instanceof Boolean b) {
			return b;
		}
		if (valor instanceof Number n) {
			return n.doubleValue() != 0;
		}
		if (valor instanceof java.util.Collection<?> c) {
			return !c.isEmpty();
		}
		if (valor instanceof Map<?, ?> m) {
			return !m.isEmpty();
		}
		return true;
	}

	@SuppressWarnings("unchecked")
	public static Map<String, Object> montar(Map<String, Object> pedido) {
		Map<String, Object> atendente = mapa(pedido.get("atendente"));
		Map<String, Object> cliente = mapa(pedido.get("cliente"));
		Map<String, Object> contexto = mapa(pedido.get("contexto"));
		var historico = new ArrayList<Map<String, Object>>();
		for (Object bruto : (List<Object>) pedido.get("mensagens")) {
			var m = (Map<String, Object>) bruto;
			var item = new LinkedHashMap<String, Object>();
			item.put("id", m.get("id"));
			item.put("autor", m.get("autor"));
			item.put("tipo", m.get("tipo"));
			item.put("texto", m.get("texto"));
			item.put("enviadaEm", m.get("enviada_em"));
			historico.add(item);
		}
		Object novas = pedido.get("novas_a_partir_de");
		int inicio = historico.size();
		for (int i = 0; i < historico.size(); i++) {
			if (java.util.Objects.equals(historico.get(i).get("id"), novas)) {
				inicio = i;
				break;
			}
		}
		var envelope = new LinkedHashMap<String, Object>();
		envelope.put("versao", VERSAO_CONTRATO);
		envelope.put("acao", ACAO_PEDIDO);
		envelope.put("idPedido", pedido.get("pedido_id"));
		envelope.put("modo", pedido.get("modo"));
		envelope.put("enviadoEm", pedido.get("enviado_em"));
		envelope.put("conversaId", mapa(pedido.get("conversa")).get("id"));
		if (verdadeiro(atendente.get("telefone"))) {
			envelope.put("numeroColaborador", MontagemDoPedido.telefoneParaEmpresa(atendente.get("telefone")));
		}
		if (verdadeiro(atendente.get("nome"))) {
			envelope.put("nomeColaborador", atendente.get("nome"));
		}
		envelope.put("numeroRemetente", MontagemDoPedido.telefoneParaEmpresa(cliente.get("telefone")));
		if (verdadeiro(cliente.get("nome_whatsapp"))) {
			envelope.put("nome", cliente.get("nome_whatsapp"));
		}
		var mensagem = new StringBuilder();
		boolean primeira = true;
		for (Map<String, Object> m : historico.subList(inicio, historico.size())) {
			if ("cliente".equals(m.get("autor")) && verdadeiro(m.get("texto"))) {
				if (!primeira) {
					mensagem.append('\n');
				}
				mensagem.append(m.get("texto"));
				primeira = false;
			}
		}
		envelope.put("mensagem", mensagem.toString());
		envelope.put("dentroDoHorario", contexto.get("dentro_do_horario"));
		envelope.put("fuso", contexto.get("fuso"));
		envelope.put("historico", historico);
		envelope.put("novasAPartirDe", novas);
		return envelope;
	}
}
