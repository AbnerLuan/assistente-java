package br.com.confirmia.assistente.atendimento.retomada;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

/** Spec M, M3 com a chave da memória desligada (o padrão): o texto da retomada sai como foi escrito, byte a byte, com o {@code {nome}} literal. */
@TestPropertySource(properties = "assistente.retomada.ativo=true")
@Timeout(300)
class MemoriaNaRetomadaDesligadaTest extends BaseDaRetomada {

	@Test
	void cam3_1_com_a_chave_desligada_o_texto_sai_igual_ao_configurado() {
		String texto = "Oi, {nome}! { Nome } {interesse}";
		jdbc.sql("UPDATE retomada_config SET tentativas_json = ?::jsonb WHERE numero_id = ?")
				.params("[{\"apos_dias\":1,\"texto\":" + new tools.jackson.databind.json.JsonMapper().writeValueAsString(texto) + "}]", numA).update();
		retomavel(CLI);
		relogio.definir(LocalDateTime.of(2026, 10, 14, 12, 0));
		assertThat(laco.voltar()).isEqualTo(1);
		assertThat(textosEnviados()).containsExactly(texto);
	}
}
