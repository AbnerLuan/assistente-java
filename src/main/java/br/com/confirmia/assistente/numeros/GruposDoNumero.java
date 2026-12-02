package br.com.confirmia.assistente.numeros;

import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.numeros.evolution.ClienteEvolution;
import br.com.confirmia.assistente.numeros.evolution.ErroEvolution;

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
		String instancia = doPerfil.numeroDoPerfil(numeroId, "listar os grupos").instancia();
		List<Map<String, Object>> grupos;
		try {
			grupos = evolution.listarGrupos(instancia);
		}
		catch (ErroEvolution falha) {
			throw new GruposIndisponiveis(falha.codigo());
		}
		// A Evolution põe o jid no lugar do nome que falta; o painel do cliente nunca mostra o jid, então aqui o grupo sem nome vai com o nome vazio
		var saida = new java.util.ArrayList<Map<String, Object>>();
		for (Map<String, Object> g : grupos) {
			var copia = new java.util.LinkedHashMap<String, Object>(g);
			if (java.util.Objects.equals(copia.get("nome"), copia.get("jid"))) {
				copia.put("nome", "");
			}
			saida.add(copia);
		}
		return saida;
	}
}
