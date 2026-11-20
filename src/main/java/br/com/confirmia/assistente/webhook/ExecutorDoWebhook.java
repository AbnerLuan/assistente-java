package br.com.confirmia.assistente.webhook;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Onde o processamento do webhook roda depois da resposta (spec 03, D3): uma thread virtual por evento, para
 * esperar o lock da conversa e o banco sem ocupar thread de plataforma. Ao desligar, interrompe o que sobrar.
 */
@Configuration
class ExecutorDoWebhook {

	@Bean(destroyMethod = "shutdownNow")
	ExecutorService threadsDoWebhook() {
		return Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("webhook-", 0).factory());
	}

	@Bean
	FilaDaConversa filaDaConversa(@org.springframework.beans.factory.annotation.Qualifier("threadsDoWebhook") ExecutorService threads) {
		return new FilaDaConversa(threads);
	}
}
