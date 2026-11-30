package br.com.confirmia.assistente.atendimento.indicadores;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.Agendador;
import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores.Periodo;
import br.com.confirmia.assistente.nucleo.ArredondamentoDoPython;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * A saúde do sistema, os números e a taxa do modo sombra (indicadores.py:228-242, :515-566 e :592-596). Toda leitura junta
 * {@code conversa} e filtra por {@code numero_id} quando há filtro (garantia 3).
 */
@Component
@NoPerfilAtendimento
public class SaudeESombra {

	/** Um pedido real do período, com o momento do início já lido ({@code _momento}). */
	record Pedido(long id, long conversaId, long numeroId, String acao, String erro, Long duracaoMs, String descartada,
			Long ultimaMsgClienteId, MomentoDoBanco em) {
	}

	/** Uma linha de {@code _numeros}: o status salvo em {@code numero} e o modo e o papel (padrão se não há config). */
	record NumeroLinha(long id, String apelido, String status, String statusEm, boolean ativo, String modo, String papel) {
	}

	private final JdbcClient jdbc;

	SaudeESombra(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	private static boolean verdadeiro(String texto) {
		return texto != null && !texto.isEmpty();
	}

	/** {@code _pedidos_reais}: por id; o de {@code iniciado_em} nulo ou malformado é ignorado. */
	List<Pedido> pedidosReais(String inicio, String ate, @Nullable Long numeroId) {
		var params = new ArrayList<Object>(List.of(inicio, ate));
		String filtro = "";
		if (numeroId != null) {
			filtro = " AND c.numero_id = ?";
			params.add(numeroId);
		}
		var saida = new ArrayList<Pedido>();
		var linhas = jdbc.sql("SELECT p.id, p.conversa_id, c.numero_id, p.iniciado_em, p.acao, p.erro, p.duracao_ms, "
				+ "p.descartada_motivo, p.ultima_msg_cliente_id FROM atendimento_pedido p JOIN conversa c ON c.id = p.conversa_id "
				+ "WHERE p.modo = 'real' AND p.iniciado_em >= ? AND p.iniciado_em < ?" + filtro + " ORDER BY p.id")
				.params(params).query((rs, i) -> {
					long duracao = rs.getLong("duracao_ms");
					Long duracaoMs = rs.wasNull() ? null : duracao;
					long ultima = rs.getLong("ultima_msg_cliente_id");
					Long ultimaId = rs.wasNull() ? null : ultima;
					return new Pedido(rs.getLong("id"), rs.getLong("conversa_id"), rs.getLong("numero_id"), rs.getString("acao"),
							rs.getString("erro"), duracaoMs, rs.getString("descartada_motivo"), ultimaId,
							MomentoDoBanco.ler(rs.getString("iniciado_em")));
				}).list();
		for (Pedido p : linhas) {
			if (p.em() != null) {
				saida.add(p);
			}
		}
		return saida;
	}

	/** {@code _numeros}: o modo e o papel de cada número; sem linha em atendimento_config vale o padrão, sem escrever. */
	List<NumeroLinha> numeros(Long numeroId) {
		String filtro = numeroId == null ? "" : " WHERE n.id = ?";
		var consulta = jdbc.sql("SELECT n.id, n.apelido, n.status, n.status_em, n.ativo, coalesce(c.modo, 'desligado') AS modo, "
				+ "coalesce(c.papel, 'atendimento') AS papel FROM numero n LEFT JOIN atendimento_config c ON c.numero_id = n.id"
				+ filtro + " ORDER BY n.id");
		if (numeroId != null) {
			consulta = consulta.param(numeroId);
		}
		return consulta.query((rs, i) -> new NumeroLinha(rs.getLong("id"), rs.getString("apelido"), rs.getString("status"),
				rs.getString("status_em"), rs.getBoolean("ativo"), rs.getString("modo"), rs.getString("papel"))).list();
	}

	/**
	 * As falhas dos pedidos reais iniciados em {@code [inicio, fim)}, de todos os números: o {@code saude.falhas.total} dos indicadores para esta janela (o resumo do suporte,
	 * spec Suporte, S1, D3). Mesma conta da saúde: um pedido com {@code erro} preenchido.
	 */
	@SuppressWarnings("NullAway") // sem número: todos os números do cliente, como a rota de indicadores
	public int falhas(java.time.LocalDateTime inicio, java.time.LocalDateTime fim) {
		var formato = java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
		var pedidos = pedidosReais(inicio.format(formato), fim.format(formato), null);
		return (int) pedidos.stream().filter(p -> verdadeiro(p.erro())).count();
	}

	/** Os números do filtro (ou todos). */
	List<NumeroLinha> doFiltro(Long numeroId) {
		return numeros(null).stream().filter(n -> numeroId == null || n.id() == numeroId).toList();
	}

	/** O {@code Counter.most_common()}: contagem decrescente e, no empate, a ordem da primeira aparição. */
	private static Map<String, Integer> maisComuns(List<String> valores) {
		var contagem = new LinkedHashMap<String, Integer>();
		for (String v : valores) {
			contagem.merge(v, 1, Integer::sum);
		}
		var ordem = new ArrayList<>(contagem.entrySet());
		ordem.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
		var saida = new LinkedHashMap<String, Integer>();
		ordem.forEach(e -> saida.put(e.getKey(), e.getValue()));
		return saida;
	}

	/**
	 * {@code _saude}: os números conectados (o status salvo em {@code numero}) e os pedidos reais do período: falhas por código,
	 * duração e respostas descartadas por motivo. O pedido ainda em envio tem a marca ENVIANDO, que não é um descarte.
	 */
	static Map<String, Object> saude(List<Pedido> pedidos, List<NumeroLinha> numeros) {
		var erros = maisComuns(pedidos.stream().filter(p -> verdadeiro(p.erro())).map(Pedido::erro).toList());
		var descartes = maisComuns(pedidos.stream().filter(p -> verdadeiro(p.descartada()) && !Agendador.ENVIANDO.equals(p.descartada()))
				.map(Pedido::descartada).toList());
		var ativos = numeros.stream().filter(NumeroLinha::ativo).toList();
		var lista = new ArrayList<Map<String, Object>>();
		for (NumeroLinha n : ativos) {
			var item = new LinkedHashMap<String, Object>();
			item.put("numero_id", n.id());
			item.put("apelido", n.apelido());
			item.put("status", n.status());
			item.put("status_em", n.statusEm());
			item.put("modo", n.modo());
			item.put("papel", n.papel());
			lista.add(item);
		}
		var numerosSaida = new LinkedHashMap<String, Object>();
		numerosSaida.put("conectados", ativos.stream().filter(n -> "conectado".equals(n.status())).count());
		numerosSaida.put("ativos", ativos.size());
		numerosSaida.put("lista", lista);
		var falhas = new LinkedHashMap<String, Object>();
		falhas.put("total", erros.values().stream().mapToInt(Integer::intValue).sum());
		falhas.put("por_codigo", erros);
		var duracoes = pedidos.stream().map(Pedido::duracaoMs).filter(d -> d != null).toList();
		var descartadas = new LinkedHashMap<String, Object>();
		descartadas.put("total", descartes.values().stream().mapToInt(Integer::intValue).sum());
		descartadas.put("por_motivo", descartes);
		var saida = new LinkedHashMap<String, Object>();
		saida.put("numeros", numerosSaida);
		saida.put("pedidos", pedidos.size());
		saida.put("falhas", falhas);
		saida.put("duracao_ms", Estatistica.temposMs(duracoes).paraMapa());
		saida.put("descartadas", descartadas);
		return saida;
	}

	/** {@code sombra}: a taxa de {@code boa} das sugestões avaliadas no período (pela hora do pedido). */
	Map<String, Object> sombra(Periodo periodo, Long numeroId) {
		var limites = PeriodoDosIndicadores.limites(periodo);
		var params = new ArrayList<Object>(List.of(limites.inicio(), limites.fim()));
		String filtro = "";
		if (numeroId != null) {
			filtro = " AND c.numero_id = ?";
			params.add(numeroId);
		}
		long[] linha = jdbc.sql("SELECT count(p.avaliacao) AS avaliadas, count(*) FILTER (WHERE p.avaliacao = 'boa') AS boa "
				+ "FROM atendimento_pedido p JOIN conversa c ON c.id = p.conversa_id "
				+ "WHERE p.modo = 'sombra' AND p.concluido_em IS NOT NULL AND p.iniciado_em >= ? AND p.iniciado_em < ?" + filtro)
				.params(params).query((rs, i) -> new long[]{rs.getLong("avaliadas"), rs.getLong("boa")}).single();
		var saida = new LinkedHashMap<String, Object>();
		saida.put("avaliadas", linha[0]);
		saida.put("boa", linha[1]);
		saida.put("taxa_boa", linha[0] == 0 ? null : ArredondamentoDoPython.round((double) linha[1] / linha[0], 4));
		return saida;
	}

	/** {@code saude}: só a saúde do sistema e o sombra (o painel os atualiza sozinho, sem refazer o resto). */
	Map<String, Object> soSaude(Periodo periodo, Long numeroId) {
		var limites = PeriodoDosIndicadores.limites(periodo);
		var saida = new LinkedHashMap<String, Object>();
		saida.put("saude", saude(pedidosReais(limites.inicio(), limites.fim(), numeroId), doFiltro(numeroId)));
		saida.put("sombra", sombra(periodo, numeroId));
		return saida;
	}
}
