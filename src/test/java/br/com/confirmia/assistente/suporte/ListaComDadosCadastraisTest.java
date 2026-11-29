package br.com.confirmia.assistente.suporte;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * Spec D, D3, CAD3.3: a lista de clientes da equipe traz, numa leitura só, se a ficha cadastral vigente de cada um está completa e o que falta (sem um pedido por cliente). Quem nunca
 * teve versão falta tudo; completar a ficha tira o selo. Tudo sintético.
 */
class ListaComDadosCadastraisTest extends BaseDoSuporte {

	private static final String ROTA_DE_A = "/api/equipe/clientes/" + A + "/dados-cadastrais";

	private JsonNode doCliente(long id) {
		var resposta = obterFora(LISTA, tokenDoDonoDaEquipe());
		assertThat(status(resposta)).isEqualTo(200);
		for (JsonNode item : corpo(resposta)) {
			if (item.get("id").asLong() == id) {
				return item;
			}
		}
		throw new AssertionError("cliente " + id + " fora da lista");
	}

	private static List<String> faltando(JsonNode item) {
		return item.get("dados_faltando").valueStream().map(JsonNode::asString).toList();
	}

	@Test
	void cad3_3_sem_versao_falta_tudo_e_a_lista_diz_o_que_falta_de_quem_tem_ficha_parcial() {
		var semVersao = doCliente(B);
		assertThat(semVersao.get("dados_completos").asBoolean()).isFalse();
		assertThat(faltando(semVersao)).contains("tipo_pessoa", "documento", "cep", "email_fiscal");

		var salvo = pedirFora("PUT", ROTA_DE_A, tokenDoDonoDaEquipe(), "{\"tipo_pessoa\":\"fisica\",\"nome_do_negocio\":\"Negocio Sintetico A\"}");
		assertThat(status(salvo)).as(texto(salvo)).isEqualTo(200);
		var parcial = doCliente(A);
		assertThat(parcial.get("dados_completos").asBoolean()).isFalse();
		assertThat(faltando(parcial)).doesNotContain("tipo_pessoa", "nome_do_negocio").contains("documento", "cep");
		assertThat(faltando(doCliente(B))).as("o outro cliente não é afetado").contains("tipo_pessoa");
	}

	@Test
	void cad3_3_ficha_completa_nao_tem_o_que_faltar() {
		var completa = "{\"tipo_pessoa\":\"fisica\",\"nome_do_negocio\":\"Negocio Sintetico A\",\"nome_legal\":\"Fulana Sintetica\",\"documento\":\"52998224725\","
				+ "\"responsavel_nome\":\"Fulana\",\"responsavel_papel\":\"dono\",\"responsavel_telefone\":\"11912345678\",\"responsavel_email\":\"f@exemplo.test\","
				+ "\"cep\":\"01001000\",\"logradouro\":\"Praca Sintetica\",\"numero\":\"10\",\"bairro\":\"Centro\",\"cidade\":\"Cidade\",\"uf\":\"SP\","
				+ "\"email_fiscal\":\"fiscal@exemplo.test\"}";
		var salvo = pedirFora("PUT", ROTA_DE_A, tokenDoDonoDaEquipe(), completa);
		assertThat(status(salvo)).as(texto(salvo)).isEqualTo(200);
		var item = doCliente(A);
		assertThat(item.get("dados_completos").asBoolean()).isTrue();
		assertThat(faltando(item)).isEmpty();
	}
}
