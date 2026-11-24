package br.com.confirmia.assistente.atendimento.sugestoes;

import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.historico.ExibicaoDeMensagem;
import br.com.confirmia.assistente.base.erro.ErroInternoDoPython;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.whatsapp.Jids;

/**
 * A sugestão do modo sombra como o painel a lê (rotas.py:648-694): o SELECT, o texto das mensagens do cliente (só da conversa do
 * pedido, garantia 3) e as 21 chaves na ordem do Python.
 */
@Component
@NoPerfilAtendimento
class SaidaDaSugestao {

	static final String SELECT = "SELECT p.*, c.numero_id, c.jid, c.apelido AS nome_cliente, n.apelido AS numero_apelido "
			+ "FROM atendimento_pedido p JOIN conversa c ON c.id = p.conversa_id JOIN numero n ON n.id = c.numero_id "
			+ "WHERE p.modo = 'sombra' AND p.concluido_em IS NOT NULL";

	private final JdbcClient jdbc;

	SaidaDaSugestao(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	private static Map<String, Object> linha(ResultSet rs) throws SQLException {
		ResultSetMetaData colunas = rs.getMetaData();
		var saida = new LinkedHashMap<String, Object>();
		for (int i = 1; i <= colunas.getColumnCount(); i++) {
			saida.put(colunas.getColumnLabel(i), rs.getObject(i));
		}
		return saida;
	}

	List<Map<String, Object>> linhas(String sql, List<Object> params) {
		return jdbc.sql(sql).params(params).query((rs, i) -> linha(rs)).list();
	}

	/** {@code _texto_do_cliente}. */
	private static String textoDoCliente(String conteudo, String papel) {
		var exibicao = ExibicaoDeMensagem.paraExibicao(conteudo, papel, false, false);
		String marcador = ExibicaoDeMensagem.marcadorDe(exibicao.tipo());
		return marcador != null ? PythonTexto.strip(marcador + " " + exibicao.texto()) : exibicao.texto();
	}

	private static Long longOuNulo(Object v) {
		return v == null ? null : ((Number) v).longValue();
	}

	/** O que o JSONResponse do Starlette recusa (allow_nan=False): NaN e infinito dão 500. */
	private static void conferirFinito(Object valor) {
		if (valor instanceof Double d && !Double.isFinite(d)) {
			throw new ErroInternoDoPython("valor fora do JSON");
		}
		if (valor instanceof Map<?, ?> m) {
			m.values().forEach(SaidaDaSugestao::conferirFinito);
		}
		else if (valor instanceof List<?> l) {
			l.forEach(SaidaDaSugestao::conferirFinito);
		}
	}

	Map<String, Object> saida(Map<String, Object> p) {
		Long ate = longOuNulo(p.get("ultima_msg_cliente_id"));
		Long novas = longOuNulo(p.get("novas_a_partir_de_id"));
		long desde = novas != null && novas != 0 ? novas : (ate == null ? 0 : ate);
		var mensagensCliente = new ArrayList<String>();
		if (ate != null) {
			jdbc.sql("SELECT papel, conteudo FROM mensagem WHERE conversa_id = ? AND papel = 'user' AND id BETWEEN ? AND ? "
					+ "ORDER BY id").params(p.get("conversa_id"), desde, ate)
					.query((rs, i) -> textoDoCliente(rs.getString("conteudo"), rs.getString("papel"))).list()
					.forEach(mensagensCliente::add);
		}
		Object mensagens = new ArrayList<>();
		String json = (String) p.get("mensagens_json");
		if (json != null && !json.isEmpty()) {
			try {
				mensagens = JsonDoPythonLido.ler(json);
			}
			catch (RuntimeException ilegivel) {
				throw new ErroInternoDoPython("mensagens_json ilegível");
			}
			conferirFinito(mensagens);
		}
		String jid = (String) p.get("jid");
		String telefone = Jids.telefoneDoJid(jid);
		var s = new LinkedHashMap<String, Object>();
		s.put("id", p.get("id"));
		s.put("conversa_id", p.get("conversa_id"));
		s.put("numero_id", p.get("numero_id"));
		s.put("numero_apelido", p.get("numero_apelido"));
		s.put("nome_cliente", p.get("nome_cliente"));
		s.put("telefone", telefone == null || telefone.isEmpty() ? jid : telefone);
		s.put("mensagens_cliente", mensagensCliente);
		s.put("acao", p.get("acao"));
		s.put("mensagens", mensagens);
		for (String k : List.of("motivo", "mensagem_cliente", "erro", "http_status", "duracao_ms", "provedor", "iniciado_em",
				"concluido_em", "resposta_atendente", "respondida_em", "avaliacao", "avaliacao_nota")) {
			s.put(k, p.get(k));
		}
		return s;
	}
}
