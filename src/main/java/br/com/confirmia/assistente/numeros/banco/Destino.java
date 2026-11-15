package br.com.confirmia.assistente.numeros.banco;

/** destino_padrao de um número: AGENTE/SERVICO levam id; MODULO leva o nome do módulo. */
public record Destino(String tipo, Long id, String modulo) {
}
