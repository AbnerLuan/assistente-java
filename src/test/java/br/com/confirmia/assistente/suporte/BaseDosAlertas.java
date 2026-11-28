package br.com.confirmia.assistente.suporte;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.CarteiroFalso;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/**
 * Base dos testes dos alertas da equipe (spec Suporte, S4): a base do suporte com o carteiro falso no lugar do provedor de e-mail (nada sai pela rede), o e-mail da equipe
 * configurado e a Evolution falsa só para provar que nenhum caminho dos alertas a chama. A chave dos alertas é de cada teste.
 */
@TestPropertySource(properties = {"assistente.conta.email-da-equipe=equipe@exemplo.test", "assistente.email.segundo-plano=false"})
@Import(BaseDosAlertas.ConfigDoCarteiro.class)
abstract class BaseDosAlertas extends BaseDoSuporte {

	@TestConfiguration
	static class ConfigDoCarteiro {

		@Bean
		@Primary
		CarteiroFalso carteiroFalso() {
			return new CarteiroFalso();
		}
	}

	protected static final EvolutionFalsa EVOLUTION = EvolutionFalsa.compartilhada();

	@DynamicPropertySource
	static void evolutionNoLoopback(DynamicPropertyRegistry registro) {
		registro.add("assistente.evolution-url", EVOLUTION::url);
	}

	@Autowired
	protected CarteiroFalso carteiro;
	@Autowired
	protected FotografiaDosClientes fotografia;

	@BeforeEach
	void zerarOCarteiroEAEvolution() {
		carteiro.zerar();
		EVOLUTION.zerar();
	}

	protected FotografiaDosClientes.Volta voltar() {
		return ForaDoContexto.chamar(fotografia::voltar);
	}

	protected static String alertas(String coluna) {
		return naCamadaTexto("SELECT " + coluna + " FROM equipe.alerta_da_equipe");
	}

	protected static long linhasDeAlerta() {
		return Long.parseLong(naCamadaTexto("SELECT count(*) FROM equipe.alerta_da_equipe"));
	}
}
