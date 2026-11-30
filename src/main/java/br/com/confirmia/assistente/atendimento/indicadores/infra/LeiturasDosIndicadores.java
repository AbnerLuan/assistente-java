package br.com.confirmia.assistente.atendimento.indicadores.infra;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ContatosIgnorados;
import br.com.confirmia.assistente.atendimento.Realertas;
import br.com.confirmia.assistente.atendimento.indicadores.CalculoDosIndicadores;
import br.com.confirmia.assistente.atendimento.indicadores.MomentoDoBanco;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * As leituras do cálculo dos indicadores: conversas, mensagens e eventos do período, todas filtradas pelo número quando há filtro
 * (garantia 3). Só lê; o cálculo é do {@link CalculoDosIndicadores}, que as chama na mesma ordem de sempre.
 */
@Component
@NoPerfilAtendimento
public class LeiturasDosIndicadores {

	/** {@code autorNome}: quem escreveu, só nas mensagens do atendente (a conta "por atendente" do painel do cliente, spec O, O4). */
	public record Msg(long id, String papel, MomentoDoBanco em, @Nullable String autorNome) {

		public Msg(long id, String papel, MomentoDoBanco em) {
			this(id, papel, em, null);
		}
	}

	public record Evento(String tipo, String para, String origem, String dadosJson, MomentoDoBanco em) {
	}

	public record ConversaLinha(long id, long numeroId, String criadaEm) {
	}

	private final JdbcClient jdbc;

	public LeiturasDosIndicadores(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Map<Long, ConversaLinha> conversas(@Nullable Long numeroId) {
		String filtro = numeroId == null ? "" : " AND c.numero_id = ?";
		var consulta = jdbc.sql("SELECT c.id, c.numero_id, c.criada_em FROM atendimento_conversa a JOIN conversa c "
				+ "ON c.id = a.conversa_id WHERE " + ContatosIgnorados.semIgnorados("c") + filtro);
		if (numeroId != null) {
			consulta = consulta.param(numeroId);
		}
		var saida = new LinkedHashMap<Long, ConversaLinha>();
		consulta.query((rs, i) -> new ConversaLinha(rs.getLong("id"), rs.getLong("numero_id"), rs.getString("criada_em")))
				.list().forEach(c -> saida.put(c.id(), c));
		return saida;
	}

	public Map<Long, List<Msg>> mensagens(@Nullable Long numeroId, String desdeTexto, String ateTexto) {
		var params = new ArrayList<Object>(List.of(desdeTexto, ateTexto));
		String filtro = "";
		if (numeroId != null) {
			filtro = " AND c.numero_id = ?";
			params.add(numeroId);
		}
		var porConversa = new LinkedHashMap<Long, List<Msg>>();
		jdbc.sql("SELECT m.id, m.conversa_id, m.papel, m.autor_nome, m.criado_em FROM mensagem m "
				+ "JOIN atendimento_conversa a ON a.conversa_id = m.conversa_id JOIN conversa c ON c.id = m.conversa_id "
				+ "WHERE m.criado_em >= ? AND m.criado_em < ? AND " + ContatosIgnorados.semIgnorados("c") + filtro + " ORDER BY m.conversa_id, m.id")
				.params(params).query((rs, i) -> {
					MomentoDoBanco em = MomentoDoBanco.ler(rs.getString("criado_em"));
					if (em != null) {
						porConversa.computeIfAbsent(rs.getLong("conversa_id"), k -> new ArrayList<>())
								.add(new Msg(rs.getLong("id"), rs.getString("papel"), em, rs.getString("autor_nome")));
					}
					return null;
				}).list();
		return porConversa;
	}

	public Map<Long, List<Evento>> eventos(@Nullable Long numeroId, String desdeTexto, String ateTexto) {
		var params = new ArrayList<Object>(List.of(Realertas.EVENTO_REALERTA, desdeTexto, ateTexto));
		String filtro = "";
		if (numeroId != null) {
			filtro = " AND c.numero_id = ?";
			params.add(numeroId);
		}
		var porConversa = new LinkedHashMap<Long, List<Evento>>();
		jdbc.sql("SELECT e.id, e.conversa_id, e.tipo, e.para, e.origem, e.dados_json, e.criado_em FROM atendimento_evento e "
				+ "JOIN conversa c ON c.id = e.conversa_id "
				+ "WHERE e.tipo IN ('estado_alterado', ?) AND e.criado_em >= ? AND e.criado_em < ? AND " + ContatosIgnorados.semIgnorados("c") + filtro
				+ " ORDER BY e.conversa_id, e.id")
				.params(params).query((rs, i) -> {
					MomentoDoBanco em = MomentoDoBanco.ler(rs.getString("criado_em"));
					if (em != null) {
						porConversa.computeIfAbsent(rs.getLong("conversa_id"), k -> new ArrayList<>())
								.add(new Evento(rs.getString("tipo"), rs.getString("para"), rs.getString("origem"),
										rs.getString("dados_json"), em));
					}
					return null;
				}).list();
		return porConversa;
	}

	/**
	 * Para cada conversa, o papel da mensagem logo antes da primeira do período ({@code primeiros}: conversa -> id da primeira); conversa no começo não aparece.
	 * Uma consulta só (era uma por conversa: com o cliente posto na retirada da conexão, cada uma custa idas ao banco a mais).
	 */
	public Map<Long, String> anterioresAoPeriodo(Map<Long, Long> primeiros) {
		var saida = new HashMap<Long, String>();
		if (primeiros.isEmpty()) {
			return saida;
		}
		Long[] conversas = primeiros.keySet().toArray(Long[]::new);
		Long[] ids = new Long[conversas.length];
		for (int i = 0; i < conversas.length; i++) {
			ids[i] = primeiros.get(conversas[i]);
		}
		jdbc.sql(
				"SELECT x.conversa_id, (SELECT m.papel FROM mensagem m WHERE m.conversa_id = x.conversa_id AND m.id < x.primeiro ORDER BY m.id DESC LIMIT 1) AS papel "
						+ "FROM unnest(?::bigint[], ?::bigint[]) AS x(conversa_id, primeiro)")
				.params((Object) conversas, (Object) ids).query((org.springframework.jdbc.core.RowCallbackHandler) rs -> {
					String papel = rs.getString("papel");
					if (papel != null) {
						saida.put(rs.getLong("conversa_id"), papel);
					}
				});
		return saida;
	}
}
