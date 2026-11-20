package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA12.11 (integração pelo webhook): quando a IA deve ser pedida (estado.py:223-246). Só grava o responder_em: ninguém o
 * consome na 12a (o agendador é da 12b), e nenhum pedido sai (a Anthropic falsa é sentinela, conferida pela base).
 */
@Timeout(180)
class QuandoPedirTest extends BaseDoAtendimento {

	private String responderEm(long numeroId, String jid) {
		Long c = conversaId(numeroId, jid);
		return c == null ? null : (String) linhaDe(c).get("responder_em");
	}

	private void cliente(String instancia, String jid, String texto, long numeroId, int n) {
		postar(instancia, msg(jid).texto(texto));
		esperarMensagens(numeroId, jid, n);
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_1 / test_modos_responder_em_unidade (pelo webhook)
	@ParameterizedTest
	@ValueSource(strings = { "sombra", "ia_primeiro" })
	void ca12_11_sombra_e_ia_primeiro_agendam_agora_mais_8_e_a_segunda_mensagem_empurra(String modo) {
		config(numA, "modo", modo, "agrupamento_s", 8, "carencia_s", 120);
		cliente("atend-a", CLI, "primeira", numA, 1);
		assertThat(responderEm(numA, CLI)).isEqualTo("2026-10-12T10:00:08");
		relogio.avancar(Duration.ofSeconds(5));
		cliente("atend-a", CLI, "segunda", numA, 2);
		assertThat(responderEm(numA, CLI)).isEqualTo("2026-10-12T10:00:13");
	}

	@Test
	void ca12_11_desligado_nao_agenda_nada() {
		cliente("atend-a", CLI, "oi", numA, 1);
		assertThat(responderEm(numA, CLI)).isNull();
		assertThat(configs.config(numA)).isNotNull();
	}

	// port: test_spec06_ia_respondendo.py::test_humano_primeiro_mensagens_seguidas_nao_renovam_a_carencia
	@Test
	void ca12_11_humano_primeiro_a_carencia_conta_da_primeira_e_as_seguintes_dao_o_max() {
		config(numA, "modo", "humano_primeiro", "agrupamento_s", 8, "carencia_s", 120);
		cliente("atend-a", CLI, "primeira", numA, 1);
		String primeiro = responderEm(numA, CLI);
		assertThat(primeiro).isEqualTo("2026-10-12T10:02:00");
		relogio.avancar(Duration.ofSeconds(100));
		cliente("atend-a", CLI, "segunda", numA, 2);
		assertThat(responderEm(numA, CLI)).as("max(responder_em, agora + 8) = continua o da carência").isEqualTo(primeiro);
		relogio.avancar(Duration.ofSeconds(15));
		cliente("atend-a", CLI, "terceira", numA, 3);
		assertThat(responderEm(numA, CLI)).as("agora + agrupamento passou do prazo").isEqualTo("2026-10-12T10:02:03");
	}

	@Test
	void ca12_11_humano_primeiro_com_carencia_menor_que_o_agrupamento_vale_o_agrupamento() {
		config(numA, "modo", "humano_primeiro", "agrupamento_s", 8, "carencia_s", 3);
		cliente("atend-a", CLI, "oi", numA, 1);
		assertThat(responderEm(numA, CLI)).isEqualTo("2026-10-12T10:00:08");
	}

	// port: test_spec06_ia_respondendo.py::test_humano_primeiro_carencia_conta_de_novo_depois_do_humano
	@Test
	void ca12_11_humano_primeiro_a_passagem_para_humano_zera_e_a_carencia_conta_de_novo_depois_da_volta() {
		config(numA, "modo", "humano_primeiro", "agrupamento_s", 8, "carencia_s", 120);
		cliente("atend-a", CLI, "primeira", numA, 1);
		atendenteDiz("já vi");
		esperarMensagens(numA, CLI, 2);
		long c = conversaId(numA, CLI);
		assertThat(linhaDe(c).get("responder_em")).as("passar para humano num modo real zera").isNull();
		estado.mudarEstado(c, "ia", "painel");
		relogio.avancar(Duration.ofMinutes(10));
		cliente("atend-a", CLI, "outra", numA, 3);
		assertThat(responderEm(numA, CLI)).isEqualTo("2026-10-12T10:12:00");
	}

	// port: test_spec05_endpoint_sombra / test_qa_spec05_horario (so_fora_do_horario pelo Clock)
	@Test
	void ca12_11_so_fora_do_horario_nada_dentro_e_agora_mais_8_fora() {
		config(numA, "modo", "so_fora_do_horario", "horario_json", "{\"seg\":[[\"08:00\",\"18:00\"]]}", "fuso", "America/Sao_Paulo");
		// segunda 2026-10-12 10:00 SP: dentro
		cliente("atend-a", CLI, "dentro", numA, 1);
		assertThat(responderEm(numA, CLI)).isNull();
		relogio.definir(LocalDateTime.of(2026, 10, 12, 18, 0, 0));
		cliente("atend-a", CLI, "fora", numA, 2);
		assertThat(responderEm(numA, CLI)).isEqualTo("2026-10-12T18:00:08");
	}

	@Test
	void ca12_11_so_fora_do_horario_com_horario_vazio_e_sempre_fora() {
		config(numA, "modo", "so_fora_do_horario");
		cliente("atend-a", CLI, "oi", numA, 1);
		assertThat(responderEm(numA, CLI)).isEqualTo("2026-10-12T10:00:08");
	}

	// port: test_spec06_ia_respondendo.py::test_modos_reais_com_estado_humano_nao_agendam / test_ca06_10_silenciada_nunca_recebe
	@ParameterizedTest
	@ValueSource(strings = { "ia_primeiro", "humano_primeiro", "so_fora_do_horario" })
	void ca12_11_nos_modos_reais_so_com_estado_ia(String modo) {
		config(numA, "modo", modo);
		long humano = semearConversa(numA, CLI, "Maria", "humano");
		long silenciada = semearConversa(numA, CLI2, "Pedro", "silenciada");
		cliente("atend-a", CLI, "oi", numA, 1);
		cliente("atend-a", CLI2, "oi", numA, 1);
		assertThat(linhaDe(humano).get("responder_em")).isNull();
		assertThat(linhaDe(silenciada).get("responder_em")).isNull();
	}

	@Test
	void ca12_11_o_sombra_ignora_o_estado_menos_silenciada() {
		config(numA, "modo", "sombra");
		long humano = semearConversa(numA, CLI, "Maria", "humano");
		long silenciada = semearConversa(numA, CLI2, "Pedro", "silenciada");
		cliente("atend-a", CLI, "oi", numA, 1);
		cliente("atend-a", CLI2, "oi", numA, 1);
		assertThat(linhaDe(humano).get("responder_em")).isEqualTo("2026-10-12T10:00:08");
		assertThat(linhaDe(silenciada).get("responder_em")).isNull();
	}

	// port: test_spec06_ia_respondendo.py::test_devolver_a_ia_no_sombra_mantem_o_agendado
	@Test
	void ca12_11_mensagem_do_atendente_e_ecos_nao_agendam_nada() {
		config(numA, "modo", "ia_primeiro");
		atendenteDiz("primeiro o atendente");
		esperarMensagens(numA, CLI, 1);
		assertThat(responderEm(numA, CLI)).isNull();
	}

	@Test
	void ca12_11_imagem_e_audio_do_cliente_tambem_agendam() {
		config(numA, "modo", "ia_primeiro");
		postar("atend-a", msg(CLI).imagem("foto", "image/png"));
		esperarMensagens(numA, CLI, 1);
		assertThat(responderEm(numA, CLI)).isEqualTo("2026-10-12T10:00:08");
		postar("atend-a", msg(CLI2).audio(500));
		esperarMensagens(numA, CLI2, 1);
		assertThat(responderEm(numA, CLI2)).isEqualTo("2026-10-12T10:00:08");
	}

	// ---- sem provedor ----

	// port: test_spec05_endpoint_sombra.py (aviso sem endpoint, uma vez por número por hora)
	@Test
	void ca12_11_sem_provedor_nada_e_agendado_e_o_aviso_sai_uma_vez_por_numero_por_hora() {
		empresa.configurado = false;
		config(numA, "modo", "sombra");
		config(numB, "modo", "ia_primeiro");
		String texto = "em modo sombra, mas o endpoint da empresa não está configurado (ATENDIMENTO_LLM_URL): nenhum pedido é feito";
		cliente("atend-a", CLI, "um", numA, 1);
		cliente("atend-a", CLI, "dois", numA, 2);
		assertThat(responderEm(numA, CLI)).isNull();
		assertThat(log.quantos("WARNING", "Atendimento: número " + numA + " " + texto)).as(log.tudo()).isEqualTo(1);
		cliente("atend-b", CLI, "do B", numB, 1);
		assertThat(responderEm(numB, CLI)).isNull();
		assertThat(log.quantos("WARNING", "Atendimento: número " + numB + " " + texto)).as("por número").isEqualTo(1);
		relogio.avancar(Duration.ofSeconds(3599));
		cliente("atend-a", CLI, "três", numA, 3);
		assertThat(log.quantos("WARNING", "Atendimento: número " + numA + " " + texto)).as("3599 s: ainda não").isEqualTo(1);
		relogio.avancar(Duration.ofSeconds(1));
		cliente("atend-a", CLI, "quatro", numA, 4);
		assertThat(log.quantos("WARNING", "Atendimento: número " + numA + " " + texto)).as("3600 s: de novo").isEqualTo(2);
		assertThat(log.quantos("WARNING", "Atendimento: número " + numB + " " + texto)).isEqualTo(1);
	}

	@Test
	void ca12_11_desligado_sem_provedor_nao_avisa() {
		empresa.configurado = false;
		cliente("atend-a", CLI, "oi", numA, 1);
		assertThat(log.tem("WARNING", "nenhum pedido é feito")).isFalse();
	}

	@Test
	void ca12_11_o_aviso_nao_leva_telefone_nome_nem_texto_do_cliente() {
		empresa.configurado = false;
		config(numA, "modo", "sombra");
		postar("atend-a", msg(CLI).texto("TEXTO-SECRETO").push("Nome Secreto"));
		esperarMensagens(numA, CLI, 1);
		assertThat(log.tudo()).doesNotContain("TEXTO-SECRETO").doesNotContain("Nome Secreto").doesNotContain(CLI_TEL);
	}

	@Test
	void ca12_11_com_a_empresa_configurada_depois_o_agendamento_volta_sem_precisar_de_reinicio() {
		empresa.configurado = false;
		config(numA, "modo", "ia_primeiro");
		cliente("atend-a", CLI, "um", numA, 1);
		assertThat(responderEm(numA, CLI)).isNull();
		empresa.configurado = true;
		cliente("atend-a", CLI, "dois", numA, 2);
		assertThat(responderEm(numA, CLI)).isEqualTo("2026-10-12T10:00:08");
	}
}
