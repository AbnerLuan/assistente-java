package br.com.confirmia.assistente.numeros;

import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.numeros.evolution.ClienteEvolution;

/** Os grupos de WhatsApp de que o número participa (para escolher o grupo da equipe, AG7): a porta do módulo de números para quem não pode olhar o cliente da Evolution. */
@Component
public class GruposDoNumero {

	private final NumerosDoPerfil doPerfil;
	private final ClienteEvolution evolution;

	GruposDoNumero(NumerosDoPerfil doPerfil, ClienteEvolution evolution) {
		this.doPerfil = doPerfil;
		this.evolution = evolution;
	}

	/** 404 se o número não existe; 409 se é do outro perfil. */
	public List<Map<String, Object>> listar(long numeroId) {
		return evolution.listarGrupos(doPerfil.numeroDoPerfil(numeroId, "listar os grupos").instancia());
	}
}
