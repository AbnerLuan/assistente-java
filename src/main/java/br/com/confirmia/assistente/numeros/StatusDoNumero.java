package br.com.confirmia.assistente.numeros;

import java.util.Optional;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.whatsapp.Jids;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import br.com.confirmia.assistente.numeros.conexao.EstadoDasConexoes;
import br.com.confirmia.assistente.numeros.conexao.StatusDaConexao;
import br.com.confirmia.assistente.numeros.evolution.ClienteEvolution;
import br.com.confirmia.assistente.numeros.evolution.ErroEvolution;

/** GET /api/numeros/{id}/status: consulta a Evolution, completa o telefone e o LID que faltam e grava o status. */
@Component
class StatusDoNumero {

	private final RepositorioDeNumeros repositorio;
	private final ClienteEvolution evolution;
	private final EstadoDasConexoes estado;
	private final NumerosDoPerfil doPerfil;

	StatusDoNumero(RepositorioDeNumeros repositorio, ClienteEvolution evolution, EstadoDasConexoes estado, NumerosDoPerfil doPerfil) {
		this.repositorio = repositorio;
		this.evolution = evolution;
		this.estado = estado;
		this.doPerfil = doPerfil;
	}

	StatusSaida consultar(Numero numero) {
		StatusDaConexao status = StatusDaConexao.daEvolution(evolution.estado(numero.instancia())).orElse(null);
		String telefone = null;
		String lid = null;
		if (status == StatusDaConexao.CONECTADO && (numero.telefone() == null || numero.telefone().isEmpty())) {
			String dono = donoDaInstancia(numero.instancia()).orElse(null);
			telefone = Jids.telefoneDoJid(dono);
			lid = Jids.lidDoJid(dono);
		}
		if (status != null) {
			repositorio.atualizarStatus(numero.id(), status.valor(), telefone, lid);
			if (status == StatusDaConexao.CONECTADO) {
				// Só tira o pareamento: a marca de sessão encerrada não sai aqui
				estado.removerPareamento(numero.id());
			}
		}
		Numero atual = doPerfil.numeroExistente(numero.id());
		return new StatusSaida(atual.status(), atual.telefone(), atual.statusEm());
	}

	/** O {@code ownerJid} que a Evolution informa; sem ele o status ainda vale. */
	private Optional<String> donoDaInstancia(String instancia) {
		try {
			var item = evolution.buscar(instancia);
			if (item.isPresent() && item.get().get("ownerJid") != null && item.get().get("ownerJid").isString()) {
				return Optional.of(item.get().get("ownerJid").asString());
			}
		}
		catch (ErroEvolution erro) {
			// Sem o telefone, o status ainda vale
		}
		return Optional.empty();
	}
}
