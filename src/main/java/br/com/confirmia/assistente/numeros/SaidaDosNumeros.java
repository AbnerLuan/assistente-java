package br.com.confirmia.assistente.numeros;

import java.util.List;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import br.com.confirmia.assistente.numeros.conexao.MaquinaDeConexao;

/** Monta o {@link NumeroSaida}: motivo, proxima_tentativa e aviso vêm da situação da conexão em memória. */
@Component
class SaidaDosNumeros {

	private final RepositorioDeNumeros repositorio;
	private final MaquinaDeConexao maquina;

	SaidaDosNumeros(RepositorioDeNumeros repositorio, MaquinaDeConexao maquina) {
		this.repositorio = repositorio;
		this.maquina = maquina;
	}

	NumeroSaida de(Numero numero) {
		return NumeroSaida.de(numero, maquina.situacao(numero));
	}

	List<NumeroSaida> todos() {
		return repositorio.listar().stream().map(this::de).toList();
	}
}
