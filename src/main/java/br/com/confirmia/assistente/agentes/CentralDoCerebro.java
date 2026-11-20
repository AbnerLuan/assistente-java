package br.com.confirmia.assistente.agentes;

import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;

/**
 * O encaixe da Central (D13, spec 11): as ferramentas {@code central_*}, os executores, a regra de em que conversa valem e o
 * turno em volta do laço ({@code central.iniciar_turno}/{@code encerrar_turno}). Só existe no PESSOAL: no ATENDIMENTO nenhum bean
 * implementa isto, como o {@code central = None} do Python.
 */
public interface CentralDoCerebro {

	/** Definições das ferramentas, no registro {@code central}. */
	List<JsonNode> ferramentas();

	/** Por nome da ferramenta. */
	Map<String, ExecutorDeFerramenta> executores();

	/** {@code central.conversa_permitida}: as central_* só valem onde isto for verdade. */
	boolean conversaPermitida(DadosDaConversa conversa);

	/** O que o laço segura entre {@code iniciarTurno} e {@code encerrarTurno}. */
	Object iniciarTurno(String mensagemId);

	void encerrarTurno(Object turno);
}
