package br.com.confirmia.assistente.atendimento.relatorios;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.relatorios.infra.RepositorioDaConfigDoRelatorio;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/** O valor médio de uma avaliação do cliente do contexto (spec R, R3, D8): o que a clínica informa para a conta em reais. */
@Component
@NoPerfilAtendimento
@ConditionalOnExpression("${assistente.relatorios.ativo:false} and ${assistente.relatorios.conta-em-reais.ativo:false}")
public class ConfigDoRelatorio {

	/** 1 a 10.000.000 centavos (R$ 0,01 a R$ 100.000,00): o mesmo CHECK da V26. */
	public static final long MINIMO_CENTAVOS = 1;
	public static final long TETO_CENTAVOS = 10_000_000;

	private final RepositorioDaConfigDoRelatorio repositorio;
	private final Clock relogio;

	ConfigDoRelatorio(RepositorioDaConfigDoRelatorio repositorio, Clock relogio) {
		this.repositorio = repositorio;
		this.relogio = relogio;
	}

	public Optional<Long> valorMedioCentavos() {
		return repositorio.valorMedioCentavos();
	}

	public void gravar(long valorMedioCentavos, String por) {
		repositorio.gravar(valorMedioCentavos, OffsetDateTime.now(relogio), por);
	}
}
