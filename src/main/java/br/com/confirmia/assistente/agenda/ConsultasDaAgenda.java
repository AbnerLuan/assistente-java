package br.com.confirmia.assistente.agenda;

/** As leituras da agenda (spec AG2): a AG3 em diante só as estendem. Recusam com {@code agenda_desligada} se o portão está fechado. */
public interface ConsultasDaAgenda {

	/** A configuração da agenda do cliente (a criada pelo padrão; sem ela, a de menor id). {@code nao_encontrado} se o cliente não tem agenda. */
	VisaoDaConfiguracao configuracao();
}
