package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.AgendaDoNumero;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import tools.jackson.databind.JsonNode;

/**
 * O único ponto por onde a IA na nuvem toca a agenda (AG4, DG4.1): {@link #abrir} diz se a agenda vale para o número da conversa (provedor nuvem, perfil atendimento, portão do número) e monta
 * a sessão; {@link #preparar} acrescenta ao pedido o que muda só com a agenda ligada (regras, ferramentas, {@code tool_choice}); {@link #laco} roda as voltas. Sem a agenda, {@code abrir}
 * devolve vazio e quem chama segue o código de sempre, byte a byte.
 */
@Component
@NoPerfilAtendimento
public class AgendaNaIa {

	private static final Logger log = LoggerFactory.getLogger(AgendaNaIa.class);

	private final PortaoDaAgenda portao;
	private final ConsultasDaAgenda consultas;
	private final BlocoDaAgenda bloco;
	private final RegrasDaAgenda regras;
	private final LacoDeFerramentas laco;
	private final JdbcClient jdbc;
	private final Clock relogio;

	AgendaNaIa(PortaoDaAgenda portao, ConsultasDaAgenda consultas, BlocoDaAgenda bloco, RegrasDaAgenda regras, LacoDeFerramentas laco, JdbcClient jdbc,
			Clock relogio) {
		this.portao = portao;
		this.consultas = consultas;
		this.bloco = bloco;
		this.regras = regras;
		this.laco = laco;
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/**
	 * A sessão do pedido, se a agenda vale para o número. Uma falha ao montar (nunca com o portão fechado) cai no caminho sem agenda, com a classe da exceção no log: a IA segue
	 * respondendo como antes.
	 */
	public Optional<SessaoDaAgenda> abrir(long numeroId, long conversaId, String pedidoId, boolean sombra) {
		Optional<AgendaDoNumero> vale = portao.valeParaNumero(numeroId);
		if (vale.isEmpty()) {
			return Optional.empty();
		}
		try {
			AgendaDoNumero agenda = vale.get();
			String jid = jdbc.sql("SELECT jid FROM conversa WHERE id = ?").param(conversaId).query(String.class).single();
			boolean sugere = "sugere".equals(agenda.modoIa()) || faltoso(agenda, conversaId);
			var publicadas = regras.publicadas();
			String texto = bloco.montar(agenda, sugere, conversaId);
			return Optional.of(new SessaoDaAgenda(agenda, conversaId, numeroId, jid, pedidoId, sombra, sugere, chave(pedidoId), texto, publicadas.texto(),
					publicadas.versao()));
		}
		catch (RuntimeException falha) {
			log.error("Agenda na IA: pedido {} segue sem a agenda ({})", pedidoId, falha.getClass().getSimpleName());
			return Optional.empty();
		}
	}

	/** Faltas demais na conversa nos últimos 12 meses (DG4.13): a marcação vira pendente mesmo com a agenda em {@code marca}. */
	private boolean faltoso(AgendaDoNumero agenda, long conversaId) {
		Integer limite = agenda.sugerirAposFaltas();
		if (limite == null) {
			return false;
		}
		var desde = relogio.instant().atZone(ZoneId.of(agenda.fuso())).minusMonths(12).toInstant();
		return consultas.faltasDaConversa(conversaId, desde) >= limite;
	}

	/** A chave de idempotência do pedido (DG4.6): o {@code wa_msg_id} da última mensagem do contato; sem ele, {@code mensagem:<id>}; sem mensagem, {@code pedido:<id>}. */
	private String chave(String pedidoId) {
		record Linha(long id, Long ultima) {
		}
		Linha pedido = jdbc.sql("SELECT id, ultima_msg_cliente_id FROM atendimento_pedido WHERE pedido_id = ?").param(pedidoId)
				.query((rs, i) -> new Linha(rs.getLong("id"), rs.getObject("ultima_msg_cliente_id") == null ? null : rs.getLong("ultima_msg_cliente_id")))
				.optional()
				.orElse(null);
		if (pedido == null) {
			return "pedido:" + pedidoId;
		}
		if (pedido.ultima() == null) {
			return "pedido:" + pedido.id();
		}
		String wa = jdbc.sql("SELECT wa_msg_id FROM mensagem WHERE id = ?").param(pedido.ultima()).query(String.class).optional().orElse(null);
		return wa != null && !wa.isEmpty() ? wa : "mensagem:" + pedido.ultima();
	}

	/** O pedido com a agenda: as regras da agenda logo depois das regras fixas, as ferramentas depois de {@code decidir} e o {@code tool_choice} {@code any} (DG4.3). */
	@SuppressWarnings("unchecked")
	public void preparar(Map<String, Object> parametros, SessaoDaAgenda sessao) {
		var system = new ArrayList<Map<String, Object>>((List<Map<String, Object>>) parametros.get("system"));
		system.add(1, RegrasDaAgenda.bloco(sessao.regras()));
		parametros.put("system", system);
		var tools = new ArrayList<Map<String, Object>>((List<Map<String, Object>>) parametros.get("tools"));
		tools.addAll(FerramentasDaAgenda.definicoes());
		parametros.put("tools", tools);
		var escolha = new LinkedHashMap<String, Object>();
		escolha.put("type", "any");
		escolha.put("disable_parallel_tool_use", true);
		parametros.put("tool_choice", escolha);
	}

	/** Roda as voltas até a resposta final; {@code chamada} faz uma chamada ao modelo (e grava o uso dela). */
	public JsonNode laco(SessaoDaAgenda sessao, Map<String, Object> parametros, String modelo, Chamada chamada) throws Exception {
		return laco.executar(sessao, parametros, modelo, chamada::chamar);
	}

	/** Uma chamada ao modelo. */
	@FunctionalInterface
	public interface Chamada {

		JsonNode chamar(JsonNode corpo) throws Exception;
	}
}
