package br.com.confirmia.assistente.webhook;

/** Transcrição sem motor disponível: cai no mesmo caminho da transcrição que falha ("Não consegui entender o áudio"). */
public class TranscricaoIndisponivel extends RuntimeException {

	public TranscricaoIndisponivel() {
		super("transcrição de áudio indisponível nesta versão");
	}
}
