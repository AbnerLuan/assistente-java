package br.com.confirmia.assistente.atendimento.assistente;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;

import br.com.confirmia.assistente.atendimento.EsperandoAEquipe;

/** {@code estado_numeros}: cada número com apelido, final do telefone, conexão, última mensagem, modo e alertas. */
final class FerramentaEstadoNumeros implements FerramentaDaAssistente {

	private final Map<String, Object> propriedades = new LinkedHashMap<>();
	private final JdbcClient jdbc;

	FerramentaEstadoNumeros(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public String nome() {
		return "estado_numeros";
	}

	@Override
	public String descricao() {
		return "Cada número: apelido, final do telefone, conexão, última mensagem, modo e alertas.";
	}

	@Override
	public Map<String, Object> propriedades() {
		return propriedades;
	}

	@Override
	public List<String> obrigatorios() {
		return List.of();
	}

	@Override
	public Object executar(Map<String, Object> args) {
		var ultimas = new HashMap<Long, Object>();
		for (var linha : jdbc.sql("SELECT c.numero_id, max(m.criado_em) AS em FROM mensagem m JOIN conversa c ON c.id = m.conversa_id "
				+ "GROUP BY c.numero_id").query().listOfRows()) {
			ultimas.put(((Number) linha.get("numero_id")).longValue(), linha.get("em"));
		}
		var aguardando = new HashMap<Long, Long>();
		for (var linha : jdbc.sql("SELECT c.numero_id, count(*) AS n FROM atendimento_conversa a JOIN conversa c ON c.id = a.conversa_id "
				+ "WHERE " + EsperandoAEquipe.condicao("a", "c") + " GROUP BY c.numero_id").query().listOfRows()) {
			aguardando.put(((Number) linha.get("numero_id")).longValue(), ((Number) linha.get("n")).longValue());
		}
		var linhas = jdbc.sql("SELECT n.id, n.apelido, n.telefone, n.status, n.status_em, n.ativo, "
				+ "coalesce(c.modo, 'desligado') AS modo, coalesce(c.papel, 'atendimento') AS papel, c.horario_json, c.grupo_interno_jid "
				+ "FROM numero n LEFT JOIN atendimento_config c ON c.numero_id = n.id ORDER BY n.id").query().listOfRows();
		var numeros = new ArrayList<Map<String, Object>>();
		for (var n : linhas) {
			long id = ((Number) n.get("id")).longValue();
			Object status = n.get("status");
			boolean ativo = FerramentaDaAssistente.verdadeiro(n.get("ativo"));
			boolean desligado = "desligado".equals(n.get("modo"));
			var alertas = new ArrayList<String>();
			if (!ativo) {
				alertas.add("número inativo");
			}
			if (!"conectado".equals(status)) {
				alertas.add("conexão: " + (status == null ? "None" : status));
			}
			if (!desligado && !FerramentaDaAssistente.verdadeiro(n.get("grupo_interno_jid"))) {
				alertas.add("sem grupo interno configurado");
			}
			Object horario = n.get("horario_json");
			if (!desligado && (horario == null || "".equals(horario) || "{}".equals(horario))) {
				alertas.add("sem horário de atendimento");
			}
			if (aguardando.getOrDefault(id, 0L) != 0) {
				alertas.add(aguardando.get(id) + " conversa(s) aguardando atendente");
			}
			var item = new LinkedHashMap<String, Object>();
			item.put("numero_id", n.get("id"));
			item.put("apelido", n.get("apelido"));
			item.put("telefone_final", ArgumentosDaFerramenta.finalDoTelefone((String) n.get("telefone")));
			item.put("estado_conexao", status);
			item.put("estado_conexao_em", n.get("status_em"));
			item.put("ativo", ativo);
			item.put("ultima_mensagem_em", ultimas.get(id));
			item.put("modo", n.get("modo"));
			item.put("papel", n.get("papel"));
			item.put("alertas", alertas);
			numeros.add(item);
		}
		var saida = new LinkedHashMap<String, Object>();
		saida.put("numeros", numeros);
		return saida;
	}

}
