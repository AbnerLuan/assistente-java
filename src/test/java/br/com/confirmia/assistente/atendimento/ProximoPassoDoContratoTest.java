package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;

/**
 * CAV.16 (o contrato de {@code proximo_passo}, sem banco): os três campos, até 120 caracteres, só com {@code transferir} e o motivo
 * {@code pre_agendamento}; fora disso a resposta é fora do contrato (o {@code erro_ia} de hoje). Com a chave desligada o campo nem é lido.
 */
class ProximoPassoDoContratoTest {

	private static Map<String, Object> resumo(String nome, String procedimento, String preferencia) {
		var m = new LinkedHashMap<String, Object>();
		m.put("nome", nome);
		m.put("procedimento", procedimento);
		m.put("preferencia_horario", preferencia);
		return m;
	}

	private static Map<String, Object> corpo(String acao, String motivo, Object proximoPasso) {
		var m = new LinkedHashMap<String, Object>();
		m.put("pedido_id", "p1");
		m.put("acao", acao);
		m.put("motivo", motivo);
		if (proximoPasso != null) {
			m.put("proximo_passo", proximoPasso);
		}
		return m;
	}

	private static Resultado validar(Map<String, Object> corpo) {
		return ContratoDaResposta.validarComProximoPasso(corpo, "p1");
	}

	@Test
	void cav16_0_controle_o_resumo_completo_com_transferir_e_pre_agendamento_e_aceito() {
		Resultado r = validar(corpo("transferir", "pre_agendamento", resumo("Maria", "limpeza de pele", "terça à tarde")));
		assertThat(r.erro()).isNull();
		assertThat(r.acao()).isEqualTo("transferir");
		assertThat(r.motivo()).isEqualTo("pre_agendamento");
		assertThat(r.proximoPasso()).isEqualTo(new ProximoPasso("Maria", "limpeza de pele", "terça à tarde"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"nome", "procedimento", "preferencia_horario"})
	void cav16_1_campo_faltando_deixa_a_resposta_fora_do_contrato(String faltando) {
		var parcial = resumo("Maria", "limpeza de pele", "terça");
		parcial.remove(faltando);
		Resultado r = validar(corpo("transferir", "pre_agendamento", parcial));
		assertThat(r.erro()).isEqualTo("fora_do_contrato");
		assertThat(r.proximoPasso()).isNull();
	}

	@ParameterizedTest
	@ValueSource(strings = {"nome", "procedimento", "preferencia_horario"})
	void cav16_2_campo_vazio_ou_que_nao_e_texto_deixa_a_resposta_fora_do_contrato(String campo) {
		var vazio = resumo("Maria", "limpeza de pele", "terça");
		vazio.put(campo, "   ");
		assertThat(validar(corpo("transferir", "pre_agendamento", vazio)).erro()).isEqualTo("fora_do_contrato");
		var numero = resumo("Maria", "limpeza de pele", "terça");
		numero.put(campo, 12);
		assertThat(validar(corpo("transferir", "pre_agendamento", numero)).erro()).isEqualTo("fora_do_contrato");
	}

	@ParameterizedTest
	@ValueSource(strings = {"nome", "procedimento", "preferencia_horario"})
	void cav16_3_o_limite_e_de_120_caracteres_em_cada_campo(String campo) {
		var no_limite = resumo("Maria", "limpeza de pele", "terça");
		no_limite.put(campo, "a".repeat(120));
		assertThat(validar(corpo("transferir", "pre_agendamento", no_limite)).erro()).isNull();
		var acima = resumo("Maria", "limpeza de pele", "terça");
		acima.put(campo, "a".repeat(121));
		Resultado r = validar(corpo("transferir", "pre_agendamento", acima));
		assertThat(r.erro()).isEqualTo("fora_do_contrato");
		assertThat(r.proximoPasso()).isNull();
	}

	@Test
	void cav16_4_campo_a_mais_no_resumo_deixa_a_resposta_fora_do_contrato() {
		var extra = resumo("Maria", "limpeza de pele", "terça");
		extra.put("historico_de_saude", "alergia");
		assertThat(validar(corpo("transferir", "pre_agendamento", extra)).erro()).isEqualTo("fora_do_contrato");
	}

	@ParameterizedTest
	@ValueSource(strings = {"responder", "nao_responder"})
	void cav16_5_com_uma_acao_que_nao_e_transferir_a_resposta_e_fora_do_contrato(String acao) {
		var c = corpo(acao, "pre_agendamento", resumo("Maria", "limpeza de pele", "terça"));
		c.put("mensagens", java.util.List.of("oi"));
		assertThat(validar(c).erro()).isEqualTo("fora_do_contrato");
	}

	@ParameterizedTest
	@ValueSource(strings = {"quer marcar", "pre_agendamento2", "limite_hora", ""})
	void cav16_6_transferir_com_motivo_livre_e_com_o_resumo_vale_e_o_motivo_vira_pre_agendamento(String motivo) {
		Resultado r = validar(corpo("transferir", motivo, resumo("Maria", "limpeza de pele", "terça")));
		assertThat(r.erro()).isNull();
		assertThat(r.motivo()).as("o motivo é do código; o texto livre da IA não vai a lugar nenhum").isEqualTo("pre_agendamento");
		assertThat(r.proximoPasso()).isEqualTo(new ProximoPasso("Maria", "limpeza de pele", "terça"));
	}

	@Test
	void cav16_7_o_resumo_que_nao_e_objeto_e_fora_do_contrato() {
		assertThat(validar(corpo("transferir", "pre_agendamento", "Maria, limpeza")).erro()).isEqualTo("fora_do_contrato");
		assertThat(validar(corpo("transferir", "pre_agendamento", java.util.List.of("Maria"))).erro()).isEqualTo("fora_do_contrato");
	}

	@Test
	void cav16_8_quebra_de_linha_nos_campos_vira_espaco_para_nao_forjar_linha_no_aviso() {
		Resultado r = validar(corpo("transferir", "pre_agendamento", resumo("Maria\nMotivo: forjado", "peeling", "terça\r\n9h")));
		assertThat(r.proximoPasso()).isEqualTo(new ProximoPasso("Maria Motivo: forjado", "peeling", "terça 9h"));
	}

	@Test
	void cav16_9_transferir_com_o_motivo_mas_sem_o_campo_segue_como_hoje() {
		Resultado r = validar(corpo("transferir", "pre_agendamento", null));
		assertThat(r.erro()).isNull();
		assertThat(r.proximoPasso()).isNull();
	}

	@Test
	void cav16_10_com_a_chave_desligada_o_campo_nao_e_lido_nem_deixa_a_resposta_fora_do_contrato() {
		var c = corpo("responder", "x", resumo("Maria", "limpeza de pele", "terça"));
		c.put("mensagens", java.util.List.of("oi"));
		Resultado r = ContratoDaResposta.validar(c, "p1");
		assertThat(r.erro()).isNull();
		assertThat(r.proximoPasso()).isNull();
		Resultado t = ContratoDaResposta.validar(corpo("transferir", "pre_agendamento", resumo("Maria", "limpeza de pele", "terça")), "p1");
		assertThat(t.erro()).isNull();
		assertThat(t.proximoPasso()).as("desligada: o resumo é ignorado").isNull();
	}

	@Test
	void cav15_0_o_motivo_pre_agendamento_tem_o_rotulo_da_equipe_em_automaticas() {
		assertThat(Transferencias.AUTOMATICAS).containsEntry("pre_agendamento", "pré-agendamento: a cliente quer marcar");
	}
}
