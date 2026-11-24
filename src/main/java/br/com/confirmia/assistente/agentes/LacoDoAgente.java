package br.com.confirmia.assistente.agentes;

import java.io.IOException;
import java.util.List;
import java.util.HashSet;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agentes.infra.RepositorioDeAgentes;
import br.com.confirmia.assistente.custos.ContagensDeUso;
import br.com.confirmia.assistente.custos.RegistroDeUso;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.config.SoNoPerfil;
import br.com.confirmia.assistente.ia.ClienteAnthropic;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * O laço do Claude com ferramentas (agentes.py:457-536): chama a Anthropic e executa as ferramentas que ele pedir até vir a
 * resposta final, no máximo 5 chamadas. Os blocos da resposta voltam crus ({@link JsonNode}, sem classe Java) para
 * {@code server_tool_use} e {@code web_search_tool_result} irem idênticos. Cada volta grava uma linha em {@code uso}.
 */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
public class LacoDoAgente {

	private static final Logger log = LoggerFactory.getLogger(LacoDoAgente.class);
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final int MAXIMO_DE_CHAMADAS = 5;
	private static final int MAXIMO_DE_TOKENS = 4000;
	/** {@code effort} dá erro nesses modelos; os atuais (Sonnet 5, Opus, Fable) aceitam. */
	private static final List<String> MODELOS_SEM_EFFORT = List.of("claude-haiku-", "claude-sonnet-4-5");

	private final ClienteAnthropic cliente;
	private final RegistroDeFerramentas ferramentas;
	private final SystemPromptDoAgente prompt;
	private final RegistroDeUso uso;
	private final CentralDoCerebro central;

	LacoDoAgente(ClienteAnthropic cliente, RegistroDeFerramentas ferramentas, SystemPromptDoAgente prompt, RegistroDeUso uso,
			ObjectProvider<CentralDoCerebro> central) {
		this.cliente = cliente;
		this.ferramentas = ferramentas;
		this.prompt = prompt;
		this.uso = uso;
		this.central = central.getIfAvailable();
	}

	/**
	 * Chama o Claude e executa as ferramentas que ele pedir, até vir a resposta final. {@code mensagemId} é a mensagem do
	 * WhatsApp que disparou a resposta: vira a base da chave de idempotência das escritas da Central.
	 */
	String conversar(RepositorioDeAgentes.Agente agente, DadosDaConversa conversa, List<JsonNode> mensagens, String mensagemId)
			throws IOException {
		if (central == null) {
			return conversarSemCentral(agente, conversa, mensagens);
		}
		Object turno = central.iniciarTurno(mensagemId);
		try {
			return conversarSemCentral(agente, conversa, mensagens);
		}
		finally {
			central.encerrarTurno(turno);
		}
	}

