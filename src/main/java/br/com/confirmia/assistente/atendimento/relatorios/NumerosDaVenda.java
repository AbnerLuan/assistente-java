package br.com.confirmia.assistente.atendimento.relatorios;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores.Periodo;
import br.com.confirmia.assistente.atendimento.relatorios.ConteudoDoRelatorio.ProximosPassos;
import br.com.confirmia.assistente.atendimento.relatorios.ConteudoDoRelatorio.Retomadas;

/**
 * Os números do bloco "atendimento que vende" (retomadas e próximos passos) que o relatório mostra (spec R, D4). Quem os calcula implementa esta interface como
 * componente; sem nenhum, o relatório sai com os dois blocos {@code null} (CAR.6) e a tela os esconde, como o Início faz. Só contagens: nunca contato nem procedimento.
 */
public interface NumerosDaVenda {

	/** As retomadas enviadas no período e as que o contato respondeu, ou {@code null} se a retomada não está disponível para o cliente. */
	@Nullable
	Retomadas retomadas(Periodo periodo);

	/** Os próximos passos do período, ou {@code null} se o recurso não está disponível para o cliente. */
	@Nullable
	ProximosPassos proximosPassos(Periodo periodo);
}
