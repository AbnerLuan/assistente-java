package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import tools.jackson.databind.JsonNode;

/**
 * QA da fatia VP com a chave desligada: com a IA mandando tudo o que a VP aceita, nada muda: nem linha, nem aviso com resumo velho, nem o corpo ao
 * provedor (byte a byte o do golden).
 */
@Timeout(300)
class ProximoPassoAtaquesDesligadoTest extends BaseDaNuvem {

	@Test
	void chave_desligada_resumo_velho_no_banco_nao_vaza_para_o_aviso_de_uma_transferencia_pre_agendamento() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		jdbc.sql("INSERT INTO proximo_passo (conversa_id, numero_id, wa_msg_id, nome, procedimento, preferencia_horario, situacao, criado_em, atualizado_em) "
				+ "VALUES (?, ?, 'velho', 'Maria', 'RESUMO-VELHO', 'terça', 'pre_agendado', now(), now())").params(c, numA).update();
		config(numA, "modo", "ia_primeiro", "grupo_interno_jid", GRUPO_INTERNO);
		var decisao = new LinkedHashMap<String, Object>();
		decisao.put("acao", "transferir");
		decisao.put("motivo", "pre_agendamento");
		PonteDasFalsas.nuvemRoteiro(Nuvem.decidir(decisao));
		cicloCom("oi, quero marcar");
		var aviso = envios().stream().filter(e -> e.number().equals(GRUPO_INTERNO)).map(Enviado::text).findFirst().orElseThrow();
		assertThat(aviso).as("desligada: o aviso é o de sempre").doesNotContain("RESUMO-VELHO").doesNotContain("Quer marcar");
	}

	@Test
	void chave_desligada_o_corpo_ao_provedor_e_identico_ao_golden_mesmo_com_a_conversa_cheia_de_resumos() {
		JsonNode caso = Oraculo12b.linhas("parametros").stream().filter(x -> x.get("nome").asString().equals("integracao_base")).findFirst().orElseThrow();
		config(numA, "modo", "sombra", "ia_instrucoes", caso.get("config").get("ia_instrucoes").asString(), "ia_base",
				caso.get("config").get("ia_base").asString());
		PonteDasFalsas.nuvemRoteiro(Nuvem.naoResponder("x"));
		cicloCom("oi, quero ver meu pedido");
		JsonNode corpo = PonteDasFalsas.nuvemPedidos().getFirst().json();
		assertThat(Oraculo12b.JSON.writeValueAsString(corpo)).isEqualTo(Oraculo12b.JSON.writeValueAsString(caso.get("parametros")));
	}
}
