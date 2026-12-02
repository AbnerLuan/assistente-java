package br.com.confirmia.assistente.agenda;

/** A configuração da agenda (sem rota na AG1): agenda, recursos, serviços e o apontamento dos números. Erros de campo: {@link ErrosDeValidacao}. */
public interface ConfiguracaoDaAgenda {

	/** Cria, se faltar, a agenda padrão do cliente (idempotente; DA5). */
	void garantirPadrao();

	Agenda salvarAgenda(Agenda agenda);

	Recurso salvarRecurso(Recurso recurso);

	Servico salvarServico(Servico servico);

	/** Exige pelo menos um serviço ativo e um expediente com alguma faixa. */
	void ativar(long agendaId);

	void desativar(long agendaId);

	void apontarNumero(long numeroId, long agendaId);
}
