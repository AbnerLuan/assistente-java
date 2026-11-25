package br.com.confirmia.assistente.f1c;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.conversas.BaseDeConversas;

/**
 * QA da F1c: o PostgreSQL não grava NUL em texto, então a borda responde 422 com {"detail": ...} (TextoGravavel). Cobre toda rota onde
 * o TextoGravavel atua (agentes POST/PUT, serviços POST/PUT, perfil PUT) com NUL no começo, no meio e no fim, e o U+0001 que segue 201.
 * As sondas "sonda_" cobrem rotas de texto que NÃO chamam o TextoGravavel (fatos, resumo, apelido): se derem 500, é lacuna da produção.
 */
class NulNasRotasQaTest extends BaseDeConversas {

	private static final String NUL = "\\u0000";

	private static String comNul(String posicao) {
		return switch (posicao) {
			case "inicio" -> NUL + "abc";
			case "meio" -> "ab" + NUL + "cd";
			default -> "abc" + NUL;
		};
	}

	static final String DETAIL_NUL = "texto com caractere inválido (NUL)";

	/** 422 com o detail EXATO do NUL (e não o "JSON decode error" do corpo cru, nem um 500 do driver). */
	private void detailPresente(MvcResult r) {
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		assertThat(corpo(r).path("detail").asString()).as(texto(r)).isEqualTo(DETAIL_NUL);
		assertThat(texto(r)).doesNotContain("PSQL").doesNotContain("org.postgresql");
	}

	// --- agentes ---

	@ParameterizedTest
	@ValueSource(strings = {"inicio", "meio", "fim"})
	void rn_f1c_nul_em_agente_post_nome_prompt_modelo_da_422(String pos) {
		String v = comNul(pos);
		detailPresente(json("POST", "/api/agentes", tokenDoDono(), "{\"nome\": \"" + v + "\", \"system_prompt\": \"p\"}"));
		detailPresente(json("POST", "/api/agentes", tokenDoDono(), "{\"nome\": \"ok\", \"system_prompt\": \"" + v + "\"}"));
		detailPresente(json("POST", "/api/agentes", tokenDoDono(), "{\"nome\": \"ok\", \"system_prompt\": \"p\", \"modelo\": \"" + v + "\"}"));
		assertThat(contarAgentes()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"inicio", "meio", "fim"})
	void rn_f1c_nul_em_agente_put_da_422_e_nao_altera(String pos) {
		long id = agente("Original");
		String v = comNul(pos);
		detailPresente(json("PUT", "/api/agentes/" + id, tokenDoDono(), "{\"nome\": \"" + v + "\", \"system_prompt\": \"p\"}"));
		detailPresente(json("PUT", "/api/agentes/" + id, tokenDoDono(), "{\"nome\": \"Novo\", \"system_prompt\": \"" + v + "\"}"));
		detailPresente(json("PUT", "/api/agentes/" + id, tokenDoDono(), "{\"nome\": \"Novo\", \"system_prompt\": \"p\", \"modelo\": \"" + v + "\"}"));
		assertThat(linhaDoAgente(id).get("nome")).isEqualTo("Original");
	}

