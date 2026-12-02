package br.com.confirmia.assistente.agenda;

/**
 * O que só o atendimento sabe sobre quem pode receber a oferta agora (AG6, DG6.3 e DG6.4): contato bloqueado, ignorado ou "sem interesse" (pula) e os freios do número (janela, teto,
 * espaçamento: espera, para a oferta nunca segurar horário com mensagem parada).
 */
@FunctionalInterface
public interface FiltroDaOferta {

	enum Decisao {
		/** Pode receber a oferta agora. */
		PODE,
		/** Não recebe (contato bloqueado, ignorado, sem interesse, conversa de grupo): segue para a próxima. */
		PULAR,
		/** Poderia, mas o envio não sai agora (janela, teto, espaçamento): segue para a próxima e a vaga fica para a volta seguinte. */
		ESPERAR
	}

	Decisao decidir(Entrada entrada);

	/** Sem restrição: todas podem. */
	FiltroDaOferta TODOS = entrada -> Decisao.PODE;
}
