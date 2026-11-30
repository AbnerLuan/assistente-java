package br.com.confirmia.assistente.base.ia;

/**
 * A conexão que a pessoa vê de um número (spec U5 lote 2): {@code conectado}, {@code conectando} (só com o QR em leitura) ou
 * {@code desconectado}. Mora na base para o módulo do atendimento ler sem depender do módulo dos números (quem a implementa).
 */
public interface ConexaoDosNumeros {

	String conexao(long numeroId, String status);
}