	@Test
	void rn_f1c_u0001_em_agente_continua_201() {
		var r = json("POST", "/api/agentes", tokenDoDono(), "{\"nome\": \"a\\u0001b\", \"system_prompt\": \"p\\u0001\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("nome").asString()).isEqualTo("a" + (char) 1 + "b");
	}

	@Test
	void rn_f1c_nul_em_ferramentas_de_agente_nao_da_500() {
		var r = json("POST", "/api/agentes", tokenDoDono(), "{\"nome\": \"x\", \"system_prompt\": \"p\", \"ferramentas\": [\"" + NUL + "\"]}");
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		assertThat(texto(r)).doesNotContain("PSQL");
	}

	// --- serviços ---

	@ParameterizedTest
	@ValueSource(strings = {"inicio", "meio", "fim"})
	void rn_f1c_nul_em_servico_post_da_422(String pos) {
		String v = comNul(pos);
		detailPresente(json("POST", "/api/servicos", tokenDoDono(), "{\"nome\": \"" + v + "\", \"webhook_url\": \"https://servico.example.com/h\"}"));
		detailPresente(json("POST", "/api/servicos", tokenDoDono(), "{\"nome\": \"ok\", \"webhook_url\": \"https://servico.example.com/" + v + "\"}"));
		assertThat(contarServicos()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"inicio", "meio", "fim"})
	void rn_f1c_nul_em_servico_put_da_422_e_nao_altera(String pos) {
		long id = servico("Original");
		String v = comNul(pos);
		detailPresente(json("PUT", "/api/servicos/" + id, tokenDoDono(), "{\"nome\": \"" + v + "\", \"webhook_url\": \"https://servico.example.com/h\"}"));
		detailPresente(json("PUT", "/api/servicos/" + id, tokenDoDono(), "{\"nome\": \"ok\", \"webhook_url\": \"https://servico.example.com/" + v + "\"}"));
		assertThat(linhaDoServico(id).get("nome")).isEqualTo("Original");
	}

	@Test
	void rn_f1c_u0001_em_servico_continua_201() {
		var r = json("POST", "/api/servicos", tokenDoDono(), "{\"nome\": \"a\\u0001b\", \"webhook_url\": \"https://servico.example.com/h\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
	}

	@Test
	void sonda_nul_em_header_de_servico_nao_da_500() {
		var r = json("POST", "/api/servicos", tokenDoDono(),
				"{\"nome\": \"h\", \"webhook_url\": \"https://servico.example.com/h\", \"headers\": {\"X-A\": \"a" + NUL + "b\"}}");
		assertThat(status(r)).as(texto(r)).isLessThan(500);
	}

	// --- conversas ---

	@ParameterizedTest
	@ValueSource(strings = {"inicio", "meio", "fim"})
	void rn_f1c_nul_em_perfil_da_422_e_nao_grava(String pos) {
		long c = novaConversa(JID_A);
		detailPresente(json("PUT", url(c, "/perfil"), tokenDoDono(), "{\"conteudo_md\": \"" + comNul(pos) + "\"}"));
		assertThat(contar("SELECT count(*) FROM perfil")).isZero();
	}

	@Test
	void rn_f1c_u0001_em_perfil_continua_200() {
		long c = novaConversa(JID_A);
		var r = json("PUT", url(c, "/perfil"), tokenDoDono(), "{\"conteudo_md\": \"a\\u0001b\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
	}

	@ParameterizedTest
	@ValueSource(strings = {"inicio", "meio", "fim"})
	void sonda_nul_em_fato_nao_da_500(String pos) {
		long c = novaConversa(JID_A);
		var r = json("POST", url(c, "/fatos"), tokenDoDono(), "{\"texto\": \"" + comNul(pos) + "\"}");
		detailPresente(r);
	}

	@ParameterizedTest
	@ValueSource(strings = {"inicio", "meio", "fim"})
	void sonda_nul_em_resumo_nao_da_500(String pos) {
		long c = novaConversa(JID_A);
		var r = json("PUT", url(c, "/resumo"), tokenDoDono(), "{\"resumo\": \"" + comNul(pos) + "\"}");
		detailPresente(r);
	}

	@Test
	void rn_f1c_nul_em_apelido_de_conversa_put_da_422() {
		long c = novaConversa(JID_A);
		detailPresente(json("PUT", url(c), tokenDoDono(), "{\"apelido\": \"a" + NUL + "b\"}"));
	}

	@Test
	void rn_f1c_nul_em_apelido_de_conversa_post_da_422() {
		detailPresente(json("POST", "/api/conversas", tokenDoDono(), "{\"jid\": \"5511900000055@s.whatsapp.net\", \"apelido\": \"a" + NUL
				+ "b\", \"destino_tipo\": \"AGENTE\", \"destino_id\": " + agente("DestinoNul") + "}"));
		assertThat(contarConversas()).isZero();
	}

	@Test
	void rn_f1c_nul_em_header_de_servico_nao_da_500_no_valor_e_na_chave() {
		for (String h : new String[]{"{\"X-A\": \"a" + NUL + "b\"}", "{\"X" + NUL + "A\": \"v\"}"}) {
			var r = json("POST", "/api/servicos", tokenDoDono(),
					"{\"nome\": \"h\", \"webhook_url\": \"https://servico.example.com/h\", \"headers\": " + h + "}");
			assertThat(status(r)).as(texto(r)).isLessThan(500);
		}
	}

	@Test
	void rn_f1c_nul_em_numero_apelido_da_422_no_post_e_no_patch() {
		long id = numero("zz", "Z", 0, 1, "conectado");
		detailPresente(json("PATCH", "/api/numeros/" + id, tokenDoDono(), "{\"apelido\": \"a" + NUL + "b\"}"));
		detailPresente(json("POST", "/api/numeros", tokenDoDono(), "{\"instancia\": \"novo1\", \"apelido\": \"a" + NUL + "b\"}"));
		detailPresente(json("POST", "/api/numeros/conectar-novo", tokenDoDono(), "{\"instancia\": \"novo2\", \"apelido\": \"a" + NUL + "b\"}"));
	}

	@Test
	void rn_f1c_nul_em_usuario_nome_da_422_no_post_e_no_put() {
		detailPresente(json("POST", "/api/usuarios", tokenDoDono(), "{\"login\": \"fulano\", \"nome\": \"a" + NUL + "b\", \"permissoes\": {}}"));
		long id = criarUsuario("ciclano", java.util.Map.of("agentes", "ver"), 1, 1, 0);
		detailPresente(json("PUT", "/api/usuarios/" + id, tokenDoDono(), "{\"nome\": \"a" + NUL + "b\"}"));
	}

	@Test
	void rn_f1c_nul_no_login_e_na_senha_nao_da_500() {
		for (String corpo : new String[]{"{\"usuario\": \"a" + NUL + "b\", \"senha\": \"x\"}", "{\"usuario\": \"ciclano\", \"senha\": \"a" + NUL + "b\"}"}) {
			var r = json("POST", "/api/auth/login", null, corpo);
			assertThat(status(r)).as(texto(r)).isLessThan(500);
		}
	}

	@Test
	void rn_f1c_nul_na_busca_de_logs_nao_da_500() {
		var r = pegar(tokenDoDono(), "busca", "a" + (char) 0 + "b");
		assertThat(status(r)).as(texto(r)).isLessThan(500);
	}
}
