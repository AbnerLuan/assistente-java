package br.com.confirmia.assistente.webhook;

/** O Transcritor padrão: sem motor nesta versão. Cai no mesmo caminho do Whisper com falha (roteamento.py:505-506). */
public class TranscricaoIndisponivel extends RuntimeException {

	public TranscricaoIndisponivel() {
		super("transcrição de áudio indisponível nesta versão");
	}
}
