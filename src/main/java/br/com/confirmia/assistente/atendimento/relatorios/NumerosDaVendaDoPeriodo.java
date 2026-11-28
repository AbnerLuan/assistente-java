package br.com.confirmia.assistente.atendimento.relatorios;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ProximosPassos;
import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores;
import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores.Periodo;
import br.com.confirmia.assistente.atendimento.relatorios.ConteudoDoRelatorio.Retomadas;
import br.com.confirmia.assistente.atendimento.retomada.NumerosDasRetomadas;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * A implementação real do {@link NumerosDaVenda} (spec R, D4): as retomadas de {@link NumerosDasRetomadas} e os próximos passos de {@link ProximosPassos}, do cliente do
 * contexto (o RLS filtra), só contagens. Cada bloco fica {@code null} com a chave da sua spec desligada ({@code assistente.retomada.ativo} e
 * {@code assistente.proximo-passo.ativo}), como o Início da P; sem o bloco de próximos passos, a conta em reais do R3 não existe (motivo {@code sem_proximo_passo}).
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.relatorios.ativo", havingValue = "true")
public class NumerosDaVendaDoPeriodo implements NumerosDaVenda {

	private final NumerosDasRetomadas retomadas;
	private final ProximosPassos proximosPassos;
	private final boolean retomadaAtiva;
	private final boolean proximoPassoAtivo;

	NumerosDaVendaDoPeriodo(NumerosDasRetomadas retomadas, ProximosPassos proximosPassos, @Value("${assistente.retomada.ativo:false}") boolean retomadaAtiva,
			@Value("${assistente.proximo-passo.ativo:false}") boolean proximoPassoAtivo) {
		this.retomadas = retomadas;
		this.proximosPassos = proximosPassos;
		this.retomadaAtiva = retomadaAtiva;
		this.proximoPassoAtivo = proximoPassoAtivo;
	}

	@Override
	public @Nullable Retomadas retomadas(Periodo periodo) {
		if (!retomadaAtiva) {
			return null;
		}
		var limites = PeriodoDosIndicadores.limites(periodo);
		var contagem = retomadas.contar(limites.inicio(), limites.fim());
		return new Retomadas(contagem.enviadas(), contagem.responderam());
	}

	@Override
	public ConteudoDoRelatorio.@Nullable ProximosPassos proximosPassos(Periodo periodo) {
		if (!proximoPassoAtivo) {
			return null;
		}
		var limites = PeriodoDosIndicadores.limites(periodo);
		var contagem = proximosPassos.contar(limites.inicio(), limites.fim());
		return new ConteudoDoRelatorio.ProximosPassos(contagem.preAgendados(), contagem.marcados());
	}
}
