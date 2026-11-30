package br.com.confirmia.assistente.atendimento.memoria;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * A memória do contato (spec M): {@code assistente.memoria-do-contato.*}. A chave {@code ativo} vem desligada: com ela desligada nada é extraído, gravado nem lido, o {@code system} do
 * pedido à IA é o de sempre, byte a byte, e as rotas só leem e apagam (apagar nunca é bloqueado).
 *
 * @param ativo a chave geral (padrão desligada; ligar só depois da política de privacidade atualizada)
 * @param silencioMin minutos sem mensagem nova na conversa para a extração rodar (D4)
 * @param modelo o modelo barato que extrai
 */
@ConfigurationProperties("assistente.memoria-do-contato")
public record PropriedadesDaMemoria(@DefaultValue("false") boolean ativo, @DefaultValue("30") int silencioMin,
		@DefaultValue("claude-haiku-4-5") String modelo) {

	/** Até quantos fatos por contato (D3). */
	public static final int MAXIMO_DE_FATOS = 15;
	/** O "sobre a pessoa" e o resumo (D3; o CHECK da tabela). */
	public static final int MAXIMO_DO_TEXTO = 600;

	public PropriedadesDaMemoria {
		if (silencioMin < 1) {
			throw new IllegalArgumentException("assistente.memoria-do-contato.silencio-min precisa ser positivo");
		}
	}
}
