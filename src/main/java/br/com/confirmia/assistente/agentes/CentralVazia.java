package br.com.confirmia.assistente.agentes;

import java.util.List;
import java.util.Map;

import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.SoNoPerfil;
import tools.jackson.databind.JsonNode;

/** A Central desta entrega: sem ferramentas nem executores, nunca permite e não faz nada no turno. A spec 11 troca o bean. */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
class CentralVazia implements CentralDoCerebro {

	@Override
	public List<JsonNode> ferramentas() {
		return List.of();
	}

	@Override
	public Map<String, ExecutorDeFerramenta> executores() {
		return Map.of();
	}

	@Override
	public boolean conversaPermitida(DadosDaConversa conversa) {
		return false;
	}

	@Override
	public Object iniciarTurno(String mensagemId) {
		return null;
	}

	@Override
	public void encerrarTurno(Object turno) {
		// nada a fechar
	}
}
