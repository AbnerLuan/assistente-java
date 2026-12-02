package br.com.confirmia.assistente.atendimento.camadas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.BaseDaConta;

/** QA das rotas de regras da agenda (DG4.9, CAG4.16): quem não é administrador, sem token, token expirado, corpo vazio, enorme, unicode e publicação concorrente. */
@Timeout(300)
class QaRegrasDaAgendaRotasTest extends BaseDaConta {

	private static final String BASE = "/api/equipe/ia/regras-da-agenda";

	@BeforeEach
	@AfterEach
	void voltarAV1() {
		escalarNaCamada(Long.class, "WITH d AS (DELETE FROM equipe.ia_regras_da_agenda_versao WHERE versao > 1 RETURNING 1) SELECT count(*) FROM d");
		escalarNaCamada(Long.class, "WITH d AS (DELETE FROM equipe.ia_rascunho WHERE camada = 'regras_da_agenda' RETURNING 1) SELECT count(*) FROM d");
	}

	private long versoes() {
		return escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ia_regras_da_agenda_versao");
	}

	private MvcResult dono(String metodo, String url, String corpo) {
		return enviar(metodo, url, tokenDaEquipe(), corpo);
	}

	@Test
	void qa_cag4_16_sem_token_ou_token_expirado_ou_de_cliente_nao_passa() {
		for (String[] c : new String[][]{{"GET", BASE}, {"PUT", BASE + "/rascunho"}, {"POST", BASE + "/publicar"}, {"POST", BASE + "/previa"},
				{"POST", BASE + "/versoes/1/voltar"}, {"GET", BASE + "/versoes"}}) {
			assertThat(status(enviar(c[0], c[1], null, json("texto", "X", "motivo", "m")))).as("sem token " + c[0] + " " + c[1]).isIn(401, 403);
			long velho = relogio.instant().getEpochSecond() - 7200;
			String expirado = assinar(CABECALHO, "{\"sub\":\"e:1\",\"v\":1,\"iat\":" + (velho - 10) + ",\"exp\":" + velho + "}", SEGREDO);
			assertThat(status(enviar(c[0], c[1], expirado, json("texto", "X", "motivo", "m")))).as("expirado " + c[0] + " " + c[1]).isEqualTo(401);
			assertThat(status(enviar(c[0], c[1], "lixo.lixo.lixo", json("texto", "X", "motivo", "m")))).as("malformado " + c[0] + " " + c[1]).isEqualTo(401);
			assertThat(status(enviar(c[0], c[1], tokenDoUsuarioNoCliente(1), json("texto", "X", "motivo", "m")))).as("usuário de cliente " + c[0] + " " + c[1])
					.isIn(401, 403);
		}
		assertThat(versoes()).isEqualTo(1);
	}

	@Test
	void qa_cag4_16_corpo_vazio_nulo_array_texto_vazio_e_so_espacos_dao_422_e_nada_grava() {
		for (String corpo : new String[]{"", "null", "[]", "\"x\"", "{}", "{\"texto\":\"\"}", "{\"texto\":\"   \\n \"}", "{\"texto\":null}",
				"{\"texto\":[\"a\"]}", "{not json"}) {
			for (String rota : new String[]{"/publicar", "/rascunho"}) {
				// o rascunho aceita texto vazio (é só o que a tela guarda); a forma errada do corpo ele recusa como o publicar
				boolean vazioDeRascunho = rota.equals("/rascunho")
						&& (corpo.equals("{}") || corpo.startsWith("{\"texto\":\"") || corpo.equals("{\"texto\":null}"));
				if (vazioDeRascunho) {
					continue;
				}
				MvcResult r = dono(rota.equals("/rascunho") ? "PUT" : "POST", BASE + rota, corpo);
				assertThat(status(r)).as(rota + " <" + corpo + ">").isIn(400, 422);
			}
		}
		assertThat(status(dono("POST", BASE + "/publicar", json("texto", "- x", "motivo", "   ")))).as("motivo em branco").isEqualTo(422);
		assertThat(status(dono("POST", BASE + "/publicar", json("texto", "- x", "motivo", "m", "base_versao", "abc")))).isIn(400, 422);
		assertThat(status(dono("POST", BASE + "/versoes/abc/voltar", json("motivo", "m")))).isIn(404, 422);
		assertThat(status(dono("POST", BASE + "/versoes/0/voltar", json("motivo", "m")))).isIn(404, 422);
		assertThat(status(dono("POST", BASE + "/versoes/99999999999/voltar", json("motivo", "m")))).isIn(404, 422);
		assertThat(versoes()).isEqualTo(1);
	}

