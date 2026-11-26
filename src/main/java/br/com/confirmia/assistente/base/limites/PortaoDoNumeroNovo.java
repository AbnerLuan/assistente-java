package br.com.confirmia.assistente.base.limites;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ClienteDaInstalacao;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.termos.RegistroDeAceites;

/**
 * O número de um cliente que não é o da instalação (spec C, C1, D14): o nome da instância precisa começar por {@code atend-c<id do cliente>-} ({@code 422}, sem
 * tocar a Evolution: um cliente não cadastra uma instância órfã que não é dele nem descobre pelo {@code 409} que um nome existe), o cliente não passa do limite de
 * números ativos ({@code 409 limite_de_numeros}) e o termo de risco da conexão vigente precisa estar aceito ({@code 409 aceite_pendente}). O cliente da instalação
 * (a operação de hoje) passa por tudo sem mudança. Quem chama é o cadastro de número, antes de qualquer chamada à Evolution.
 */
@Component
public class PortaoDoNumeroNovo {

	public static final String TERMO_DE_RISCO = "termo-de-risco-da-conexao";

	private final ClienteDaInstalacao instalacao;
	private final LimitesDoCliente limites;
	private final RegistroDeAceites aceites;
	private final JdbcClient jdbc;

	PortaoDoNumeroNovo(ClienteDaInstalacao instalacao, LimitesDoCliente limites, RegistroDeAceites aceites, JdbcClient jdbc) {
		this.instalacao = instalacao;
		this.limites = limites;
		this.aceites = aceites;
		this.jdbc = jdbc;
	}

	/** O prefixo das instâncias do cliente do contexto, ou vazio se ele é o da instalação (sem regra de prefixo). */
	public String prefixoDoCliente() {
		var cliente = ContextoDoCliente.exigir();
		return cliente.equals(instalacao.id()) ? "" : "atend-c" + cliente.valor() + "-";
	}

	public void conferir(String instancia) {
		var cliente = ContextoDoCliente.exigir();
		if (cliente.equals(instalacao.id())) {
			return;
		}
		String prefixo = prefixoDoCliente();
		if (!instancia.startsWith(prefixo)) {
			throw new ErroHttp(422, "O identificador da conexão começa por '" + prefixo + "'");
		}
		Integer teto = limites.numeros();
		if (teto != null && jdbc.sql("SELECT count(*) FROM numero WHERE ativo").query(Long.class).single() >= teto) {
			throw new ErroHttp(409, "limite_de_numeros");
		}
		if (!aceites.aceitouAVigente(TERMO_DE_RISCO)) {
			throw new ErroHttp(409, "aceite_pendente");
		}
	}
}
