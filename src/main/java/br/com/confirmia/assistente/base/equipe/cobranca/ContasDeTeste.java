package br.com.confirmia.assistente.base.equipe.cobranca;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * A leitura da marca "conta de teste" (spec X, lote 6, X20), na camada da equipe: quais clientes a equipe marcou e a última mudança de cada um. A marca tira a conta dos totais e do relógio
 * do período de teste; nunca desliga função, então quem consulta só decide o que contar, nunca o que a conta pode fazer. Marcar e desmarcar é {@link Cobranca#definirContaDeTeste}.
 */
@Component
@NoPerfilAtendimento
public class ContasDeTeste {

	private final RepositorioDaCobranca repositorio;

	ContasDeTeste(RepositorioDaCobranca repositorio) {
		this.repositorio = repositorio;
	}

	/** Os ids dos clientes marcados; pode rodar dentro da camada da equipe já aberta. */
	public Set<Long> ids() {
		return ContextoDoCliente.naCamadaDaEquipe(() -> new HashSet<>(repositorio.contasDeTeste()));
	}

	public boolean e(long clienteId) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.contaDeTeste(clienteId).orElse(false));
	}

	/** A última mudança da marca (a atual, se está marcada); vazio se a conta nunca foi marcada. */
	public Optional<RepositorioDaCobranca.MarcaDaConta> ultima(long clienteId) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.ultimaMarca(clienteId));
	}
}
