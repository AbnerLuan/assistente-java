package br.com.confirmia.assistente.agentes;

import java.util.List;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.Perfil;

/**
 * As ferramentas que um agente pode habilitar, na ordem do agentes.py:301-315 (a ordem em que vão para o Claude). No
 * ATENDIMENTO a IA nunca inicia conversa: sem lembretes, e a Central é só do PESSOAL. O registro real (execução) não entra.
 */
@Component
public class FerramentasDoPerfil {

	private static final List<String> PESSOAL = List.of("web_search", "lembretes", "historico", "central");
	private static final List<String> ATENDIMENTO = List.of("web_search", "historico");

	private final Perfil perfil;

	FerramentasDoPerfil(Perfil perfil) {
		this.perfil = perfil;
	}

	public List<String> nomes() {
		return perfil.atendimento() ? ATENDIMENTO : PESSOAL;
	}
}
