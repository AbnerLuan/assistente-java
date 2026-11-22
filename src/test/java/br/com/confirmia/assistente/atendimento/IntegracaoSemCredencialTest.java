package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import tools.jackson.databind.JsonNode;

/**
 * QA da 13b: o síncrono SEM credencial (sem ATENDIMENTO_LLM_AUTH_VALOR e sem usuário na URL): nenhum cabeçalho de autenticação sai e a
 * situação diz {@code auth_definida=false}; as outras ações válidas do contrato passam pelo "Testar integração".
 */
@Timeout(120)
class IntegracaoSemCredencialTest extends BaseDaIntegracao {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		sincrono(registro, "ATENDIMENTO_LLM_AUTH_CABECALHO=X-Auth-Qa13b");
	}

	// port: test_spec17_integracao.py::test_ca17_3_sem_credencial_nao_manda_o_cabecalho
	@Test
	void ca13_29_sem_credencial_o_teste_nao_manda_o_cabecalho_e_a_situacao_diz_auth_definida_false() {
		var r = testar(tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("ok").asBoolean()).isTrue();
		var enviado = falsa.pedidos().getFirst();
		assertThat(enviado.cabecalhos()).doesNotContainKey("x-auth-qa13b").doesNotContainKey("authorization");
		JsonNode s = corpo(lerSituacao(tokenDoDono()));
		assertThat(s.get("auth_definida").asBoolean()).isFalse();
		assertThat(s.get("cabecalho_auth").asString()).isEqualTo("X-Auth-Qa13b");
	}

	// port: test_spec17_integracao.py::test_ca17_3_outras_acoes_validas
	@Test
	void ca13_29_nao_responder_e_transferir_validos_voltam_ok_com_o_motivo() {
		falsa.responderCom(p -> EmpresaFalsa.corpo(EmpresaFalsa.idDoPedido(p), "nao_responder", Map.of("motivo", "fora do horário")));
		var r = corpo(testar(tokenDoDono()));
		assertThat(r.get("ok").asBoolean()).isTrue();
		assertThat(r.get("erro").isNull()).isTrue();
		assertThat(r.get("acao").asString()).isEqualTo("nao_responder");
		assertThat(r.get("motivo").asString()).isEqualTo("fora do horário");
		assertThat(r.get("mensagens").isNull()).isTrue();
		controle.zerar();
		falsa.responderCom(p -> EmpresaFalsa.corpo(EmpresaFalsa.idDoPedido(p), "transferir",
				Map.of("motivo", "cliente pediu humano", "mensagem_cliente", "Já vou chamar alguém.")));
		var t = corpo(testar(tokenDoDono()));
		assertThat(t.get("ok").asBoolean()).isTrue();
		assertThat(t.get("acao").asString()).isEqualTo("transferir");
		assertThat(t.get("motivo").asString()).isEqualTo("cliente pediu humano");
	}

	// ataques: o contrato violado nunca derruba a rota (200 com ok=false, nunca 500)
	@Test
	void ca13_30_qa_respostas_fora_do_contrato_viram_ok_false_sem_500() {
		List<String> corpos = List.of("", "null", "[]", "5", "\"texto\"", "{}", "{\"pedido_id\":null}", "{\"pedido_id\":\"x\",\"acao\":\"voar\"}",
				"{\"pedido_id\":\"x\",\"acao\":\"responder\",\"mensagens\":[]}",
				"{\"pedido_id\":\"x\",\"acao\":\"responder\",\"mensagens\":[\"a\",\"b\",\"c\",\"d\"]}",
				"{\"pedido_id\":\"x\",\"acao\":\"responder\",\"mensagens\":[5]}", "{\"acao\":\"responder\",\"mensagens\":[\"ok\"]}",
				"\uFEFF{\"x\":1}", "{\"pedido_id\":\"\\ud83d\",\"acao\":\"responder\"}");
		for (String c : corpos) {
			controle.zerar();
			falsa.corpoBruto(c);
			var r = testar(tokenDoDono());
			assertThat(status(r)).as("corpo=" + c + " -> " + texto(r)).isEqualTo(200);
			assertThat(corpo(r).get("ok").asBoolean()).as(c).isFalse();
			assertThat(corpo(r).get("erro").asString()).as(c).isNotEmpty();
		}
	}

	// port: test_spec17_integracao.py::test_ca17_1_funcao_aparece_na_grade_de_usuarios_do_atendimento / test_catalogo_funcao_nova_so_no_atendimento_com_ver_e_editar
	@Test
	void ca13_25_a_funcao_aparece_na_grade_do_atendimento_com_ver_e_editar() {
		var eu = corpo(chamar(pedido("/api/eu", tokenDoDono())));
		JsonNode item = null;
		for (JsonNode f : eu.get("funcoes")) {
			if ("atendimento_integracao".equals(f.get("funcao").asString())) {
				item = f;
			}
		}
		assertThat(item).as("a função na grade").isNotNull();
		assertThat(item.get("rotulo").asString()).isEqualTo("Integração técnica");
		assertThat(item.get("niveis").get(0).asString()).isEqualTo("ver");
		assertThat(item.get("niveis").get(1).asString()).isEqualTo("editar");
		assertThat(item.get("niveis").size()).isEqualTo(2);
		assertThat(eu.get("permissoes").get("atendimento_integracao").asString()).isEqualTo("editar");
	}
}
