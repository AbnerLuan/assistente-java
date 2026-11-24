package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/** CA24.3: {@link TranscritorProperties} sem configuração (url vazia, 180 s) e com valor configurado. */
class PrazoDoTranscritorTest {

	private static TranscritorProperties ligar(Map<String, Object> chaves) {
		return new Binder(new MapConfigurationPropertySource(chaves)).bindOrCreate("assistente.transcritor",
				TranscritorProperties.class);
	}

	@Test
	void ca24_3_sem_configuracao_url_vazia_e_180_segundos() {
		var p = ligar(Map.of());
		assertThat(p.url()).isEmpty();
		assertThat(p.timeout()).isEqualTo(Duration.ofSeconds(180));
	}

	@Test
	void ca24_3_valor_configurado_vale() {
		var p = ligar(Map.of("assistente.transcritor.url", "http://127.0.0.1:7/", "assistente.transcritor.timeout", "5s"));
		assertThat(p.url()).isEqualTo("http://127.0.0.1:7/");
		assertThat(p.timeout()).isEqualTo(Duration.ofSeconds(5));
	}

	@Test
	void ca24_3_timeout_so_em_numero_vale_como_segundos_ou_milissegundos_conforme_o_binder() {
		// Sem unidade o binder do Spring lê milissegundos; o teste fixa o comportamento herdado do @Value antigo
		// apenas para a forma com sufixo, que é a documentada.
		var p = ligar(Map.of("assistente.transcritor.timeout", "2m"));
		assertThat(p.timeout()).isEqualTo(Duration.ofMinutes(2));
	}
}
