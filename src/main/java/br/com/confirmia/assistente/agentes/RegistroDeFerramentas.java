package br.com.confirmia.assistente.agentes;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agentes.infra.RepositorioDeAgentes;
import br.com.confirmia.assistente.base.json.JsonLoads;
import br.com.confirmia.assistente.base.config.Perfil;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * O registro de ferramentas por perfil (agentes.py:179-339), na ordem fixa do Python, que é a ordem em que vão ao modelo:
 * {@code web_search}, {@code lembretes} (só no PESSOAL), {@code historico} e {@code central} (só no PESSOAL, pelo encaixe da
 * Central). As oferecidas ao modelo são os nomes válidos de {@code agente.ferramentas_json} (garantia 6) no registro do perfil e
 * no que a conversa permite; só o que foi oferecido e tem executor roda.
 */
@Component
public class RegistroDeFerramentas {

	private static final Logger log = LoggerFactory.getLogger(RegistroDeFerramentas.class);
	private static final JsonMapper JSON = JsonMapper.builder().build();
	/** A busca web_search_20260209 (com filtragem dinâmica) só existe do Opus/Sonnet 4.6 em diante. */
	private static final List<String> MODELOS_BUSCA_BASICA = List.of("claude-haiku-", "claude-sonnet-4-5", "claude-opus-4-5");

	private static final List<JsonNode> FERRAMENTAS_LEMBRETE = lista(
			"""
					[
					 {"name": "criar_lembrete",
					  "description": "Agenda uma mensagem de lembrete nesta conversa do WhatsApp. Use quando pedirem para lembrar de algo. Calcule o horário a partir da data e hora atuais no carimbo da última mensagem. Se não disserem a hora, pergunte antes de criar.",
					  "input_schema": {"type": "object",
					   "properties": {
					    "quando": {"type": "string", "description": "Data e hora locais no formato AAAA-MM-DDTHH:MM, ex.: 2026-09-29T09:00"},
					    "texto": {"type": "string", "description": "O que lembrar, curto e direto"}},
					   "required": ["quando", "texto"]}},
					 {"name": "listar_lembretes",
					  "description": "Lista os lembretes pendentes desta conversa, com id, data e texto.",
					  "input_schema": {"type": "object", "properties": {}}},
					 {"name": "cancelar_lembrete",
					  "description": "Cancela um lembrete pelo id. Se não souber o id, liste antes.",
					  "input_schema": {"type": "object", "properties": {"id": {"type": "integer"}}, "required": ["id"]}}
					]""");

	private static final List<JsonNode> FERRAMENTAS_HISTORICO = lista(
			"""
					[
					 {"name": "buscar_historico",
					  "description": "Busca, por palavras-chave, mensagens antigas desta conversa do WhatsApp que já não estão no contexto (anteriores às mensagens que você está vendo e ao resumo). Use quando perguntarem de algo dito há tempo, ou quando o resumo citar um assunto sem os detalhes. Volta só as mensagens que têm todos os termos, sem diferenciar maiúsculas nem acentos, das mais recentes para as mais antigas.",
					  "input_schema": {"type": "object",
					   "properties": {
					    "termos": {"type": "string", "description": "Palavras-chave separadas por espaço, ex.: 'viagem chile'. Prefira poucas e específicas"},
					    "limite": {"type": "integer", "minimum": 1, "maximum": 10, "description": "Quantas mensagens trazer, de 1 a 10 (padrão 5)"}},
					   "required": ["termos"]}}
					]""");

	private final Map<String, Function<String, List<JsonNode>>> registro = new LinkedHashMap<>();
	private final Map<String, ExecutorDeFerramenta> executores = new LinkedHashMap<>();
	private final CentralDoCerebro central;