	private String conversarSemCentral(RepositorioDeAgentes.Agente agente, DadosDaConversa conversa, List<JsonNode> inicial)
			throws IOException {
		ObjectNode parametros = JSON.createObjectNode();
		parametros.put("model", agente.modelo());
		// Nos modelos que pensam por padrão, o thinking conta no max_tokens
		parametros.put("max_tokens", MAXIMO_DE_TOKENS);
		parametros.set("system", prompt.montar(agente, conversa));
		// Breakpoint automático no fim da conversa: a próxima chamada lê todo o histórico anterior do cache
		parametros.putObject("cache_control").put("type", "ephemeral");
		var oferecidas = ferramentas.ferramentasDaConversa(agente, conversa);
		Set<String> habilitadas = new HashSet<>();
		oferecidas.forEach(f -> {
			String nome = f.path("name").asString();
			if (ferramentas.executores().containsKey(nome)) {
				habilitadas.add(nome);
			}
		});
		if (!oferecidas.isEmpty()) {
			ArrayNode tools = parametros.putArray("tools");
			oferecidas.forEach(tools::add);
		}
		if (MODELOS_SEM_EFFORT.stream().noneMatch(agente.modelo()::startsWith)) {
			// "low": chat curto e sensível a latência; suba para "medium" se as respostas ficarem rasas
			parametros.putObject("output_config").put("effort", "low");
		}

		ArrayNode mensagens = JSON.createArrayNode();
		inicial.forEach(mensagens::add);
		JsonNode resposta = null;
		for (int volta = 0; volta < MAXIMO_DE_CHAMADAS; volta++) {
			ObjectNode pedido = parametros.deepCopy();
			pedido.set("messages", mensagens.deepCopy());
			resposta = cliente.criar(pedido);
			JsonNode usage = resposta.get("usage");
			// Uma linha por volta: tool_use e pause_turn fazem várias chamadas por resposta
			uso.registrar(conversa.id(), conversa.jid(), agente.id(), agente.modelo(), "resposta", usage);
			ContagensDeUso n = ContagensDeUso.de(usage);
			log.info("Claude ({}): entrada={} cache_lido={} cache_gravado={} saída={}", agente.modelo(), n.tokensEntrada(),
					n.tokensCacheLido(), n.tokensCacheGravado(), n.tokensSaida());
			String parou = resposta.path("stop_reason").isString() ? resposta.get("stop_reason").asString() : null;
			JsonNode conteudo = resposta.get("content");
			if ("tool_use".equals(parou)) {
				ArrayNode resultados = JSON.createArrayNode();
				for (JsonNode bloco : conteudo) {
					if (!"tool_use".equals(bloco.path("type").asString(null))) {
						continue;
					}
					resultados.add(executar(bloco, habilitadas, conversa));
				}
				mensagens.add(mensagem("assistant", conteudo));
				mensagens.add(mensagem("user", resultados));
			}
			else if ("pause_turn".equals(parou)) {
				// A busca na web pausou no meio: reenviar faz o Claude continuar de onde parou
				mensagens.add(mensagem("assistant", conteudo));
			}
			else {
				break;
			}
		}
		// Com busca na web, a resposta vem dividida em vários blocos de texto
		var texto = new StringBuilder();
		for (JsonNode bloco : resposta.get("content")) {
			if ("text".equals(bloco.path("type").asString(null)) && bloco.path("text").isString()) {
				texto.append(bloco.get("text").asString());
			}
		}
		String final_ = PythonTexto.strip(texto.toString());
		if (final_.isEmpty()) {
			String parou = resposta.path("stop_reason").isString() ? resposta.get("stop_reason").asString() : "None";
			throw new IllegalStateException("Claude não devolveu texto (stop_reason=" + parou + ")");
		}
		return final_;
	}

	private static ObjectNode mensagem(String papel, JsonNode conteudo) {
		ObjectNode m = JSON.createObjectNode();
		m.put("role", papel);
		m.set("content", conteudo);
		return m;
	}

	/** Um tool_use: só o que foi oferecido ao Claude e tem executor roda; o resto vira tool_result de erro. */
	private ObjectNode executar(JsonNode bloco, Set<String> habilitadas, DadosDaConversa conversa) {
		JsonNode idNo = bloco.get("id");
		String id = idNo != null && idNo.isString() ? idNo.asString() : PythonStr.de(idNo);
		JsonNode nomeNo = bloco.get("name");
		String nome = nomeNo != null && nomeNo.isString() ? nomeNo.asString() : PythonStr.de(nomeNo);
		ObjectNode resultado = JSON.createObjectNode();
		resultado.put("type", "tool_result");
		resultado.put("tool_use_id", id);
		// Só o que foi oferecido ao Claude: um nome alucinado ou injetado no prompt não roda
		if (!habilitadas.contains(nome)) {
			resultado.put("is_error", true);
			resultado.put("content", "Erro: a ferramenta " + nome + " não está habilitada neste agente.");
			return resultado;
		}
		String saida;
		boolean erro;
		try {
			saida = ferramentas.executores().get(nome).executar(conversa, bloco.get("input"));
			erro = false;
		}
		catch (Exception falha) {
			saida = "Erro: " + (falha.getMessage() == null ? "" : falha.getMessage());
			erro = true;
		}
		resultado.put("content", saida);
		resultado.put("is_error", erro);
		return resultado;
	}
}
