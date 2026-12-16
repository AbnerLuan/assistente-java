package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Spec AS3, DAS3.5 e CAAS3.6: a descrição do 400 do Asaas vai ao log mascarada (sem e-mail, sem sequência de 3+ dígitos) e cortada em 200 caracteres por erro. */
class DescricaoDoErroDoAsaasTest {

	@Test
	void caas3_6_email_e_numeros_saem_mascarados() {
		var d = ClienteDoAsaas.descricoes(
				"{\"errors\":[{\"code\":\"invalid_object\",\"description\":\"O e-mail pessoa.teste@exemplo.com.br e o CPF 123.456.789-09 e o telefone 11987654321 são inválidos (12)\"}]}");
		assertThat(d).hasSize(1);
		assertThat(d.getFirst()).doesNotContain("pessoa.teste", "exemplo.com", "123", "456", "789", "987654321").contains("***@***").contains("(12)");
	}

	@Test
	void caas3_6_corta_em_200_caracteres_por_erro_e_mantem_todos_os_erros() {
		String longa = "x".repeat(500);
		var d = ClienteDoAsaas.descricoes("{\"errors\":[{\"code\":\"a\",\"description\":\"" + longa + "\"},{\"code\":\"b\",\"description\":\"O campo phone deve existir\"}]}");
		assertThat(d).hasSize(2);
		assertThat(d.getFirst()).hasSize(200);
		assertThat(d.get(1)).isEqualTo("O campo phone deve existir");
	}

	@Test
	void caas3_6_corpo_que_nao_e_json_ou_sem_descricao_nao_quebra() {
		assertThat(ClienteDoAsaas.descricoes("<html>")).isEmpty();
		assertThat(ClienteDoAsaas.descricoes("{\"errors\":[{\"code\":\"a\"}]}")).isEmpty();
	}

	@Test
	void caas3_6_a_falha_nao_leva_a_descricao_na_mensagem() {
		// a mensagem é montada só com o status (ver ClienteDoAsaas.chamar); a descrição só existe no log
		assertThat(new FalhaNoAsaas("O Asaas recusou o pedido (400)", 400, false).getMessage()).doesNotContain("description");
	}
}
