package br.com.confirmia.assistente.atendimento.assistente;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O histórico em fios (at.py:551-598): o SQL de {@code assistente_tecnica_mensagem}, a única tabela em que a assistente escreve. Cada
 * pessoa vê só os próprios fios: o filtro é sempre pelo {@code fio_id} E pelo {@code usuario_id} ({@code IS NOT DISTINCT FROM}: o dono é nulo).
 */
@Component
@NoPerfilAtendimento
public class HistoricoDaAssistente {

	static final int MAX_FIOS = 50;
	static final int MAX_MENSAGENS_DO_FIO = 200;
	static final int MAX_TITULO = 80;

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final MascaraDaAssistente mascara;

	HistoricoDaAssistente(JdbcClient jdbc, Clock relogio, MascaraDaAssistente mascara) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.mascara = mascara;
	}

	/** O {@code db.agora()}: a hora local do Clock com segundos. */
	String agora() {
		return formatar(LocalDateTime.now(relogio));
	}

	static String formatar(LocalDateTime momento) {
		return momento.truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS);
	}

	void gravar(String fioId, Long usuarioId, String login, String papel, String texto, List<Map<String, Object>> fontes, long entrada, long saida,
			String modelo) {
		String fontesJson = fontes == null ? null : JsonDoPythonLido.dumps(new ArrayList<Object>(fontes), false);
		var params = new ArrayList<Object>();
		params.add(fioId);
		params.add(usuarioId);
		params.add(login);
		params.add(papel);
		params.add(texto);
		params.add(fontesJson);
		params.add(entrada);
		params.add(saida);
		params.add(modelo);
		params.add(agora());
		jdbc.sql("INSERT INTO assistente_tecnica_mensagem (fio_id, usuario_id, login, papel, texto, fontes_json, tokens_entrada, tokens_saida, modelo, "
				+ "criado_em) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)").params(params).update();
	}

	/**
	 * No SQLite isto era um {@code DELETE ... WHERE 0}, que pedia o lock de escrita já no primeiro comando da transação. No PostgreSQL não
	 * há lock de arquivo: com uma instância e o pool de uma conexão só (F1c, D6), duas perguntas nunca têm transação aberta ao mesmo tempo,
	 * e é isso que mantém o limite exato. Fica sem efeito, no mesmo ponto, para a spec do pool maior (que precisa de trava do banco aqui).
	 */
	void pedirLockDeEscrita() {
	}

	boolean fioEDaPessoa(String fioId, Long usuarioId) {
		return !jdbc.sql("SELECT 1 AS v FROM assistente_tecnica_mensagem WHERE fio_id = ? AND usuario_id IS NOT DISTINCT FROM ? LIMIT 1")
				.params(parametros(fioId, usuarioId)).query().listOfRows().isEmpty();
	}

	private static List<Object> parametros(Object... valores) {
		var lista = new ArrayList<Object>();
		Collections.addAll(lista, valores);
		return lista;
	}

	List<Map<String, Object>> listarFios(Long usuarioId) {
		var linhas = jdbc.sql("SELECT fio_id, count(*) AS mensagens, max(criado_em) AS ultima_em, min(id) AS primeira FROM assistente_tecnica_mensagem "
				+ "WHERE usuario_id IS NOT DISTINCT FROM ? GROUP BY fio_id ORDER BY max(id) DESC LIMIT ?").params(parametros(usuarioId, MAX_FIOS)).query()
				.listOfRows();
		var saida = new ArrayList<Map<String, Object>>();
		for (var linha : linhas) {
			String primeira = jdbc.sql("SELECT texto FROM assistente_tecnica_mensagem WHERE id = ?").params(parametros(linha.get("primeira")))
					.query(String.class).single();
			var fio = new LinkedHashMap<String, Object>();
			fio.put("fio_id", linha.get("fio_id"));
			fio.put("titulo", mascara.cortar(primeira, MAX_TITULO));
			fio.put("mensagens", linha.get("mensagens"));
			fio.put("ultima_em", linha.get("ultima_em"));
			saida.add(fio);
		}
		return saida;
	}

	List<Map<String, Object>> mensagensDoFio(String fioId, Long usuarioId) {
		var linhas = jdbc
				.sql("SELECT id, papel, texto, fontes_json, criado_em FROM assistente_tecnica_mensagem WHERE fio_id = ? AND usuario_id IS NOT DISTINCT FROM ? "
						+ "ORDER BY id LIMIT ?")
				.params(parametros(fioId, usuarioId, MAX_MENSAGENS_DO_FIO)).query().listOfRows();
		var saida = new ArrayList<Map<String, Object>>();
		for (var m : linhas) {
			var item = new LinkedHashMap<String, Object>();
			item.put("id", m.get("id"));
			item.put("papel", m.get("papel"));
			item.put("texto", m.get("texto"));
			item.put("criado_em", m.get("criado_em"));
			Object bruto = m.get("fontes_json");
			item.put("fontes", bruto == null || "".equals(bruto) ? new ArrayList<>() : JsonDoPythonLido.ler(bruto.toString()));
			saida.add(item);
		}
		return saida;
	}

	/** As últimas {@code limite} mensagens do fio, em ordem; a conversa com o modelo começa com a pessoa. */
	List<Map<String, Object>> historicoDoFio(String fioId, Long usuarioId, int limite) {
		var linhas = new ArrayList<>(
				jdbc.sql("SELECT papel, texto FROM assistente_tecnica_mensagem WHERE fio_id = ? AND usuario_id IS NOT DISTINCT FROM ? ORDER BY id DESC "
						+ "LIMIT ?").params(parametros(fioId, usuarioId, limite)).query().listOfRows());
		Collections.reverse(linhas);
		var historico = new ArrayList<Map<String, Object>>();
		for (var m : linhas) {
			var item = new LinkedHashMap<String, Object>();
			item.put("role", m.get("papel"));
			item.put("content", m.get("texto"));
			historico.add(item);
		}
		while (!historico.isEmpty() && !"user".equals(historico.get(0).get("role"))) {
			historico.remove(0);
		}
		return historico;
	}

	/** Quantas perguntas a pessoa fez desde {@code desde} (só {@code papel = 'user'}). */
	long perguntasDaPessoaDesde(Long usuarioId, String desde) {
		return jdbc.sql("SELECT count(*) AS n FROM assistente_tecnica_mensagem WHERE papel = 'user' AND usuario_id IS NOT DISTINCT FROM ? AND criado_em >= ?")
				.params(parametros(usuarioId, desde)).query(Long.class).single();
	}

	/** Quantas perguntas a instalação recebeu desde {@code desde}. */
	long perguntasDesde(String desde) {
		return jdbc.sql("SELECT count(*) AS n FROM assistente_tecnica_mensagem WHERE papel = 'user' AND criado_em >= ?").params(parametros(desde))
				.query(Long.class).single();
	}

	/** Apaga as mensagens com mais de {@code dias} dias. Devolve quantas. */
	int expurgar(int dias) {
		String limite = formatar(LocalDateTime.now(relogio).minus(Duration.ofDays(dias)));
		return jdbc.sql("DELETE FROM assistente_tecnica_mensagem WHERE criado_em < ?").params(parametros(limite)).update();
	}

	/** Soma das duas colunas desde o dia 1 do mês do Clock. */
	Map<String, Object> tokensDoMes() {
		String inicio = LocalDateTime.now(relogio).toLocalDate().withDayOfMonth(1).toString();
		var linha = jdbc.sql("SELECT coalesce(sum(tokens_entrada), 0) AS e, coalesce(sum(tokens_saida), 0) AS s FROM assistente_tecnica_mensagem "
				+ "WHERE criado_em >= ?").params(parametros(inicio)).query().listOfRows().get(0);
		long entrada = ((Number) linha.get("e")).longValue();
		long saida = ((Number) linha.get("s")).longValue();
		var saidaMapa = new LinkedHashMap<String, Object>();
		saidaMapa.put("entrada", entrada);
		saidaMapa.put("saida", saida);
		saidaMapa.put("total", entrada + saida);
		return saidaMapa;
	}
}
