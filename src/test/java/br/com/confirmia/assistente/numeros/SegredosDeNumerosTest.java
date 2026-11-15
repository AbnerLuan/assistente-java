package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MvcResult;

/**
 * CA02.14 (D7): o token do webhook, a apikey, o WEBHOOK_SECRET e o corpo de erro da Evolution (mesmo um 500 que ecoa
 * QR, hash, apikey e a URL do webhook) não aparecem no log capturado, no banco nem nas respostas. Porta
 * test_ca03_6_qr_e_hash_nunca_em_log_nem_banco e o {@code _sem_segredo} de test_spec02_canal.py.
 */
@ExtendWith(OutputCaptureExtension.class)
class SegredosDeNumerosTest extends NumerosComEvolution {

	private static List<String> segredos() {
		var lista = new ArrayList<String>();
		lista.add(SEGREDO_DO_WEBHOOK);
		lista.add(EvolutionFalsa.CHAVE);
		lista.add(EvolutionFalsa.HASH);
		lista.add(EvolutionFalsa.qr(999999));
		lista.add("/webhook/evolution/");
		lista.addAll(TOKEN_DO_WEBHOOK.values());
		return lista;
	}

	private void naoHaSegredoEm(String onde, String texto) {
		for (String s : segredos()) {
			assertThat(texto).as(onde + " não pode ter " + s.substring(0, Math.min(8, s.length())) + "...")
				.doesNotContain(s);
		}
	}

	@Test
	void ca02_14_nenhum_segredo_em_log_banco_ou_resposta_com_a_evolution_funcionando_e_falhando(CapturedOutput saida) {
		var respostas = new ArrayList<MvcResult>();
		evo.instancia("b", "open", JID_DO_BOT);
		respostas.add(cadastrar("b", "B")); // 409 se já existe; aqui cria
		long id = linha("b") != null ? ((Number) linha("b").get("id")).longValue() : 0;
		respostas.add(sincronizar(id));
		respostas.add(consultarStatus(id));
		respostas.add(get("/api/numeros"));
		respostas.add(patch(id, corpoJson("apelido", "Outro")));

		// agora tudo falhando, com o corpo do erro ecoando QR, hash, apikey e a URL do webhook
		for (String rota : new String[] { "fetch", "state", "logout", "delete", "webhook" }) {
			evo.falhar(rota, "500");
		}
		respostas.add(sincronizar(id));
		respostas.add(consultarStatus(id));
		respostas.add(desconectar(id));
		respostas.add(delete(id));
		respostas.add(cadastrar("c", "C")); // webhook 500: 201 com false
		for (String rota : new String[] { "state", "logout", "delete", "webhook", "fetch" }) {
			evo.falhar(rota, "licenca");
		}
		respostas.add(sincronizar(id));
		respostas.add(consultarStatus(id));
		respostas.add(desconectar(id));
		respostas.add(delete(id));
		for (String rota : new String[] { "state", "logout", "delete", "webhook", "fetch" }) {
			evo.falhar(rota, "nao_json");
		}
		respostas.add(consultarStatus(id));
		respostas.add(cadastrar("d", "D"));

		for (var r : respostas) {
			naoHaSegredoEm("resposta " + status(r), texto(r));
		}
		naoHaSegredoEm("banco", despejoDoBanco());
		String log = saida.getAll();
		naoHaSegredoEm("log", log);
		assertThat(log).as("o corpo do erro da Evolution (500) não vai para o log").doesNotContain("interno")
			.doesNotContain("\"erro\"");
		assertThat(log.toLowerCase()).as("controle: a falha da Evolution foi logada, sem o corpo")
			.contains("evolution");
	}

	@Test
	void ca02_14_o_log_da_falha_nao_leva_o_caminho_com_o_token_nem_a_url_do_webhook(CapturedOutput saida) {
		long id = semearNumero("b");
		evo.falhar("webhook", "500");
		assertThat(status(sincronizar(id))).isEqualTo(502);
		assertThat(status(cadastrar("c", "C"))).isEqualTo(201);
		naoHaSegredoEm("log", saida.getAll());
		assertThat(saida.getAll()).doesNotContain(BOT_URL + "/webhook");
	}

	@Test
	void ca02_14_listar_e_atualizar_nunca_devolvem_token_nem_bot_lid() {
		semearNumero("b");
		jdbc.sql("UPDATE numero SET bot_lid = '55512345@lid'").update();
		var r = get("/api/numeros");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).size()).isEqualTo(2);
		assertThat(texto(r)).doesNotContain("55512345").doesNotContain("bot_lid");
	}
}
