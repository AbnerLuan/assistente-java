package br.com.confirmia.assistente.atendimento;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** O pedido v1 montado à mão, como o {@code pedido_v1} do test_spec28_gateway.py (sem passar pelo banco). */
public final class PedidosDaEmpresa {

	public static final String CLI_TEL = "5542999990001";
	public static final String TEL_ATENDENTE = "554291111000";

	private PedidosDaEmpresa() {
	}

	public static String novoId() {
		return UUID.randomUUID().toString();
	}

	public static Map<String, Object> pedidoV1() {
		return pedidoV1(novoId(), TEL_ATENDENTE, "real");
	}

	public static Map<String, Object> pedidoV1(String id, String telefoneAtendente, String modo) {
		var atendente = new LinkedHashMap<String, Object>();
		atendente.put("numero_id", "n-1");
		atendente.put("nome", "João");
		if (telefoneAtendente != null) {
			atendente.put("telefone", telefoneAtendente);
		}
		var p = new LinkedHashMap<String, Object>();
		p.put("versao", 1);
		p.put("pedido_id", id);
		p.put("modo", modo);
		p.put("enviado_em", "2026-10-16T14:30:00-03:00");
		p.put("conversa", new LinkedHashMap<>(Map.of("id", "c-77", "canal", "whatsapp")));
		p.put("atendente", atendente);
		p.put("cliente", new LinkedHashMap<>(Map.of("telefone", CLI_TEL, "nome_whatsapp", "Maria")));
		p.put("contexto", new LinkedHashMap<>(Map.of("dentro_do_horario", true, "fuso", "America/Sao_Paulo")));
		var m = new LinkedHashMap<String, Object>();
		m.put("id", "m-1");
		m.put("autor", "cliente");
		m.put("tipo", "texto");
		m.put("texto", "Oi");
		m.put("enviada_em", "2026-10-16T14:29:00-03:00");
		List<Object> mensagens = new ArrayList<>();
		mensagens.add(m);
		p.put("mensagens", mensagens);
		p.put("novas_a_partir_de", "m-1");
		return p;
	}
}
