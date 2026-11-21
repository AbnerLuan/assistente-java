package br.com.confirmia.assistente.conversas;

/**
 * STUB da spec 18b (D11, CA18.15): o gancho de teste do POST /api/conversas. Quando ha um bean deste tipo, o cadastro o chama
 * DEPOIS de ler se a conversa ja existe e ANTES do upsert, dentro da mesma transacao (o ponto em que um webhook do mesmo jid
 * poderia gravar). Producao nao define nenhum.
 */
public interface GanchoDoCadastro {

	void aposALeitura(long numeroId, String jid);
}
