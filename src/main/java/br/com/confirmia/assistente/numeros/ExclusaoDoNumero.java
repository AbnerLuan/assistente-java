package br.com.confirmia.assistente.numeros;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.NumeroComConversas;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import br.com.confirmia.assistente.numeros.conexao.EstadoDasConexoes;
import br.com.confirmia.assistente.numeros.evolution.ClienteEvolution;

/** DELETE /api/numeros/{id}: o principal e o número com conversas não saem; a Evolution primeiro, depois a memória, depois o banco. */
@Component
class ExclusaoDoNumero {

	private static final Logger log = LoggerFactory.getLogger("assistente");

	private final RepositorioDeNumeros repositorio;
	private final ClienteEvolution evolution;
	private final EstadoDasConexoes estado;

	ExclusaoDoNumero(RepositorioDeNumeros repositorio, ClienteEvolution evolution, EstadoDasConexoes estado) {
		this.repositorio = repositorio;
		this.evolution = evolution;
		this.estado = estado;
	}

	void excluir(Numero numero) {
		if (numero.principal()) {
			throw new ErroHttp(409, "O número principal não pode ser excluído");
		}
		if (numero.conversas() > 0) {
			throw new ErroHttp(409, "O número tem conversas: desative-o (PATCH ativo=false) em vez de excluir");
		}
		evolution.excluir(numero.instancia());
		estado.removerPareamento(numero.id());
		estado.esquecer(numero);
		try {
			repositorio.excluir(numero.id());
		}
		catch (NumeroComConversas conversas) {
			throw new ErroHttp(409, "O número ganhou conversas durante a exclusão: a conexão saiu do serviço de "
					+ "WhatsApp, desative-o (PATCH ativo=false)");
		}
		log.info("Número {} (instância {}) excluído", numero.id(), numero.instancia());
	}
}
