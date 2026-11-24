package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/** CA24.3: os prazos e a URL/chave do {@link CanalProperties} sem configuração e com valor configurado. */
class PrazosDoCanalTest {

	private static CanalProperties ligar(Map<String, Object> chaves) {
		return new Binder(new MapConfigurationPropertySource(chaves)).bindOrCreate("assistente", CanalProperties.class);
	}

	@Test
	void ca24_3_sem_configuracao_valem_15_30_13_e_10_segundos() {
		var p = ligar(Map.of());
		assertThat(p.canal().prazos().envio()).isEqualTo(Duration.ofSeconds(15));
		assertThat(p.canal().prazos().midia()).isEqualTo(Duration.ofSeconds(30));
		assertThat(p.canal().prazos().presenca()).isEqualTo(Duration.ofSeconds(13));
		assertThat(p.canal().prazos().instancias()).isEqualTo(Duration.ofSeconds(10));
		assertThat(p.evolutionUrl()).isEmpty();
		assertThat(p.evolutionKey()).isEmpty();
	}

	@Test
	void ca24_3_padrao_sem_contexto_tem_os_mesmos_prazos() {
		var sem = ligar(Map.of());
		var padrao = CanalProperties.padrao("http://127.0.0.1:1", "chave-falsa");
		assertThat(padrao.canal().prazos()).isEqualTo(sem.canal().prazos());
		assertThat(padrao.evolutionUrl()).isEqualTo("http://127.0.0.1:1");
		assertThat(padrao.evolutionKey()).isEqualTo("chave-falsa");
	}

	@Test
	void ca24_3_valor_configurado_vale() {
		var p = ligar(Map.of("assistente.evolution-url", "http://127.0.0.1:9", "assistente.evolution-key", "k-falsa",
				"assistente.canal.prazos.envio", "2s", "assistente.canal.prazos.midia", "3s",
				"assistente.canal.prazos.presenca", "4s", "assistente.canal.prazos.instancias", "500ms"));
		assertThat(p.evolutionUrl()).isEqualTo("http://127.0.0.1:9");
		assertThat(p.evolutionKey()).isEqualTo("k-falsa");
		assertThat(p.canal().prazos().envio()).isEqualTo(Duration.ofSeconds(2));
		assertThat(p.canal().prazos().midia()).isEqualTo(Duration.ofSeconds(3));
		assertThat(p.canal().prazos().presenca()).isEqualTo(Duration.ofSeconds(4));
		assertThat(p.canal().prazos().instancias()).isEqualTo(Duration.ofMillis(500));
	}

	@Test
	void ca24_3_configurar_um_prazo_nao_muda_os_outros() {
		var p = ligar(Map.of("assistente.canal.prazos.midia", "1m"));
		assertThat(p.canal().prazos().envio()).isEqualTo(Duration.ofSeconds(15));
		assertThat(p.canal().prazos().midia()).isEqualTo(Duration.ofMinutes(1));
		assertThat(p.canal().prazos().presenca()).isEqualTo(Duration.ofSeconds(13));
		assertThat(p.canal().prazos().instancias()).isEqualTo(Duration.ofSeconds(10));
	}
}
