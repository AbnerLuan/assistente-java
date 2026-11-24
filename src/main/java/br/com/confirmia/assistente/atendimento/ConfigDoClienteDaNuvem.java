package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import br.com.confirmia.assistente.agentes.ClienteAnthropic;
import br.com.confirmia.assistente.agentes.Espera;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.config.Segredos;

/**
 * A segunda instância do {@link ClienteAnthropic} (nuvem.py:577, spec 12b D4): timeout de 300 s por etapa (configurável só para os
 * testes), 10 s de conexão e <b>uma</b> retentativa, dentro do prazo total da chamada. A resposta sem {@code usage} vale (as
 * contagens são zero). Só existe no ATENDIMENTO; a do cérebro do PESSOAL não muda.
 */
@Configuration
@NoPerfilAtendimento
class ConfigDoClienteDaNuvem {

	@Bean
	ClienteAnthropic clienteDaNuvem(@Value("${assistente.anthropic.url:https://api.anthropic.com}") String url,
			@Value("${assistente.atendimento.nuvem.timeout:300s}") Duration timeout, Segredos segredos, Espera espera, Clock relogio,
			Environment ambiente) {
		return new ClienteAnthropic(url, timeout, Duration.ofSeconds(10), 1, false, segredos, espera, relogio, ambiente);
	}
}
