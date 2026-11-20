package br.com.confirmia.assistente.webhook;

/** Bytes do áudio para texto (whatsapp.transcrever). O motor real é da spec 10; o padrão é indisponível. */
public interface Transcritor {

	String transcrever(byte[] audio);
}
