package br.com.confirmia.assistente.base.equipe.suporte;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * A leitura da equipe que passa por todos os clientes (spec O, O4, CAO4.1): a lista vem da camada ({@code equipe.clientes()}) e cada leitura roda dentro do contexto do próprio cliente,
 * pelo caminho explícito {@code naCamadaDaEquipe} + {@code entrarNoCliente}. O RLS segue valendo: a leitura de um cliente só enxerga as linhas dele, e o que sai daqui são só os valores
 * que quem chama devolve (a leitura decide o que é permitido sair). Uma leitura que falha para um cliente não derruba as outras: o cliente entra na contagem de falhas e o log leva só o id
 * e os tipos, nunca a mensagem. Só serve a quem já é membro da equipe na instalação dele (a camada recusa as outras sessões).
 */
@Component
@NoPerfilAtendimento
public class LeituraEmCadaCliente {

	private static final Logger LOG = LoggerFactory.getLogger(LeituraEmCadaCliente.class);

	/** O resultado da leitura num cliente. */
	public record DoCliente<T>(long clienteId, String nome, T valor) {
	}

	/** Tudo o que se leu e em quantos clientes a leitura falhou. */
	public record Leitura<T>(List<DoCliente<T>> clientes, int falhas) {
	}

	private record Linha(long id, String nome) {
	}

	private final JdbcClient jdbc;

	LeituraEmCadaCliente(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Lê em cada cliente cuja situação está entre as dadas, por id. */
	public <T> Leitura<T> ler(List<String> situacoes, Callable<T> leitura) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			List<Linha> clientes = jdbc.sql("SELECT id, nome FROM equipe.clientes() WHERE situacao = ANY (?::text[]) ORDER BY id")
					.param(situacoes.toArray(String[]::new)).query((rs, i) -> new Linha(rs.getLong("id"), rs.getString("nome"))).list();
			var lidos = new ArrayList<DoCliente<T>>();
			int falhas = 0;
			for (Linha cliente : clientes) {
				try {
					T valor = ContextoDoCliente.entrarNoCliente(new IdDoCliente(cliente.id()), leitura);
					lidos.add(new DoCliente<>(cliente.id(), cliente.nome(), valor));
				}
				catch (RuntimeException erro) {
					falhas++;
					LOG.error("Leitura da equipe: falha no cliente {}", cliente.id(), PercursoDosClientes.semMensagem(erro));
				}
			}
			return new Leitura<>(lidos, falhas);
		});
	}

	/**
	 * Lê dentro de UM cliente, pelo mesmo caminho explícito (spec O, O6: Administração > Auditoria por cliente). Vazio se o cliente não existe. O RLS segue valendo: a leitura só vê as linhas
	 * do cliente pedido, e quem chama devolve só o que é permitido sair.
	 */
	public <T> Optional<T> ler(long clienteId, Callable<T> leitura) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			boolean existe = jdbc.sql("SELECT count(*) FROM equipe.clientes() WHERE id = ?").param(clienteId).query(Long.class).single() > 0;
			if (!existe) {
				return Optional.<T>empty();
			}
			return Optional.of(ContextoDoCliente.entrarNoCliente(new IdDoCliente(clienteId), leitura));
		});
	}
}
