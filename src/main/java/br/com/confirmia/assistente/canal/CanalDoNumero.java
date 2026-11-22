package br.com.confirmia.assistente.canal;

import java.util.List;
import java.util.Map;
import java.util.Set;

import tools.jackson.databind.JsonNode;

/** O canal de envio de um número: cada conversa fala pela instância da Evolution do número dela (canal.py:115-129). */
public interface CanalDoNumero {

	/** O "digitando…" em andamento; fechar para o laço. */
	interface Digitando extends AutoCloseable {

		@Override
		void close();
	}

	/**
	 * Envia e grava o key.id em mensagem_enviada antes de voltar. Quem chama segura o lock da conversa (numero, jid): o eco
	 * deste envio só é avaliado depois do registro. Sem o lock, é erro de programação: lança {@link IllegalStateException}.
	 */
	Envio enviarTexto(String jid, String texto, Long conversaId);

	/** Igual, sem conferir o lock: só para quem tem motivo explícito para enviar sem ele. */
	Envio enviarTextoSemLock(String jid, String texto, Long conversaId);

	/** "Digitando…" na conversa enquanto o bloco roda. Falha da Evolution só vira log. */
	Digitando digitando(String jid);

	/** Falha da Evolution lança (quem chama trata); instância do outro perfil devolve byte[0] sem chamar. */
	byte[] baixarMidia(JsonNode key);

	/**
	 * Pergunta à Evolution quais telefones (só dígitos, com o 55) têm WhatsApp: telefone para o jid que ela devolve (resolve o nono
	 * dígito) ou {@code null}, na ordem pedida. Falha da Evolution lança (quem chama trata), e também a resposta que não é lista; a
	 * instância do outro perfil lança sem chamar.
	 */
	Map<String, String> verificarWhatsapp(List<String> telefones);

	/** JIDs com que o bot aparece, neste número, em menções e respostas. */
	Set<String> idsDoBot();
}
