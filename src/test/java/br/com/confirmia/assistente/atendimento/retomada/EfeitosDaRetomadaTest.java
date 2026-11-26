package br.com.confirmia.assistente.atendimento.retomada;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.TestPropertySource;

/**
 * O que a retomada faz na conversa ao enviar (garantias 6 e 8 e o resto do atendimento): o texto sai exato, a mensagem fica como {@code atendente} sem
 * mudar o estado, o eco da Evolution não a toma por um humano, um humano que assume para a retomada, e a Evolution fora do ar (resposta inválida, 404,
 * conexão cortada) nunca derruba a volta nem reenvia.
 */
@TestPropertySource(properties = "assistente.retomada.ativo=true")
@Timeout(300)
class EfeitosDaRetomadaTest extends BaseDaRetomada {

	private static final LocalDateTime QUARTA_12H = LocalDateTime.of(2026, 10, 14, 12, 0);

	@Test
	void vr_o_texto_sai_exatamente_como_configurado_com_emoji_quebra_de_linha_e_simbolos() {
		String texto = "Oi, Maria! 😀\nAinda temos horário nesta semana.\nR$ 1.200,00 & <b>desconto</b> 100% ✨";
		jdbc.sql("UPDATE retomada_config SET tentativas_json = ?::jsonb WHERE numero_id = ?")
				.params("[{\"apos_dias\":1,\"texto\":" + new tools.jackson.databind.json.JsonMapper().writeValueAsString(texto) + "}]", numA).update();
		retomavel(CLI);
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isEqualTo(1);
		assertThat(textosEnviados()).containsExactly(texto);
	}

	@Test
	void vr_a_mensagem_fica_como_atendente_com_evento_o_estado_continua_ia_e_nao_conta_como_humano() {
		long c = retomavel(CLI);
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isEqualTo(1);
		var mensagens = mensagensDe(numA, CLI);
		assertThat(mensagens.getLast().get("papel")).isEqualTo("atendente");
		assertThat(mensagens.getLast().get("wa_msg_id")).isNotNull();
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
		assertThat(linhaDe(c).get("ultimo_humano_em")).isNull();
		assertThat(jdbc.sql("SELECT dados_json::text FROM atendimento_evento WHERE conversa_id = ? AND tipo = 'retomada_enviada'").param(c).query(String.class)
				.single()).contains("\"tentativa\"");
		assertThat(doBanco("SELECT wa_msg_id FROM retomada_envio")).isEqualTo(mensagens.getLast().get("wa_msg_id"));
	}

	@Test
	void vr_o_eco_da_evolution_da_propria_retomada_nao_e_tomado_por_humano_nem_gravado_de_novo() {
		retomavel(CLI);
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isEqualTo(1);
		String idDoEnvio = jdbc.sql("SELECT wa_msg_id FROM mensagem_enviada").query(String.class).single();
		int antes = mensagensDe(numA, CLI).size();
		postar("atend-a", msg(CLI, idDoEnvio).deMim().texto(textosEnviados().getFirst()));
		assentar();
		assertThat(estadoDe(numA, CLI)).as("o eco do bot não é um humano").isEqualTo("ia");
		assertThat(mensagensDe(numA, CLI)).hasSize(antes);
	}

	@Test
	void vr_um_humano_que_digita_no_celular_assume_e_a_retomada_para() {
		retomavel(CLI);
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isEqualTo(1);
		relogio.avancar(Duration.ofMinutes(10));
		atendente("Oi, aqui é a Ju, vou te ajudar pessoalmente");
		assentar();
		var saidas = andarPor(grade(relogio(), relogio().plusDays(10), Duration.ofHours(4)));
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		assertThat(saidas).as("com um humano na conversa nenhuma retomada sai").isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "nao_json", "sem_key_id", "key_vazio", "404", "400", "500", "recusada", "302" })
	void vr_resposta_estranha_da_evolution_nunca_derruba_a_volta_e_a_tentativa_nunca_e_reenviada(String modo) {
		retomavel(CLI);
		evo.falhar("sendtext", modo);
		relogio.definir(QUARTA_12H);
		laco.voltar();
		assertThat(reservas("enviada") + reservas("falhou") + reservas("incerta")).as(modo).isEqualTo(1);
		assertThat(reservas("enviando")).as("nunca fica enviando depois de uma volta normal: " + modo).isZero();
		int tentativas = evo.chamadas("sendtext").size();
		evo.curar("sendtext");
		var saidas = andarPor(grade(QUARTA_12H.plusMinutes(1), QUARTA_12H.plusHours(5), Duration.ofMinutes(30)));
		assertThat(saidas).as(modo + ": a mesma tentativa não é refeita").isEmpty();
		assertThat(evo.chamadas("sendtext")).hasSize(tentativas);
	}

	@Test
	void vr_com_a_evolution_lenta_o_envio_continua_uma_vez_so_e_a_reserva_fecha_como_enviada() {
		evo.atrasar("sendtext", 400);
		retomavel(CLI);
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isEqualTo(1);
		assertThat(reservas("enviada")).isEqualTo(1);
		assertThat(envios()).hasSize(1);
	}
}
