package br.com.confirmia.assistente.suporte;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cobranca.ContasDeTeste;
import br.com.confirmia.assistente.base.equipe.suporte.LeituraEmCadaCliente;
import br.com.confirmia.assistente.base.texto.SecoesDaBase;

/**
 * O aviso "Base em bloco único: distribuir nas seções" (spec U14): os números cuja base ainda é um texto só em "Outras informações" ({@link SecoesDaBase#blocoUnico}), por cliente (a ficha)
 * e a contagem de contas afetadas (a Visão geral da equipe). Lido na hora, cliente por cliente pelo caminho explícito da equipe ({@link LeituraEmCadaCliente}), sem coluna nova no resumo:
 * só o id e o apelido do número saem, nunca o texto da base. Ficam de fora os números de comandos (não respondem clientes). Nada é migrado: a distribuição nas seções é manual.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.suporte.ativo", havingValue = "true")
public class BasesEmBlocoUnico {

	private static final List<String> SITUACOES = List.of("ativo", "suspenso");

	private final LeituraEmCadaCliente leitura;
	private final JdbcClient jdbc;
	private final ContasDeTeste contasDeTeste;

	BasesEmBlocoUnico(LeituraEmCadaCliente leitura, JdbcClient jdbc, ContasDeTeste contasDeTeste) {
		this.contasDeTeste = contasDeTeste;
		this.leitura = leitura;
		this.jdbc = jdbc;
	}

	/** Dentro do contexto do cliente: os números dele com a base em bloco único. */
	private List<Map<String, Object>> numerosDoCliente() {
		var numeros = new ArrayList<Map<String, Object>>();
		jdbc.sql(
				"SELECT n.id, n.apelido, c.ia_base FROM numero n JOIN atendimento_config c ON c.numero_id = n.id WHERE c.papel IS DISTINCT FROM 'comandos' ORDER BY n.id")
				.query(rs -> {
					if (SecoesDaBase.blocoUnico(rs.getString("ia_base"))) {
						var m = new LinkedHashMap<String, Object>();
						m.put("numero_id", rs.getLong("id"));
						m.put("apelido", rs.getString("apelido"));
						numeros.add(m);
					}
				});
		return numeros;
	}

	/** Os números do cliente com a base em bloco único (vazio se não há, ou se o cliente não existe). */
	public List<Map<String, Object>> doCliente(long clienteId) {
		return leitura.ler(clienteId, this::numerosDoCliente).orElse(List.of());
	}

	/** As contas ativas e suspensas com ao menos um número em bloco único, e os clientes em que a leitura falhou. */
	public Map<String, Object> contas() {
		// Spec X, lote 6 (X20): a conta marcada como teste não entra na contagem
		var marcadas = contasDeTeste.ids();
		var lido = leitura.ler(SITUACOES, this::numerosDoCliente);
		var contas = new ArrayList<Map<String, Object>>();
		for (var cliente : lido.clientes()) {
			if (cliente.valor().isEmpty() || marcadas.contains(cliente.clienteId())) {
				continue;
			}
			var m = new LinkedHashMap<String, Object>();
			m.put("cliente_id", cliente.clienteId());
			m.put("nome", cliente.nome());
			m.put("numeros", cliente.valor().size());
			contas.add(m);
		}
		contas.sort(Comparator.comparing((Map<String, Object> c) -> (Integer) c.get("numeros")).reversed().thenComparing(c -> (Long) c.get("cliente_id")));
		var saida = new LinkedHashMap<String, Object>();
		saida.put("total", contas.size());
		saida.put("contas", contas);
		saida.put("clientes_com_falha", lido.falhas());
		return saida;
	}
}
