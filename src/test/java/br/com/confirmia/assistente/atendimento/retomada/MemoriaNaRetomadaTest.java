package br.com.confirmia.assistente.atendimento.retomada;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.atendimento.memoria.MemoriaDoContato;

/**
 * Spec M, M3 (CAM3.1): o {@code {nome}} do texto da retomada vira o nome preferido do contato e, na falta, o primeiro nome dele no WhatsApp; sem nome o {@code {nome}} some com a
 * vírgula antes; com a memória do número desligada só vale o nome do WhatsApp. A Evolution é a falsa do loopback (nada real).
 */
@TestPropertySource(properties = {"assistente.retomada.ativo=true", "assistente.memoria-do-contato.ativo=true"})
@Timeout(300)
class MemoriaNaRetomadaTest extends BaseDaRetomada {

	private static final LocalDateTime QUARTA_12H = LocalDateTime.of(2026, 10, 14, 12, 0);

	@Autowired
	private MemoriaDoContato memoria;

	private void texto(String texto) {
		jdbc.sql("UPDATE retomada_config SET tentativas_json = ?::jsonb WHERE numero_id = ?")
				.params("[{\"apos_dias\":1,\"texto\":" + new tools.jackson.databind.json.JsonMapper().writeValueAsString(texto) + "}]", numA).update();
	}

	@Test
	void cam3_1_o_nome_preferido_entra_no_texto_da_retomada() {
		texto("Oi, {nome}! Ainda quer marcar a avaliação?");
		long c = retomavel(CLI);
		memoria.definirLembrar(numA, true);
		memoria.editarContato(c, "Aninha", null, null);
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isEqualTo(1);
		assertThat(textosEnviados()).containsExactly("Oi, Aninha! Ainda quer marcar a avaliação?");
	}

	@Test
	void cam3_1_sem_nome_preferido_vale_o_primeiro_nome_do_whatsapp_e_sem_nome_nenhum_o_nome_some() {
		texto("Oi, {Nome}! Ainda quer marcar?");
		retomavel(CLI);
		memoria.definirLembrar(numA, true);
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isEqualTo(1);
		assertThat(textosEnviados()).containsExactly("Oi, Maria! Ainda quer marcar?");
	}

	@Test
	void cam3_1_com_a_memoria_do_numero_desligada_o_nome_preferido_nao_vale() {
		texto("Oi, { nome }!");
		long c = retomavel(CLI);
		memoria.definirLembrar(numA, true);
		memoria.editarContato(c, "Aninha", null, null);
		memoria.definirLembrar(numA, false);
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isEqualTo(1);
		assertThat(textosEnviados()).containsExactly("Oi, Maria!");
	}

	@Test
	void cam3_1_sem_nome_nenhum_o_nome_some_com_a_virgula_sem_engolir_a_quebra_de_linha() {
		texto("Oi, {nome}!\nTemos horário.");
		long c = retomavel(CLI);
		jdbc.sql("UPDATE conversa SET apelido = NULL WHERE id = ?").param(c).update();
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isEqualTo(1);
		assertThat(textosEnviados()).containsExactly("Oi!\nTemos horário.");
	}

	@Test
	void cam3_1_texto_so_com_o_nome_e_sem_nome_nao_e_enviado() {
		texto("{nome}");
		long c = retomavel(CLI);
		jdbc.sql("UPDATE conversa SET apelido = NULL WHERE id = ?").param(c).update();
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isZero();
		assertThat(textosEnviados()).isEmpty();
		assertThat(reservas()).isZero();
	}
}
