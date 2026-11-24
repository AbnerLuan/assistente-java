package br.com.confirmia.assistente.atendimento.sugestoes;

import java.util.LinkedHashMap;
import java.util.Map;

import br.com.confirmia.assistente.atendimento.indicadores.BaseDosIndicadores;

/**
 * Base dos testes das sugestoes do modo sombra (spec 15): o mesmo seed que gerou os fixtures do oraculo Python (sug-*.json,
 * avaliacao-*.json, custos-*.json). Tres conversas (A: Fulano, A2: Ciclano; B: Beltrana) e seis pedidos: P1 responder com 2 mensagens,
 * P2 transferir, P3 nao_responder (nuvem, numero B), P4 com erro http_5xx, P5 em aberto e P6 real (os dois NAO aparecem).
 */
public abstract class BaseDasSugestoes extends BaseDosIndicadores {

	/** Os ids reais do seed, com os nomes dos marcadores dos fixtures (P1..P6, C1..C3, M1..M3). */
	protected Map<String, Object> semearSugestoes() {
		var ids = new LinkedHashMap<String, Object>();
		long cA = conv(numA, J1, "2026-10-01T08:00:00", "ia", "Fulano");
		long cA2 = conv(numA, J2, "2026-10-01T08:00:00", "ia", "Ciclano");
		long cB = conv(numB, J1, "2026-10-01T08:00:00", "ia", "Beltrana");
		long m1 = msg(cA, "user", "2026-10-16T13:00:00", "quero comprar");
		long m2 = msg(cA, "user", "2026-10-16T13:00:05", "[16/10/2026 13:00] [imagem] a foto");
		long m3 = msg(cB, "user", "2026-10-16T14:00:00", "oi");
		ids.put("C1", cA);
		ids.put("C2", cA2);
		ids.put("C3", cB);
		ids.put("M1", m1);
		ids.put("M2", m2);
		ids.put("M3", m3);
		ids.put("P1", ped(cA, "2026-10-16T13:00:10").sombra().acao("responder").mensagens("[\"Claro!\",\"Qual modelo?\"]").ultima(m2)
				.novasAPartirDe(m1).duracao(1000).http(200).resposta("Oi! Qual modelo?", "2026-10-16T13:05:00").salvar());
		ids.put("P2", ped(cA, "2026-10-16T13:10:00").sombra().acao("transferir").motivo("cancelamento").mensagemCliente("Vou chamar alguém")
				.ultima(m2).duracao(3000).http(200).salvar());
		ids.put("P3", ped(cB, "2026-10-16T14:00:00").sombra().acao("nao_responder").motivo("saudação").ultima(m3).duracao(3000).http(200)
				.provedor("nuvem").salvar());
		ids.put("P4", ped(cA2, "2026-10-16T14:20:00").sombra().acao(null).erro("http_5xx").http(500).duracao(3000).salvar());
		ids.put("P5", ped(cB, "2026-10-16T14:25:00").sombra().acao(null).aberto().salvar());
		ids.put("P6", ped(cA, "2026-10-16T14:26:00").acao("responder").salvar());
		return ids;
	}

	protected static long id(Map<String, Object> ids, String nome) {
		return ((Number) ids.get(nome)).longValue();
	}

	protected static String doJson(String texto) {
		return "\"" + texto.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
	}
}
