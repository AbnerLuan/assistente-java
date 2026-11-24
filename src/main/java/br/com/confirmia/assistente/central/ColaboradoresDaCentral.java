package br.com.confirmia.assistente.central;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;

import br.com.confirmia.assistente.base.config.SoNoPerfil;
import br.com.confirmia.assistente.base.tempo.Monotonico;

/**
 * Os colaboradores das ferramentas da Central como beans (só no PESSOAL). Quem grava, conta e edita lê o turno por
 * {@link TurnosDaCentral#atualOuNovo}; o desfazer-último, por {@link TurnosDaCentral#atual} (sem turno, sem memória de desfazer).
 */
@Configuration(proxyBeanMethods = false)
@Conditional(SoNoPerfil.Pessoal.class)
class ColaboradoresDaCentral {

	@Bean
	GravacaoNaCentral gravacaoNaCentral(ClienteDaCentral cliente, TurnosDaCentral turnos) {
		return new GravacaoNaCentral(cliente, turnos::atualOuNovo);
	}

	@Bean
	DesfazerNaCentral desfazerNaCentral(ClienteDaCentral cliente, Monotonico monotonico, TurnosDaCentral turnos) {
		return new DesfazerNaCentral(cliente, monotonico, turnos::atual);
	}

	@Bean
	ConsultasDaCentral consultasDaCentral(ClienteDaCentral cliente) {
		return new ConsultasDaCentral(cliente);
	}

	@Bean
	PendenciasDaCentral pendenciasDaCentral(GravacaoNaCentral gravacao, ConsultasDaCentral consultas, ClienteDaCentral cliente,
			Clock relogio) {
		return new PendenciasDaCentral(gravacao, consultas, cliente, relogio);
	}

	@Bean
	ContasDaCentral contasDaCentral(GravacaoNaCentral gravacao, TurnosDaCentral turnos) {
		return new ContasDaCentral(gravacao, turnos::atualOuNovo);
	}

	@Bean
	EdicoesDaCentral edicoesDaCentral(GravacaoNaCentral gravacao, PendenciasDaCentral pendencias, TurnosDaCentral turnos) {
		return new EdicoesDaCentral(gravacao, pendencias, turnos::atualOuNovo);
	}

	@Bean
	InvestimentosDaCentral investimentosDaCentral(GravacaoNaCentral gravacao, ConsultasDaCentral consultas, TurnosDaCentral turnos) {
		return new InvestimentosDaCentral(gravacao, consultas, turnos::atualOuNovo);
	}
}
