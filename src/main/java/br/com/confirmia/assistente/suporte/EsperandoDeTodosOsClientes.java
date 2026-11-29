package br.com.confirmia.assistente.suporte;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ContatosIgnorados;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.suporte.LeituraEmCadaCliente;

/**
 * A fila única "Esperando a equipe (todos os clientes)" (spec O, O4, CAO4.1): as conversas que a IA passou para a equipe e ainda não foram respondidas, de todos os clientes, a espera maior
 * primeiro. Só contagens e nomes de contato: nunca o texto de uma mensagem, o telefone, o motivo livre nem o {@code jid}. Cada cliente é lido dentro do contexto dele ({@link LeituraEmCadaCliente}),
 * então o RLS vale em cada leitura. Ficam de fora os contatos que a IA não responde (a lista do G3) e os bloqueados.
 */
@Component
@NoPerfilAtendimento
public class EsperandoDeTodosOsClientes {

	/** Por cliente, as conversas do primeiro lote; o total conta todas. */
	static final int LIMITE_POR_CLIENTE = 200;
	private static final List<String> SITUACOES = List.of("ativo", "suspenso");

	private record Linha(long conversaId, long numeroId, String numeroApelido, @Nullable String nome, String desde) {
	}

	private record DoCliente(long total, List<Linha> linhas) {
	}

	private final LeituraEmCadaCliente leitura;
	private final JdbcClient jdbc;

	EsperandoDeTodosOsClientes(LeituraEmCadaCliente leitura, JdbcClient jdbc) {
		this.leitura = leitura;
		this.jdbc = jdbc;
	}

	private DoCliente lerDoCliente() {
		String esperando = "FROM atendimento_conversa a JOIN conversa c ON c.id = a.conversa_id JOIN numero n ON n.id = c.numero_id "
				+ "WHERE a.estado = 'humano' AND a.aguardando_humano_desde IS NOT NULL AND " + ContatosIgnorados.semIgnorados("c")
				+ " AND NOT EXISTS (SELECT 1 FROM bloqueio_contato b WHERE b.numero_id = c.numero_id AND b.jid = c.jid)";
		long total = jdbc.sql("SELECT count(*) " + esperando).query(Long.class).single();
		var linhas = jdbc
				.sql("SELECT a.conversa_id, c.numero_id, n.apelido AS numero_apelido, c.apelido AS nome, a.aguardando_humano_desde AS desde " + esperando
						+ " ORDER BY a.aguardando_humano_desde, a.conversa_id LIMIT " + LIMITE_POR_CLIENTE)
				.query((rs, i) -> new Linha(rs.getLong("conversa_id"), rs.getLong("numero_id"), rs.getString("numero_apelido"), rs.getString("nome"),
						rs.getString("desde")))
				.list();
		return new DoCliente(total, linhas);
	}

	/** A fila de todos os clientes: o total, a contagem de cada cliente com fila e as conversas com o nome do cliente em cada linha. */
	public Map<String, Object> fila() {
		var lido = leitura.ler(SITUACOES, this::lerDoCliente);
		var porCliente = new ArrayList<Map<String, Object>>();
		var conversas = new ArrayList<Map<String, Object>>();
		long total = 0;
		for (var cliente : lido.clientes()) {
			DoCliente doCliente = cliente.valor();
			if (doCliente.total() == 0) {
				continue;
			}
			total += doCliente.total();
			var resumo = new LinkedHashMap<String, Object>();
			resumo.put("cliente_id", cliente.clienteId());
			resumo.put("nome", cliente.nome());
			resumo.put("total", doCliente.total());
			porCliente.add(resumo);
			for (Linha linha : doCliente.linhas()) {
				var item = new LinkedHashMap<String, Object>();
				item.put("cliente_id", cliente.clienteId());
				item.put("cliente_nome", cliente.nome());
				item.put("conversa_id", linha.conversaId());
				item.put("numero_id", linha.numeroId());
				item.put("numero_apelido", linha.numeroApelido());
				item.put("nome", linha.nome());
				item.put("desde", linha.desde());
				conversas.add(item);
			}
		}
		// A espera maior primeiro, entre todos os clientes (o texto da data é ISO: ordena como instante no mesmo fuso)
		conversas.sort(Comparator.comparing((Map<String, Object> c) -> String.valueOf(c.get("desde"))).thenComparing(c -> (Long) c.get("conversa_id")));
		porCliente.sort(Comparator.comparing((Map<String, Object> c) -> (Long) c.get("total")).reversed().thenComparing(c -> (Long) c.get("cliente_id")));
		var saida = new LinkedHashMap<String, Object>();
		saida.put("total", total);
		saida.put("clientes", porCliente);
		saida.put("conversas", conversas);
		saida.put("clientes_com_falha", lido.falhas());
		return saida;
	}
}
