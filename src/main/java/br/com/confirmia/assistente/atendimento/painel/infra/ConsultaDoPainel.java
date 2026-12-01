package br.com.confirmia.assistente.atendimento.painel.infra;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.banco.BooleanoDoBanco;
import br.com.confirmia.assistente.atendimento.ContatosIgnorados;
import br.com.confirmia.assistente.atendimento.ConversaDoModulo;
import br.com.confirmia.assistente.atendimento.LinhaDoBanco;
import br.com.confirmia.assistente.atendimento.ProximoPasso;
import br.com.confirmia.assistente.atendimento.ProximosPassos;
import br.com.confirmia.assistente.historico.ExibicaoDeMensagem;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.texto.PythonTexto;

/**
 * As consultas de leitura da conversa do atendimento para o painel (rotas.py:69-228): a linha da lista, o trecho da última
 * mensagem, a mensagem como o painel a mostra e o detalhe. Toda consulta filtra por {@code conversa_id} (garantia 3); a ordem
 * das chaves é a do {@code dict} do Python (D8).
 */
@Component
@NoPerfilAtendimento
public class ConsultaDoPainel {

	static final int LIMITE_TRECHO = 120;
	static final int LIMITE_PEDIDOS = 50;
	public static final String NAO_ENCONTRADA = "Conversa de atendimento não encontrada";

	public static final String SELECT_CONVERSA = "SELECT c.id AS conversa_id, c.numero_id, n.apelido AS numero_apelido, c.jid, "
			+ "c.apelido AS nome, a.estado, a.ultimo_cliente_em, a.ultimo_humano_em, a.aguardando_humano_desde, "
			+ "c.ultima_mensagem_em, EXISTS (SELECT 1 FROM bloqueio_contato b WHERE b.numero_id = c.numero_id "
			+ "AND " + ContatosIgnorados.chaveSql("b.jid") + " = " + ContatosIgnorados.chaveSql("c.jid") + ") AS bloqueado, "
			+ ContatosIgnorados.comIgnorados("c") + " AS ia_desligada "
			+ "FROM atendimento_conversa a JOIN conversa c ON c.id = a.conversa_id JOIN numero n ON n.id = c.numero_id";

	static final String SELECT_MENSAGEM = "SELECT m.id, m.papel, m.conteudo, m.autor_nome, m.criado_em, m.wa_msg_id, "
			+ "m.pedido_id, (e.chave IS NOT NULL) AS pelo_painel "
			+ "FROM mensagem m LEFT JOIN atendimento_envio_painel e ON e.mensagem_id = m.id AND e.conversa_id = m.conversa_id "
			+ "WHERE m.conversa_id = ?";

	private final JdbcClient jdbc;
	private final ProximosPassos proximosPassos;
	private final LeituraDaConversa leitura;

	public ConsultaDoPainel(JdbcClient jdbc, ProximosPassos proximosPassos, LeituraDaConversa leitura) {
		this.jdbc = jdbc;
		this.proximosPassos = proximosPassos;
		this.leitura = leitura;
	}

	/** U17: das conversas dadas, as que têm mensagem do contato depois da última leitura do usuário do cliente; sem usuário (equipe), nenhuma. */
	public java.util.Set<Long> naoLidas(@Nullable Long usuarioId, List<Long> conversas) {
		return leitura.naoLidas(usuarioId, conversas);
	}

	/** U17: marca a conversa como lida pelo usuário do cliente até a mensagem dada. */
	public void marcarLida(Long usuarioId, long conversaId, long ateMensagemId) {
		leitura.marcarLida(usuarioId, conversaId, ateMensagemId);
	}

	/** O {@code " ".join(texto.split())} do Python. */
	private static String umaLinha(String texto) {
		var palavras = new ArrayList<String>();
		var atual = new StringBuilder();
		for (int i = 0; i < texto.length();) {
			int c = texto.codePointAt(i);
			i += Character.charCount(c);
			if (PythonTexto.espaco(c)) {
				if (!atual.isEmpty()) {
					palavras.add(atual.toString());
					atual.setLength(0);
				}
			}
			else {
				atual.appendCodePoint(c);
			}
		}
		if (!atual.isEmpty()) {
			palavras.add(atual.toString());
		}
		return String.join(" ", palavras);
	}

