package br.com.confirmia.assistente.atendimento.indicadores;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ContatosIgnorados;
import br.com.confirmia.assistente.atendimento.MontagemDoPedido;
import br.com.confirmia.assistente.historico.ExibicaoDeMensagem;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.texto.PythonTexto;

/**
 * Quem está sem resposta agora (indicadores.py:616-697): conversas (fora de {@code silenciada}, sem bloqueio, sem pedido em aberto
 * nem {@code responder_em} futuro) em que ninguém responde ao cliente há mais de 15 minutos, a espera maior primeiro. Só leitura.
 */
@Component
@NoPerfilAtendimento
public class SemRespostaAgora {

	public static final int SEM_RESPOSTA_MIN = 15;
	public static final int LIMITE_PREVIA = 100;

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	/** O que decide a ordem: o texto cru de {@code desde} (por ponto de código) e depois a conversa. */
	public record Chave(String desde, long conversaId) {
	}

	private static final Comparator<Chave> ORDEM = (a, b) -> {
		int c = PythonTexto.compararPorPontoDeCodigo(a.desde(), b.desde());
		return c != 0 ? c : Long.compare(a.conversaId(), b.conversaId());
	};

	private final JdbcClient jdbc;
	private final Clock relogio;

	SemRespostaAgora(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	public static List<Chave> ordenar(List<Chave> itens) {
		var saida = new ArrayList<>(itens);
		saida.sort(ORDEM);
		return saida;
	}

	/** {@code _previa}: como as conversas mostram (mídia como {@code [imagem]}), numa linha e com até 100 pontos de código. */
	public static String previa(String papel, String conteudo) {
		var tt = MontagemDoPedido.tipoETexto(java.util.Map.of("papel", papel, "conteudo", conteudo == null ? "" : conteudo));
		String marcador = ExibicaoDeMensagem.marcadorDe(tt.tipo());
		String texto = PythonTexto.umaLinha(tt.texto());
		if (marcador != null) {
			texto = PythonTexto.strip(marcador + " " + texto);
		}
		if (texto.isEmpty()) {
			return null;
		}
		if (PythonTexto.tamanho(texto) <= LIMITE_PREVIA) {
			return texto;
		}
		return PythonTexto.rstrip(texto.substring(0, texto.offsetByCodePoints(0, LIMITE_PREVIA - 1))) + "…";
	}

	private record Linha(long conversaId, long numeroId, String numeroApelido, String nome, String estado, String aguardandoDesde,
			String papel, String ultimaEm) {
	}

	private record Item(Chave chave, Map<String, Object> corpo) {
	}

	public Map<String, Object> listar(@Nullable Long numeroId, int limite) {
		LocalDateTime agoraLocal = LocalDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS);
		String agora = agoraLocal.format(SEGUNDOS);
		String corte = agoraLocal.minusMinutes(SEM_RESPOSTA_MIN).format(SEGUNDOS);
		var params = new ArrayList<Object>(List.of(corte, corte, agora));
		String filtro = "";
		if (numeroId != null) {
			filtro = " AND c.numero_id = ?";
			params.add(numeroId);
		}
		var linhas = jdbc.sql("SELECT a.conversa_id, c.numero_id, n.apelido AS numero_apelido, c.apelido AS nome, a.estado, "
				+ "a.aguardando_humano_desde, m.papel, m.criado_em AS ultima_em "
				+ "FROM atendimento_conversa a JOIN conversa c ON c.id = a.conversa_id JOIN numero n ON n.id = c.numero_id "
				+ "JOIN mensagem m ON m.id = (SELECT max(id) FROM mensagem WHERE conversa_id = a.conversa_id) "
				+ "WHERE a.estado != 'silenciada' "
				+ "AND ((m.papel = 'user' AND m.criado_em <= ?) "
				+ "OR (a.estado = 'humano' AND a.aguardando_humano_desde IS NOT NULL AND a.aguardando_humano_desde <= ?)) "
				+ "AND (a.responder_em IS NULL OR a.responder_em <= ?) "
				+ "AND NOT EXISTS (SELECT 1 FROM bloqueio_contato b WHERE b.numero_id = c.numero_id AND " + ContatosIgnorados.chaveSql("b.jid") + " = "
				+ ContatosIgnorados.chaveSql("c.jid") + ") "
				// Spec G (G3): contato da lista "a IA não responde" não é cliente esperando
				+ "AND " + ContatosIgnorados.semIgnorados("c") + " "
				+ "AND NOT EXISTS (SELECT 1 FROM atendimento_pedido p WHERE p.conversa_id = a.conversa_id "
				+ "AND p.concluido_em IS NULL)" + filtro)
				.params(params)
				.query((rs, i) -> new Linha(rs.getLong("conversa_id"), rs.getLong("numero_id"), rs.getString("numero_apelido"),
						rs.getString("nome"), rs.getString("estado"), rs.getString("aguardando_humano_desde"), rs.getString("papel"),
						rs.getString("ultima_em")))
				.list();
		var itens = new ArrayList<Item>();
		for (Linha linha : linhas) {
			long conversaId = linha.conversaId();
			var candidatos = new ArrayList<String>();
			if ("user".equals(linha.papel()) && MomentoDoBanco.ler(linha.ultimaEm()) != null) {
				// A empresa decidiu não responder à última mensagem do cliente: ninguém deve resposta
				String acao = jdbc.sql("SELECT acao FROM atendimento_pedido WHERE conversa_id = ? AND modo = 'real' "
						+ "AND ultima_msg_cliente_id = (SELECT max(id) FROM mensagem WHERE conversa_id = ? AND papel = 'user') "
						+ "ORDER BY id DESC LIMIT 1")
						.params(conversaId, conversaId).query(String.class).optional().orElse(null);
				if ("nao_responder".equals(acao)) {
					continue;
				}
				String primeira = jdbc.sql("SELECT criado_em FROM mensagem WHERE conversa_id = ? AND papel = 'user' AND id > coalesce("
						+ "(SELECT max(id) FROM mensagem WHERE conversa_id = ? AND papel != 'user'), 0) ORDER BY id LIMIT 1")
						.params(conversaId, conversaId).query(String.class).optional().orElse(null);
				candidatos.add(primeira != null && MomentoDoBanco.ler(primeira) != null ? primeira : linha.ultimaEm());
			}
			// Transferida e o colaborador ainda não escreveu: a espera conta da transferência, mesmo que o cliente tenha
			// escrito de novo depois dela
			if ("humano".equals(linha.estado()) && MomentoDoBanco.ler(linha.aguardandoDesde()) != null) {
				candidatos.add(linha.aguardandoDesde());
			}
			if (candidatos.isEmpty()) {
				continue;
			}
			String desde = candidatos.getFirst();
			for (String c : candidatos) {
				if (MomentoDoBanco.ler(c).emMicros() < MomentoDoBanco.ler(desde).emMicros()) {
					desde = c;
				}
			}
			var doCliente = jdbc.sql("SELECT papel, conteudo, criado_em FROM mensagem WHERE conversa_id = ? AND papel = 'user' "
					+ "ORDER BY id DESC LIMIT 1").param(conversaId)
					.query((rs, i) -> new String[]{rs.getString("papel"), rs.getString("conteudo"), rs.getString("criado_em")})
					.optional().orElse(null);
			var corpo = new LinkedHashMap<String, Object>();
			corpo.put("conversa_id", conversaId);
			corpo.put("numero_id", linha.numeroId());
			corpo.put("numero_apelido", linha.numeroApelido());
			corpo.put("nome", linha.nome());
			corpo.put("estado", linha.estado());
			corpo.put("desde", desde);
			corpo.put("ultima_em", doCliente == null ? null : doCliente[2]);
			corpo.put("ultima_mensagem", doCliente == null ? null : previa(doCliente[0], doCliente[1]));
			itens.add(new Item(new Chave(desde, conversaId), corpo));
		}
		itens.sort((a, b) -> ORDEM.compare(a.chave(), b.chave()));
		var saida = new LinkedHashMap<String, Object>();
		saida.put("total", itens.size());
		saida.put("sem_resposta_min", SEM_RESPOSTA_MIN);
		saida.put("conversas", itens.stream().limit(limite).map(Item::corpo).toList());
		return saida;
	}
}
