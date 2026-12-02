package br.com.confirmia.assistente.canal;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/** O canal de envio de um número: cada conversa fala pela instância da Evolution do número dela. */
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

	/**
	 * Igual, citando uma mensagem (o {@code quoted} do {@code sendText} da Evolution; a resposta da equipe no grupo cita o comando, AG7 DG7.6). Sem citação, é o envio comum. O padrão ignora a citação (quem não
	 * sabe citar envia sem); o canal da Evolution a leva.
	 */
	default Envio enviarTexto(String jid, String texto, Long conversaId, @Nullable Citacao citando) {
		return enviarTexto(jid, texto, conversaId);
	}

	/** A mensagem citada: o id dela, quem a escreveu no grupo (o {@code key.participant}, só em memória) e o texto (para a prévia da citação; nunca é gravado). */
	record Citacao(String waMsgId, @Nullable String participante, @Nullable String texto) {
	}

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
