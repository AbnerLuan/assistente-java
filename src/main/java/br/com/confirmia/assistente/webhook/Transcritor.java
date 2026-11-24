package br.com.confirmia.assistente.webhook;

/** Bytes do áudio para texto. Qualquer falha lança; quem chama responde que não entendeu o áudio. Real: {@link TranscritorHttp}. */
public interface Transcritor {

	String transcrever(byte[] audio);
}