	/** {@code _trecho}: a mensagem como o painel mostra, numa linha, com o marcador só na do cliente e até 120 pontos de código. */
	public static String trecho(String conteudoGravado, String papel) {
		if (conteudoGravado == null) {
			return null;
		}
		var exibicao = ExibicaoDeMensagem.paraExibicao(conteudoGravado, papel, false);
		String marcador = ExibicaoDeMensagem.marcadorDe(exibicao.tipo());
		String texto = umaLinha(exibicao.texto());
		if (marcador != null && "user".equals(papel)) {
			texto = PythonTexto.strip(marcador + " " + texto);
		}
		if (texto.codePointCount(0, texto.length()) <= LIMITE_TRECHO) {
			return texto;
		}
		return PythonTexto.rstrip(texto.substring(0, texto.offsetByCodePoints(0, LIMITE_TRECHO - 1))) + "…";
	}

	public List<Map<String, Object>> varios(String sql, Object... parametros) {
		var comando = jdbc.sql(sql);
		for (Object p : parametros) {
			comando = comando.param(p);
		}
		return comando.query((rs, i) -> LinhaDoBanco.doResultSet(rs)).list();
	}

	/** {@code _saida}: a linha da lista com o bool do bloqueio e a última mensagem. */
	public Map<String, Object> saida(Map<String, Object> linha) {
		var ultima = jdbc.sql("SELECT papel, conteudo FROM mensagem WHERE conversa_id = ? ORDER BY id DESC LIMIT 1")
				.param(linha.get("conversa_id")).query((rs, i) -> new String[]{rs.getString("papel"), rs.getString("conteudo")})
				.optional().orElse(null);
		var saida = new LinkedHashMap<String, Object>(linha);
		saida.put("bloqueado", BooleanoDoBanco.de(linha.get("bloqueado")));
		saida.put("ia_desligada", BooleanoDoBanco.de(linha.get("ia_desligada")));
		saida.put("ultima_mensagem", ultima == null ? null : trecho(ultima[1], ultima[0]));
		return saida;
	}

	/** {@code _conversa}: a conversa do atendimento (a que tem linha em atendimento_conversa), ou vazio. */
	public Optional<Map<String, Object>> conversa(long conversaId) {
		return varios(SELECT_CONVERSA + " WHERE a.conversa_id = ?", conversaId).stream().findFirst().map(this::saida);
	}

	/** {@code _mensagem_saida}. */
	public Map<String, Object> mensagemSaida(Map<String, Object> m) {
		var exibicao = ExibicaoDeMensagem.paraExibicao((String) m.get("conteudo"), (String) m.get("papel"), false);
		var saida = new LinkedHashMap<String, Object>();
		saida.put("id", m.get("id"));
		saida.put("papel", m.get("papel"));
		saida.put("tipo", exibicao.tipo());
		saida.put("texto", exibicao.texto());
		saida.put("autor_nome", m.get("autor_nome"));
		saida.put("criado_em", m.get("criado_em"));
		String waMsgId = (String) m.get("wa_msg_id");
		saida.put("imagem", "imagem".equals(exibicao.tipo()) && waMsgId != null && !waMsgId.isEmpty());
		saida.put("origem_envio", BooleanoDoBanco.de(m.get("pelo_painel")) ? "painel" : null);
		saida.put("pedido_id", m.get("pedido_id"));
		return saida;
	}

	/** A mensagem pelo id, como a lista a mostra, ou vazio (a do envio pelo painel). */
	public Optional<Map<String, Object>> mensagem(long conversaId, long mensagemId) {
		return varios(SELECT_MENSAGEM + " AND m.id = ?", conversaId, mensagemId).stream().findFirst().map(this::mensagemSaida);
	}

	/** A página de mensagens (as mais novas primeiro), com {@code antesDe} opcional. */
	public List<Map<String, Object>> paginaDeMensagens(long conversaId, Long antesDe, int limite) {
		if (antesDe == null) {
			return varios(SELECT_MENSAGEM + " ORDER BY m.id DESC LIMIT ?", conversaId, limite);
		}
		return varios(SELECT_MENSAGEM + " AND m.id < ? ORDER BY m.id DESC LIMIT ?", conversaId, antesDe, limite);
	}

