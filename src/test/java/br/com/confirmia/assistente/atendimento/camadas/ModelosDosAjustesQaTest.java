package br.com.confirmia.assistente.atendimento.camadas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.BaseDaConta;
import tools.jackson.databind.JsonNode;

/** QA do lote 4 (CAX16.10): a lista de modelos dos Ajustes padrão nas bordas (sem duplicata, valor em vigor desconhecido, modelo inválido, sem token). */
@org.springframework.test.context.TestPropertySource(properties = "assistente.modelo-de-nicho.ativo=true")
@Timeout(300)
class ModelosDosAjustesQaTest extends BaseDaConta {

	private static final String AJUSTES = "/api/equipe/ia/ajustes-padrao";

	@org.springframework.beans.factory.annotation.Autowired
	private br.com.confirmia.assistente.base.equipe.ia.PublicacaoDasCamadas publicacao;

	private List<String> ids() {
		var r = obter(AJUSTES, tokenDaEquipe());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var ids = new ArrayList<String>();
		corpo(r).path("modelos").forEach(m -> ids.add(m.path("id").asString()));
		return ids;
	}

	private MvcResult publicar(Map<String, Object> ajustes) {
		return enviar("PUT", AJUSTES, tokenDaEquipe(), json("ajustes", ajustes, "motivo", "teste de QA"));
	}

	private void semear(String ajustesJson) {
		publicacao.publicarSegmento("ajustes_padrao",
				new br.com.confirmia.assistente.base.equipe.ia.PublicacaoDasCamadas.ModeloParaPublicar("Ajustes padrão", "r", "",
						"[]", "[]", "", ajustesJson),
				"semente", 1L, null);
	}

	@Test
	void cax16_10_qa_publicar_um_dos_tres_nao_duplica_nem_acrescenta() {
		assertThat(status(publicar(Map.of("ia_modelo", "claude-haiku-4-5")))).isEqualTo(200);
		assertThat(ids()).containsExactlyInAnyOrder("claude-sonnet-5", "claude-opus-5", "claude-haiku-4-5");
	}

	@Test
	void cax16_10_qa_em_vigor_que_nao_existe_mais_na_API_ainda_aparece_com_o_proprio_id_como_nome() {
		semear("{\"ia_modelo\":\"claude-descontinuado-9\"}");
		var r = obter(AJUSTES, tokenDaEquipe());
		JsonNode modelos = corpo(r).path("modelos");
		var emVigor = new ArrayList<JsonNode>();
		modelos.forEach(m -> {
			if (m.path("id").asString().equals("claude-descontinuado-9")) {
				emVigor.add(m);
			}
		});
		assertThat(emVigor).hasSize(1);
		assertThat(emVigor.get(0).path("nome").asString()).isNotBlank();
		assertThat(modelos.size()).isEqualTo(4);
	}

	@Test
	void cax16_10_qa_em_vigor_vazio_ou_de_tipo_errado_nao_acrescenta_item_nem_quebra_a_rota() {
		for (String j : new String[]{"{\"ia_modelo\":\"\"}", "{\"ia_modelo\":\"   \"}", "{\"ia_modelo\":null}", "{\"ia_modelo\":42}", "{}"}) {
			semear(j);
			assertThat(ids()).as(j).containsExactlyInAnyOrder("claude-sonnet-5", "claude-opus-5", "claude-haiku-4-5");
		}
	}

	@Test
	void cax16_10_qa_modelo_invalido_na_publicacao_da_422_e_a_lista_nao_muda() {
		for (Object ruim : new Object[]{"gpt-4", "", "claude-sonnet-5; DROP TABLE x", 5, List.of("claude-sonnet-5"), "‮claude-sonnet-5"}) {
			assertThat(status(publicar(Map.of("ia_modelo", ruim)))).as(String.valueOf(ruim)).isEqualTo(422);
		}
		assertThat(ids()).containsExactlyInAnyOrder("claude-sonnet-5", "claude-opus-5", "claude-haiku-4-5");
	}

	@Test
	void cax16_10_qa_sem_token_a_lista_e_recusada() {
		assertThat(status(obter(AJUSTES, null))).isIn(401, 403);
	}
}