	RegistroDeFerramentas(Perfil perfil, FerramentasDeLembrete lembretes, BuscaNoHistorico busca,
			ObjectProvider<CentralDoCerebro> centralDoPerfil) {
		this.central = centralDoPerfil.getIfAvailable();
		registro.put("web_search", RegistroDeFerramentas::buscaNaWeb);
		// No ATENDIMENTO a IA nunca inicia conversa: sem lembretes
		if (!perfil.atendimento()) {
			registro.put("lembretes", modelo -> FERRAMENTAS_LEMBRETE);
			executores.put("criar_lembrete", lembretes::criar);
			executores.put("listar_lembretes", lembretes::listar);
			executores.put("cancelar_lembrete", lembretes::cancelar);
		}
		registro.put("historico", modelo -> FERRAMENTAS_HISTORICO);
		executores.put("buscar_historico", busca::buscar);
		// A Central só existe no PESSOAL: no ATENDIMENTO o bean nem existe (garantia 6)
		if (central != null) {
			registro.put("central", modelo -> central.ferramentas());
			executores.putAll(central.executores());
		}
	}

	private static List<JsonNode> lista(String json) {
		var itens = new ArrayList<JsonNode>();
		JSON.readTree(json).forEach(itens::add);
		return List.copyOf(itens);
	}

	/** Roda nos servidores da Anthropic (US$ 10 por mil buscas). */
	private static List<JsonNode> buscaNaWeb(String modelo) {
		String tipo = MODELOS_BUSCA_BASICA.stream().anyMatch(modelo::startsWith) ? "web_search_20250305" : "web_search_20260209";
		ObjectNode busca = JSON.createObjectNode();
		busca.put("type", tipo);
		busca.put("name", "web_search");
		busca.put("max_uses", 3);
		ObjectNode local = busca.putObject("user_location");
		local.put("type", "approximate");
		local.put("country", "BR");
		local.put("timezone", "America/Sao_Paulo");
		return List.of(busca);
	}

	/** As que rodam aqui: o que o modelo pedir fora desta lista (ou do que foi oferecido) nunca executa. */
	public Map<String, ExecutorDeFerramenta> executores() {
		return executores;
	}

	/** Os nomes válidos de {@code ferramentas_json}, no registro do perfil. */
	public List<String> nomesDasFerramentas(RepositorioDeAgentes.Agente agente) {
		String bruto = agente.ferramentasJson() == null || agente.ferramentasJson().isEmpty() ? "[]" : agente.ferramentasJson();
		JsonNode nomes;
		try {
			nomes = JsonLoads.ler(bruto);
		}
		catch (RuntimeException ilegivel) {
			log.error("ferramentas_json inválido no agente {}", agente.id());
			return List.of();
		}
		if (!nomes.isArray()) {
			return List.of();
		}
		var validos = new ArrayList<String>();
		for (JsonNode n : nomes) {
			if (n.isArray() || n.isObject()) {
				throw new IllegalArgumentException("unhashable type: " + PythonTexto.repr(n.isArray() ? "list" : "dict"));
			}
			if (n.isString() && registro.containsKey(n.asString())) {
				validos.add(n.asString());
			}
		}
		return validos;
	}

	public List<JsonNode> ferramentasDoAgente(RepositorioDeAgentes.Agente agente) {
		Set<String> habilitadas = new HashSet<>(nomesDasFerramentas(agente));
		var saida = new ArrayList<JsonNode>();
		registro.forEach((nome, gerar) -> {
			if (habilitadas.contains(nome)) {
				saida.addAll(gerar.apply(agente.modelo()));
			}
		});
		return saida;
	}

	/** As do agente que esta conversa pode usar: as central_* só onde a Central permite (e a execução repete a regra). */
	public List<JsonNode> ferramentasDaConversa(RepositorioDeAgentes.Agente agente, DadosDaConversa conversa) {
		var ferramentas = ferramentasDoAgente(agente);
		if (central == null || central.conversaPermitida(conversa)) {
			return ferramentas;
		}
		Set<String> nomesDaCentral = new HashSet<>();
		central.ferramentas().forEach(f -> nomesDaCentral.add(f.path("name").asString()));
		return ferramentas.stream().filter(f -> !nomesDaCentral.contains(f.path("name").asString())).toList();
	}
}
