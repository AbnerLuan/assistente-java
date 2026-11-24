package br.com.confirmia.assistente.agentes;

import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;

/**
 * O encaixe da Central: as ferramentas {@code central_*}, os executores, a regra de em que conversa valem e o turno em volta do
 * laço. Só existe no PESSOAL (a implementação é {@code central.FerramentasDaCentral}): no ATENDIMENTO nenhum bean implementa isto
 * e o laço segue sem Central.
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
