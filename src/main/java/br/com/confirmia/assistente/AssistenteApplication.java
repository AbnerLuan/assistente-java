package br.com.confirmia.assistente;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.servlet.autoconfigure.MultipartAutoConfiguration;

/**
 * Nenhuma rota usa upload: o multipart fica desligado em código (e não por propriedade, que o application.properties
 * de teste substituiria). Sem o MultipartResolver o DispatcherServlet não toca o corpo, e o Tomcat só lê parts se
 * alguém pedir; o webhook lê o corpo cru, com qualquer Content-Type, como o Starlette (CA03.2).
 */
@SpringBootApplication(exclude = MultipartAutoConfiguration.class)
public class AssistenteApplication {

	public static void main(String[] args) {
		SpringApplication.run(AssistenteApplication.class, args);
	}

}