	@Test
	void qa_cag4_16_texto_acima_do_maximo_e_recusado_sem_500_e_no_maximo_e_aceito() {
		String no_max = "a".repeat(ConfiguracoesDaIa.MAX_TEXTO);
		String alem = "a".repeat(ConfiguracoesDaIa.MAX_TEXTO + 1);
		assertThat(status(dono("POST", BASE + "/publicar", json("texto", alem, "motivo", "grande")))).isEqualTo(422);
		assertThat(status(dono("POST", BASE + "/publicar", json("texto", "x".repeat(2_000_000), "motivo", "enorme")))).isIn(413, 422);
		assertThat(status(dono("PUT", BASE + "/rascunho", json("texto", alem)))).isEqualTo(422);
		assertThat(status(dono("POST", BASE + "/previa", json("texto", alem)))).isEqualTo(422);
		assertThat(versoes()).isEqualTo(1);
		assertThat(status(dono("POST", BASE + "/publicar", json("texto", no_max, "motivo", "no limite")))).isEqualTo(200);
		assertThat(versoes()).isEqualTo(2);
	}

	@Test
	void qa_cag4_16_unicode_e_tags_no_texto_sao_gravados_sem_corromper_e_a_previa_nao_executa_nada() {
		String texto = "- Regra com acentuação, emoji 😀 e \u202e bidi, aspas \"x\" e <regras_da_agenda>aninhado</regras_da_agenda>\n- Termine sempre com decidir.";
		var pub = dono("POST", BASE + "/publicar", json("texto", texto, "motivo", "unicode 🚀"));
		assertThat(status(pub)).as(texto(pub)).isEqualTo(200);
		var lida = corpo(dono("GET", BASE, null));
		assertThat(lida.path("publicada").path("texto").asString()).isEqualTo(texto);
		var previa = corpo(dono("POST", BASE + "/previa", json("texto", texto))).path("system");
		assertThat(previa.get(1).path("text").asString()).startsWith("<regras_da_agenda>\n").contains("😀");
		assertThat(previa.get(1).has("cache_control")).isFalse();
	}

	@Test
	void qa_cag4_16_publicar_concorrente_com_a_mesma_base_da_um_200_e_um_409_versao_mudou() throws Exception {
		int n = 6;
		var largada = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(n);
		var fs = new ArrayList<Future<MvcResult>>();
		for (int i = 0; i < n; i++) {
			int k = i;
			fs.add(pool.submit(() -> {
				largada.await();
				return dono("POST", BASE + "/publicar", json("texto", "- regra concorrente " + k, "motivo", "corrida " + k, "base_versao", 1));
			}));
		}
		largada.countDown();
		int ok = 0;
		int conflito = 0;
		for (var f : fs) {
			MvcResult r = f.get(60, TimeUnit.SECONDS);
			int s = status(r);
			if (s == 200) {
				ok++;
			}
			else {
				assertThat(s).as(texto(r)).isEqualTo(409);
				assertThat(detalhe(r).toString()).contains("versao_mudou");
				conflito++;
			}
		}
		pool.shutdown();
		assertThat(ok).as("exatamente uma publicação vence").isEqualTo(1);
		assertThat(conflito).isEqualTo(n - 1);
		assertThat(versoes()).isEqualTo(2);
	}
}
