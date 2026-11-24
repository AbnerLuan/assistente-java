package br.com.confirmia.assistente.numeros;

/** A resposta de /qr e /reconectar: {@code conectado}, {@code conectando} (com o QR, ou {@code null}) ou {@code desconectado}. */
public record QrSaida(String status, QrCodigo qr) {
}
