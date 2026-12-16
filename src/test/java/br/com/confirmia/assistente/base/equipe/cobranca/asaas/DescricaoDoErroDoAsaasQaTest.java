package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** QA da spec AS3 (DAS3.5, CAAS3.6): ataques ao mascaramento da descrição do 400. */
class DescricaoDoErroDoAsaasQaTest {

	private static String corpoCom(String descricao) {
		return "{\"errors\":[{\"code\":\"invalid_object\",\"description\":" + new tools.jackson.databind.json.JsonMapper().writeValueAsString(descricao)
				+ "}]}";
	}

	@Test
	void caas3_6_qa_descricao_ausente_vazia_nula_ou_nao_string_nao_quebra_e_nao_entra_na_lista() {
		assertThat(ClienteDoAsaas.descricoes("{\"errors\":[{\"code\":\"a\",\"description\":null}]}", null)).isEmpty();
		assertThat(ClienteDoAsaas.descricoes("{\"errors\":[{\"code\":\"a\",\"description\":123}]}", null)).isEmpty();
		assertThat(ClienteDoAsaas.descricoes("{\"errors\":[{\"code\":\"a\",\"description\":{\"x\":1}}]}", null)).isEmpty();
		assertThat(ClienteDoAsaas.descricoes("{\"errors\":[{\"code\":\"a\",\"description\":[\"a@b.com\"]}]}", null)).isEmpty();
		assertThat(ClienteDoAsaas.descricoes("{\"errors\":[{\"code\":\"a\",\"description\":\"\"}]}", null)).containsExactly("");
	}

	@Test
	void caas3_6_qa_errors_que_nao_e_array_ou_corpo_estranho_nao_quebra() {
		for (String t : new String[]{"{\"errors\":\"a@b.com\"}", "{\"errors\":{\"description\":\"x\"}}", "{\"errors\":null}", "{\"errors\":[]}", "[]", "null",
				"\"texto\"", "123", "", "   ",
				"{\"errors\":[1,\"x\",null,[]]}"}) {
			assertThat(ClienteDoAsaas.descricoes(t, null)).as(t).isEmpty();
		}
	}

	@Test
	void caas3_6_qa_nome_acentuado_ecoado_em_outra_caixa_e_com_maiuscula_diferente_some() {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("name", "José Çãõ Ñandú");
		var d = ClienteDoAsaas.descricoes(corpoCom("Nome JOSÉ ÇÃÕ ÑANDÚ inválido; josé çãõ ñandú de novo"), corpo);
		assertThat(d).hasSize(1);
		assertThat(d.getFirst()).doesNotContainIgnoringCase("josé").doesNotContainIgnoringCase("ñandú").contains("inválido");
	}

	@Test
	void caas3_6_qa_valor_do_corpo_com_espacos_nas_pontas_e_com_metacaracteres_de_regex_some_sem_quebrar() {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("addressComplement", "  Bloco (B) [2] $1.* + ?  ");
		corpo.put("name", "a.b");
		var d = ClienteDoAsaas.descricoes(corpoCom("Complemento Bloco (B) [2] $1.* + ? inválido; a.b e axb"), corpo);
		assertThat(d).hasSize(1);
		assertThat(d.getFirst()).doesNotContain("Bloco").contains("inválido").contains("axb");
	}

	@Test
	void caas3_6_qa_valores_curtos_de_ate_2_caracteres_nao_viram_mascara_no_texto_inteiro() {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("name", "ab");
		corpo.put("addressNumber", "12");
		var d = ClienteDoAsaas.descricoes(corpoCom("O campo name abrange 12 itens, abaixo"), corpo);
		assertThat(d.getFirst()).isEqualTo("O campo name abrange 12 itens, abaixo");
	}

	@Test
	void caas3_6_qa_valores_em_listas_e_mapas_aninhados_e_nao_string_no_corpo_nao_quebram() {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("items", List.of(Map.of("name", "Plano Essencial", "quantity", 1, "value", 297.0)));
		corpo.put("callback", Map.of("successUrl", "https://app.exemplo.com/plano"));
		corpo.put("nulo", null);
		corpo.put("flag", true);
		var d = ClienteDoAsaas.descricoes(corpoCom("Item PLANO ESSENCIAL; url https://app.exemplo.com/plano"), corpo);
		assertThat(d).hasSize(1);
		assertThat(d.getFirst()).doesNotContainIgnoringCase("essencial").doesNotContain("app.exemplo.com");
	}

	@Test
	void caas3_6_qa_email_unicode_e_digitos_em_varios_formatos_somem() {
		var d = ClienteDoAsaas.descricoes(corpoCom("E-mail josé.ñ+tag@exemplo.com.br, doc 11.222.333/0001-81, tel (11) 98765-4321, cep 01310-100, ok 12"),
				null);
		assertThat(d.getFirst()).doesNotContain("josé", "exemplo", "11.222", "222", "333", "0001", "98765", "4321", "01310", "100").contains("ok 12")
				.contains("***@***");
	}

	@Test
	void caas3_6_qa_corte_de_200_nao_deixa_o_dado_inteiro_nem_parte_de_par_substituto_quebrada() {
		// 199 caracteres e um emoji (par substituto) cruzando o corte de 200
		String descricao = "x".repeat(199) + "😀" + "y".repeat(50);
		var d = ClienteDoAsaas.descricoes(corpoCom(descricao), null);
		assertThat(d.getFirst().length()).isLessThanOrEqualTo(200);
		assertThat(Character.isHighSurrogate(d.getFirst().charAt(d.getFirst().length() - 1))).as("o corte não deixa meio caractere").isFalse();
	}

	@Test
	void caas3_6_qa_dado_que_so_aparece_depois_da_mascara_do_corte_nao_escapa_email_na_borda_dos_200() {
		// o corte vem depois da máscara: um e-mail que cruza o limite já virou ***@*** antes
		String descricao = "x".repeat(190) + " fulano@exemplo.com.br";
		var d = ClienteDoAsaas.descricoes(corpoCom(descricao), null);
		assertThat(d.getFirst()).doesNotContain("fulano").doesNotContain("exemplo");
	}

	@Test
	void caas3_6_qa_muitos_erros_todos_mascarados_e_cada_um_cortado() {
		var json = new StringBuilder("{\"errors\":[");
		for (int i = 0; i < 50; i++) {
			json.append(i == 0 ? "" : ",").append("{\"code\":\"c").append(i).append("\",\"description\":\"fulano").append(i).append("@exemplo.com ")
					.append("z".repeat(300)).append("\"}");
		}
		var d = ClienteDoAsaas.descricoes(json.append("]}").toString(), null);
		assertThat(d).hasSize(50).allSatisfy(s -> assertThat(s.length()).isLessThanOrEqualTo(200)).allSatisfy(s -> assertThat(s).doesNotContain("fulano"));
	}
}
