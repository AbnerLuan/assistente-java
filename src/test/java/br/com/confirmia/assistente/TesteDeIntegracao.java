package br.com.confirmia.assistente;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** Base dos testes de integração: contexto Spring com o profile {@code test} (URLs externas no loopback). */
@SpringBootTest
@ActiveProfiles("test")
public abstract class TesteDeIntegracao {
}
