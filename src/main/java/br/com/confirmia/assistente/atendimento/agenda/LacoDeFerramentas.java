package br.com.confirmia.assistente.atendimento.agenda;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.custos.TabelaDePrecos;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O laço do pedido com a agenda valendo (AG4, DG4.3 e DG4.4): chama o modelo, e a cada resposta com uma única ferramenta da agenda executa e devolve o resultado num bloco
 * {@code tool_result}, até o modelo chamar {@code decidir} (a resposta final, que quem chamou interpreta como hoje). No máximo {@link #MAX_CHAMADAS} chamadas de ferramenta da agenda: a
 * seguinte, texto solto, resposta cortada, duas chamadas na mesma resposta ou nome fora da lista voltam como estão, e {@code IaNaNuvem#interpretar} as recusa como {@code fora_do_contrato}.
 * Cada chamada ao modelo é contada com o custo dela (a linha de {@code uso} é de quem chama).
 */
@Component
@NoPerfilAtendimento
class LacoDeFerramentas {

	static final int MAX_CHAMADAS = 4;
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/** Uma chamada ao modelo (o cliente da nuvem, com o registro de uso por chamada). */
	@FunctionalInterface
	interface Chamada {

		JsonNode chamar(JsonNode corpo) throws Exception;
	}

	private final FerramentasDaAgenda ferramentas;
	private final RegistroDoLaco registro;
	private final TabelaDePrecos precos;

	LacoDeFerramentas(FerramentasDaAgenda ferramentas, RegistroDoLaco registro, TabelaDePrecos precos) {
		this.ferramentas = ferramentas;
		this.registro = registro;
		this.precos = precos;
	}

	/** A resposta final (a que não é uma ferramenta da agenda a executar). Grava o {@code agenda_json} ao fim. */
	@SuppressWarnings("unchecked")
	JsonNode executar(SessaoDaAgenda s, Map<String, Object> base, String modelo, Chamada chamada) throws Exception {
		var mensagens = new ArrayList<Object>((List<Object>) base.get("messages"));
		try {
			while (true) {
				var corpo = new LinkedHashMap<String, Object>(base);
				corpo.put("messages", List.copyOf(mensagens));
				JsonNode resposta = chamada.chamar(JSON.valueToTree(corpo));
				s.contouVolta(custo(modelo, resposta));
				JsonNode uso = umaFerramentaDaAgenda(resposta);
				if (uso == null || s.chamadasDeFerramenta() >= MAX_CHAMADAS) {
					return resposta;
				}
				s.contouChamada();
				var resultado = ferramentas.executar(s, uso.get("name").asString(), uso.get("input"));
				mensagens.add(Map.of("role", "assistant", "content", JSON.convertValue(resposta.get("content"), List.class)));
				var bloco = new LinkedHashMap<String, Object>();
				bloco.put("type", "tool_result");
				bloco.put("tool_use_id", uso.get("id").asString());
				bloco.put("content", JSON.writeValueAsString(resultado.conteudo()));
				if (resultado.erroDeUso()) {
					bloco.put("is_error", true);
				}
				mensagens.add(Map.of("role", "user", "content", List.of(bloco)));
			}
		}
		finally {
			registro.gravar(s);
		}
	}

	private double custo(String modelo, JsonNode resposta) {
		JsonNode usage = resposta.get("usage");
		try {
			return usage == null || !usage.isObject() ? 0 : precos.custoUsd(modelo, usage);
		}
		catch (RuntimeException semPreco) {
			return 0;
		}
	}

	/** A única chamada de ferramenta da agenda da resposta, ou nulo se a resposta é outra coisa (decidir, texto, corte, duas chamadas, nome desconhecido). */
	private static @Nullable JsonNode umaFerramentaDaAgenda(JsonNode resposta) {
		JsonNode parada = resposta.get("stop_reason");
		if (parada != null && parada.isString() && "max_tokens".equals(parada.asString())) {
			return null;
		}
		JsonNode conteudo = resposta.get("content");
		if (conteudo == null || !conteudo.isArray()) {
			return null;
		}
		@Nullable
		JsonNode achado = null;
		int chamadas = 0;
		for (JsonNode bloco : conteudo) {
			JsonNode tipo = bloco.get("type");
			if (tipo != null && tipo.isString() && "tool_use".equals(tipo.asString())) {
				chamadas++;
				achado = bloco;
			}
		}
		if (achado == null || chamadas != 1 || achado.get("name") == null || !achado.get("name").isString() || achado.get("id") == null
				|| !achado.get("id").isString()
				|| !FerramentasDaAgenda.NOMES.contains(achado.get("name").asString()) || achado.get("input") == null || !achado.get("input").isObject()) {
			return null;
		}
		return achado;
	}
}
