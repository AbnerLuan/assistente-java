package br.com.confirmia.assistente.conversas;

/**
 * Spec 18b (D11, CA18.15): o gancho de teste do POST /api/conversas. Quando ha um bean deste tipo, o cadastro o chama
 * dentro da transacao, depois de pedir o lock de escrita e ANTES do upsert (o ponto em que um webhook do mesmo jid
 * poderia gravar). Producao nao define nenhum.
 */
public interface GanchoDoCadastro {

	void aposALeitura(long numeroId, String jid);
}
