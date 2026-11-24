package br.com.confirmia.assistente.base.teste;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import br.com.confirmia.assistente.base.rede.ResolvedorDeNomes;

/**
 * Troca o {@link ResolvedorDeNomes} da aplicação pelo {@link ResolvedorPorTabela} (D7 da spec 05): nenhum teste de
 * integração que use esta configuração resolve nome pela rede. Importe com {@code @Import(ConfigDoResolvedor.class)} e
 * injete o {@link ResolvedorPorTabela} para montar a tabela.
 */
@TestConfiguration
public class ConfigDoResolvedor {

	@Bean
	@Primary
	ResolvedorPorTabela resolvedorPorTabela() {
		return new ResolvedorPorTabela();
	}
}
