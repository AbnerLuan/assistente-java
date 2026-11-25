package br.com.confirmia.assistente;

import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.base.teste.ClienteDoTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Base dos testes de integração: contexto Spring com o profile {@code test} (URLs externas no loopback) e o PostgreSQL do Testcontainers
 * (o banco compartilhado da JVM, com o schema do Flyway; quem escreve nele limpa antes, como a {@code TesteBase}).
 */
@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(ClienteDoTeste.class)
public abstract class TesteDeIntegracao {

	@DynamicPropertySource
	static void banco(DynamicPropertyRegistry registro) {
		PostgresDeTeste.propriedades(registro);
	}
}
