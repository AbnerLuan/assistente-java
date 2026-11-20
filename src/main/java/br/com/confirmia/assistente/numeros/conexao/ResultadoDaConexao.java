package br.com.confirmia.assistente.numeros.conexao;

/** O que {@link MaquinaDeConexao#iniciarConexao} devolve: "open", "connecting" ou "close", com o QR conhecido (ou null). */
public record ResultadoDaConexao(String estado, String qr) {
}
