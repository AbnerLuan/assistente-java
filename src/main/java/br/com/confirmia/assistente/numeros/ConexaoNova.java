package br.com.confirmia.assistente.numeros;

/** A resposta do conectar-novo: o número criado e o QR da criação (ou {@code null}). */
public record ConexaoNova(NumeroSaida numero, QrCodigo qr) {
}