	/** {@code obter_conversa}: o detalhe com mensagens, pedidos reais e eventos; vazio se a conversa não é do atendimento. */
	public Optional<Map<String, Object>> detalhe(long conversaId, int limite) {
		Optional<Map<String, Object>> conversa = conversa(conversaId);
		if (conversa.isEmpty()) {
			return Optional.empty();
		}
		var mensagens = varios(SELECT_MENSAGEM + " ORDER BY m.id DESC LIMIT ?", conversaId, limite + 1);
		// Spec 31: busca uma a mais só para saber se há anteriores
		boolean anteriores = mensagens.size() > limite;
		if (anteriores) {
			mensagens = mensagens.subList(0, limite);
		}
		var eventos = varios("SELECT id, tipo, de, para, origem, dados_json, criado_em FROM atendimento_evento "
				+ "WHERE conversa_id = ? ORDER BY id DESC LIMIT 100", conversaId);
		var aguardando = varios("SELECT aguardando_humano_desde, motivo_transferencia FROM atendimento_conversa "
				+ "WHERE conversa_id = ?", conversaId).getFirst();
		// A marca da automática em curso é interna: o painel vê o motivo só depois da transferência
		Object motivo = aguardando.get("motivo_transferencia");
		if (motivo instanceof String texto && texto.startsWith(
				br.com.confirmia.assistente.atendimento.Agendador.MARCA_AUTOMATICA)) {
			aguardando.put("motivo_transferencia", null);
		}
		var pedidos = varios("SELECT id, iniciado_em, concluido_em, acao, mensagens_json, motivo, mensagem_cliente, erro, "
				+ "http_status, duracao_ms, enviadas, descartada_motivo, provedor FROM atendimento_pedido "
				+ "WHERE conversa_id = ? AND modo = 'real' ORDER BY id DESC LIMIT ?", conversaId, LIMITE_PEDIDOS);
		var detalhe = new LinkedHashMap<String, Object>(conversa.get());
		detalhe.putAll(aguardando);
		var pedidosSaida = new ArrayList<Map<String, Object>>();
		for (var p : pedidos) {
			var item = new LinkedHashMap<String, Object>();
			p.forEach((k, v) -> {
				if (!k.equals("mensagens_json")) {
					item.put(k, v);
				}
			});
			String json = (String) p.get("mensagens_json");
			item.put("mensagens", json == null || json.isEmpty() ? new ArrayList<>() : JsonDoPythonLido.ler(json));
			pedidosSaida.add(item);
		}
		detalhe.put("pedidos", pedidosSaida);
		var mensagensSaida = new ArrayList<Map<String, Object>>();
		for (int i = mensagens.size() - 1; i >= 0; i--) {
			mensagensSaida.add(mensagemSaida(mensagens.get(i)));
		}
		detalhe.put("mensagens", mensagensSaida);
		detalhe.put("mensagens_anteriores", anteriores);
		var eventosSaida = new ArrayList<Map<String, Object>>();
		for (int i = eventos.size() - 1; i >= 0; i--) {
			var ev = eventos.get(i);
			var item = new LinkedHashMap<String, Object>();
			ev.forEach((k, v) -> {
				if (!k.equals("dados_json")) {
					item.put(k, v);
				}
			});
			String dados = (String) ev.get("dados_json");
			item.put("dados", comResumoDaTabela(conversaId, JsonDoPythonLido.ler(dados == null || dados.isEmpty() ? "{}" : dados)));
			eventosSaida.add(item);
		}
		detalhe.put("eventos", eventosSaida);
		return Optional.of(detalhe);
	}

	/**
	 * O evento de transferência guarda só a referência (id) e o rótulo do resumo do pré-agendamento (VP, D13); o texto vem da tabela
	 * {@code proximo_passo}, que tem o expurgo (D12.5). Expurgado, o painel vê só o rótulo.
	 */
	private Object comResumoDaTabela(long conversaId, Object dados) {
		if (!(dados instanceof Map<?, ?> mapa) || !(mapa.get("proximo_passo") instanceof Map<?, ?> ref) || !(ref.get("id") instanceof Number id)) {
			return dados;
		}
		var lido = proximosPassos.daConversa(conversaId, id.longValue());
		Object resumo;
		if (lido != null) {
			var m = new LinkedHashMap<String, Object>();
			m.put("nome", lido.nome());
			m.put("procedimento", lido.procedimento());
			m.put("preferencia_horario", lido.preferenciaHorario());
			resumo = m;
		}
		else {
			resumo = Map.of("rotulo", ProximoPasso.MOTIVO);
		}
		var saida = new LinkedHashMap<String, Object>();
		mapa.forEach((k, v) -> saida.put(String.valueOf(k), v));
		saida.put("proximo_passo", resumo);
		return saida;
	}

	/** A conversa do atendimento para o envio pelo painel (id, número, jid, apelido, autorizada, destino), ou nulo. */
	@Nullable
	public ConversaDoModulo conversaParaEnvio(long conversaId) {
		return jdbc.sql("SELECT c.id, c.numero_id, c.jid, c.apelido, c.autorizada, c.destino_tipo, "
				+ "c.destino_modulo FROM conversa c JOIN atendimento_conversa a ON a.conversa_id = c.id WHERE c.id = ?")
				.param(conversaId)
				.query((rs, i) -> new ConversaDoModulo(rs.getLong("id"), rs.getLong("numero_id"), rs.getString("jid"),
						rs.getString("apelido"), rs.getBoolean("autorizada"), rs.getString("destino_tipo"),
						rs.getString("destino_modulo")))
				.optional().orElse(null);
	}
}
