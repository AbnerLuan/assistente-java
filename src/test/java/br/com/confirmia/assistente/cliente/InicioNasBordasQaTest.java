package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * QA adversarial do Início (spec P, D7, CAP.4): o número "atendidas com a clínica fechada" nas bordas do horário (08:00 entra, 12:00 sai), com fuso do número, feriado, sábado e
 * domingo, rodada sem resposta, borda da janela de 7 dias; isolamento entre clientes (A nunca conta B e B nunca conta A); nunca dólar (D9). Relógio fixo: quinta 15/10/2026 14:30.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class InicioNasBordasQaTest extends BaseDoPainelDoCliente {

	private static final String JID = "55429999900%02d@s.whatsapp.net";
	private String tokenDeB;
	private int sequencia;

	@BeforeEach
	void cenario() {
		tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoesDoCliente());
		numeroDoCliente(2, 201, "atend-b1", "conectado");
	}

	private void conversa(String quando) {
		sequencia++;
		conversaComResposta(2, 300 + sequencia, 201, String.format(JID, sequencia), quando, 1);
	}

	private JsonNode inicio(String dias) {
		var r = obterFora("/api/cliente/inicio?dias=" + dias, tokenDeB);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	private static void horarioDeB(String json, String fuso) {
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"UPDATE atendimento_config SET horario_json = '" + json + "', fuso = '" + fuso + "' WHERE numero_id = 201");
	}

	@Test
	void cap4_bordas_do_horario_oito_entra_e_meio_dia_sai() {
		conversa("2026-10-14T07:59:59");
		conversa("2026-10-14T08:00:00");
		conversa("2026-10-14T11:59:59");
		conversa("2026-10-14T12:00:00");
		var inicio = inicio("7");
		assertThat(inicio.get("atendidas").asLong()).isEqualTo(4);
		assertThat(inicio.get("fora_do_horario").asLong()).as("07:59:59 e 12:00:00 estão fechados").isEqualTo(2);
	}

	@Test
	void cap4_sabado_e_domingo_sao_fora_do_horario_e_sexta_dentro() {
		conversa("2026-10-09T09:00:00"); // sexta, dentro
		conversa("2026-10-10T09:00:00"); // sábado
		conversa("2026-10-11T09:00:00"); // domingo
		var inicio = inicio("7");
		assertThat(inicio.get("atendidas").asLong()).isEqualTo(3);
		assertThat(inicio.get("fora_do_horario").asLong()).isEqualTo(2);
	}

	@Test
	void cap4_feriado_da_configuracao_conta_como_fechado_o_dia_inteiro() {
		horarioDeB(HORARIO.substring(0, HORARIO.length() - 1) + ",\"feriados\":[\"2026-10-14\"]}", "America/Sao_Paulo");
		conversa("2026-10-13T09:00:00"); // terça, aberto
		conversa("2026-10-14T09:00:00"); // quarta, feriado
		var inicio = inicio("7");
		assertThat(inicio.get("atendidas").asLong()).isEqualTo(2);
		assertThat(inicio.get("fora_do_horario").asLong()).isEqualTo(1);
	}

	@Test
	void cap4_o_fuso_do_numero_decide_nao_o_do_servidor() {
		horarioDeB(HORARIO, "America/Manaus"); // uma hora atrás de Brasília
		conversa("2026-10-14T12:30:00"); // 11:30 em Manaus: aberto
		conversa("2026-10-14T08:30:00"); // 07:30 em Manaus: fechado
		var inicio = inicio("7");
		assertThat(inicio.get("atendidas").asLong()).isEqualTo(2);
		assertThat(inicio.get("fora_do_horario").asLong()).as("12:30 de Brasília ainda é horário de Manaus; 08:30 de Brasília não é").isEqualTo(1);
	}

	@Test
	void cap4_rodada_sem_resposta_fora_do_horario_nao_e_cliente_atendido() {
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, criada_em) VALUES (390, 201, '5542999990090@s.whatsapp.net', 'Contato 390', 'individual', '2026-10-14T21:00:00')",
				"INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (390, 'ia', now())",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (390, '5542999990090@s.whatsapp.net', 'user', 'oi', '2026-10-14T21:00:00')");
		var inicio = inicio("7");
		assertThat(inicio.get("fora_do_horario").asLong()).as("ninguém respondeu: não é atendido").isZero();
	}

	@Test
	void cap4_a_borda_da_janela_de_7_dias_a_meia_noite_do_primeiro_dia_entra_e_um_segundo_antes_vai_para_o_anterior() {
		conversa("2026-10-09T00:00:00");
		conversa("2026-10-08T23:59:59");
		var inicio = inicio("7");
		assertThat(inicio.get("periodo").get("desde").asString()).isEqualTo("2026-10-09");
		assertThat(inicio.get("atendidas").asLong()).isEqualTo(1);
		assertThat(inicio.get("anterior").get("atendidas").asLong()).isEqualTo(1);
		assertThat(inicio.get("fora_do_horario").asLong()).as("sexta 00:00 é fechado").isEqualTo(1);
	}

	@Test
	void cap4_a_clinica_sem_conversa_devolve_zeros_e_mediana_nula_sem_erro() {
		var inicio = inicio("30");
		assertThat(inicio.get("atendidas").asLong()).isZero();
		assertThat(inicio.get("fora_do_horario").asLong()).isZero();
		assertThat(inicio.get("primeira_resposta_mediana_s").isNull()).isTrue();
		assertThat(inicio.get("esperando_agora").asLong()).isZero();
	}

	@Test
	void cap4_o_dia_local_acompanha_o_relogio_na_virada_da_meia_noite() {
		relogio.definir(LocalDateTime.of(2026, 10, 15, 23, 59, 59));
		tokenDeB = tokenDoUsuario(USUARIO_DE_B);
		assertThat(inicio("7").get("periodo").get("ate").asString()).isEqualTo("2026-10-15");
		relogio.definir(LocalDateTime.of(2026, 10, 16, 0, 0, 0));
		var depois = inicio("7");
		assertThat(depois.get("periodo").get("ate").asString()).isEqualTo("2026-10-16");
		assertThat(depois.get("periodo").get("desde").asString()).isEqualTo("2026-10-10");
	}

	@Test
	void cap4_a_demanda_de_a_nunca_entra_em_b_nem_a_de_b_em_a() {
		String tokenDeA = usuarioDoCliente(1, USUARIO_DE_A, "ana.a", funcoesDoCliente());
		numeroDoCliente(1, 101, "atend-a1", "conectado");
		for (int i = 0; i < 5; i++) {
			conversaComResposta(1, 111 + i, 101, "55429999800" + i + "@s.whatsapp.net", "2026-10-14T20:0" + i + ":00", 1);
		}
		// A: uma conversa esperando a equipe, uma sem resposta há mais de 15 minutos e a passagem para a equipe
		PostgresDeTeste.compartilhado().semearComoDono(1,
				"UPDATE atendimento_conversa SET estado = 'humano', aguardando_humano_desde = '2026-10-15T13:00:00' WHERE conversa_id = 111",
				"INSERT INTO atendimento_evento (conversa_id, tipo, de, para, origem, dados_json, criado_em) VALUES (111, 'estado_alterado', 'ia', 'humano', 'ia', '{}', '2026-10-15T13:00:00')",
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, criada_em) VALUES (190, 101, '5542999980090@s.whatsapp.net', 'Contato A', 'individual', '2026-10-15T13:50:00')",
				"INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (190, 'ia', now())",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (190, '5542999980090@s.whatsapp.net', 'user', 'oi', '2026-10-15T13:50:00')");
		conversa("2026-10-14T20:00:00");

		var deB = inicio("7");
		assertThat(deB.get("atendidas").asLong()).isEqualTo(1);
		assertThat(deB.get("fora_do_horario").asLong()).isEqualTo(1);
		assertThat(deB.get("esperando_agora").asLong()).isZero();
		assertThat(deB.get("sem_resposta_agora").asLong()).isZero();
		assertThat(deB.get("passadas_para_a_equipe").asLong()).isZero();

		var deA = corpo(obterFora("/api/cliente/inicio?dias=7", tokenDeA));
		assertThat(deA.get("atendidas").asLong()).isEqualTo(6);
		assertThat(deA.get("esperando_agora").asLong()).isEqualTo(1);
		assertThat(deA.get("sem_resposta_agora").asLong())
				.isEqualTo(corpo(obterFora("/api/atendimento/indicadores/sem-resposta", tokenDeA)).get("total").asLong()).isPositive();
		assertThat(deA.get("passadas_para_a_equipe").asLong()).isEqualTo(1);
	}

	@Test
	void d9_o_inicio_e_o_painel_nunca_falam_em_dolar_nem_em_custo() {
		conversa("2026-10-14T20:00:00");
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO uso (jid, modelo, tipo, custo_usd, criado_em) VALUES ('5542999990011@s.whatsapp.net', 'm', 'atendimento_resposta', 12.34, '2026-10-14T20:00:30')");
		for (String corpo : new String[]{inicio("7").toString(), inicio("30").toString(), texto(painelComo(tokenDeB))}) {
			assertThat(corpo.toLowerCase()).doesNotContain("usd").doesNotContain("custo").doesNotContain("dolar").doesNotContain("dólar").doesNotContain("$")
					.doesNotContain("12.34");
		}
	}

	@Test
	void cap4_sem_token_ou_token_de_versao_velha_ou_lixo_nao_alcancam_o_inicio() {
		assertThat(status(obterFora("/api/cliente/inicio", null))).isEqualTo(401);
		assertThat(status(obterFora("/api/cliente/inicio", "lixo.sem.assinatura"))).isEqualTo(401);
		assertThat(status(obterFora("/api/cliente/inicio", tokenDoUsuario(USUARIO_DE_B, 7)))).as("versão que o banco não tem").isEqualTo(401);
	}

	@Test
	void cap4_parametro_dias_malformado_dobrado_ou_enorme_da_422_e_nunca_500() {
		for (String dias : new String[]{"", "7.0", "07", "%2B7", "7%20", "9999999999999999999", "1e1", "sete", "%F0%9F%98%80"}) {
			int s = status(obterFora("/api/cliente/inicio?dias=" + dias, tokenDeB));
			assertThat(s).as("dias=" + dias).isIn(200, 422);
		}
		assertThat(status(obterFora("/api/cliente/inicio?dias=9999999999999999999", tokenDeB))).isEqualTo(422);
		assertThat(status(obterFora("/api/cliente/inicio?dias=sete", tokenDeB))).isEqualTo(422);
		assertThat(status(obterFora("/api/cliente/inicio?dias=7&dias=30", tokenDeB))).as("repetido não é 500").isIn(200, 422);
	}
}
