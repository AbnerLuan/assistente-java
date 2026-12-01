package br.com.confirmia.assistente.base.equipe.suporte;

import java.math.BigDecimal;

import org.jspecify.annotations.Nullable;

/**
 * A linha de {@code equipe.resumo_do_cliente} (spec Suporte, S1, D3): só números, estados e datas, nunca conteúdo de conversa, telefone nem nome de contato. As datas são o
 * texto que a borda do banco devolve (hora de parede no fuso da instalação). {@code calculadoEm} é a hora da última fotografia que deu certo e {@code erroEm}, a da última
 * que falhou (sem mensagem). {@code esperandoAgora} é "esperando a equipe" (a definição única de {@code EsperandoAEquipe}) e {@code semRespostaAgora}, "sem resposta agora" (outro indicador, spec U5 U9);
 * a coluna {@code sem_resposta_agora} é nula nas linhas anteriores à V42 até a próxima fotografia. {@code avisosMes} é um JSON {@code {tipo: {total, ultimo_em}}} só com números e datas (os avisos de limite do mês, S2).
 */
public record ResumoDoCliente(long clienteId, @Nullable String situacao, @Nullable String assinatura, @Nullable Integer numerosTotal,
		@Nullable Integer numerosConectados, @Nullable String numeroPiorStatus, @Nullable String numeroPiorStatusEm, @Nullable String ultimaRecebidaEm,
		@Nullable Integer falhas24h, @Nullable Integer esperandoAgora, @Nullable Integer semRespostaAgora,
		@Nullable BigDecimal custoIaMesUsd, @Nullable BigDecimal limiteCustoIaUsd,
		@Nullable Integer custoIaPercentual, @Nullable String inicioDoTeste, int minutosDeSuporteMes, String calculadoEm, long calculadoEmSegundos,
		@Nullable String erroEm, @Nullable String avisosMes) {

	/**
	 * O que se lê dentro do cliente (a parte do resumo que só o contexto dele sabe): contagens e datas. A situação, a assinatura e o início do teste são lidos na camada da
	 * equipe na hora de gravar.
	 */
	public record Medidas(int numerosTotal, int numerosConectados, @Nullable String numeroPiorStatus, @Nullable String numeroPiorStatusEm,
			@Nullable String ultimaRecebidaEm, int falhas24h, int esperandoAgora, int semRespostaAgora, BigDecimal custoIaMesUsd,
			@Nullable BigDecimal limiteCustoIaUsd,
			@Nullable Integer custoIaPercentual, String avisosMes) {
	}
}
