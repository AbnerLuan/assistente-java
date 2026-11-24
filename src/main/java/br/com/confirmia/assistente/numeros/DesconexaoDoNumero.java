package br.com.confirmia.assistente.numeros;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import br.com.confirmia.assistente.numeros.conexao.EstadoDasConexoes;
import br.com.confirmia.assistente.numeros.conexao.StatusDaConexao;
import br.com.confirmia.assistente.numeros.evolution.ClienteEvolution;

/** POST /api/numeros/{id}/desconectar. */
@Component
class DesconexaoDoNumero {

	private final RepositorioDeNumeros repositorio;
	private final ClienteEvolution evolution;
	private final EstadoDasConexoes estado;
	private final NumerosDoPerfil doPerfil;
	private final SaidaDosNumeros saida;

	DesconexaoDoNumero(RepositorioDeNumeros repositorio, ClienteEvolution evolution, EstadoDasConexoes estado, NumerosDoPerfil doPerfil,
			SaidaDosNumeros saida) {
		this.repositorio = repositorio;
		this.evolution = evolution;
		this.estado = estado;
		this.doPerfil = doPerfil;
		this.saida = saida;
	}

	NumeroSaida desconectar(Numero numero) {
		// A Evolution primeiro, depois a memória, depois o banco: com a Evolution fora nada é gravado
		evolution.desconectar(numero.instancia());
		estado.aposDesconectar(numero.id(), numero.instancia());
		repositorio.atualizarStatus(numero.id(), StatusDaConexao.DESCONECTADO.valor(), null, null);
		return saida.de(doPerfil.numeroExistente(numero.id()));
	}
}
