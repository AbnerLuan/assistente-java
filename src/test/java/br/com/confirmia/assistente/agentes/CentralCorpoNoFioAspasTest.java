package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.central.CentralFalsa.Resp;
import br.com.confirmia.assistente.nucleo.TokenNoLog;

/**
 * CA11c.19 (D15): continuação do corpo do fio que começa com aspas (o corte do buffer do Apache HC cai antes de uma aspa do JSON)
 * também sai como [corpo]; a linha realmente vazia fica intacta.
 */
@Timeout(120)
class CentralCorpoNoFioAspasTest extends BaseDaCentral {

	private static final String MARCADOR = "MARCADOR-SINTETICO-DO-CORPO-7731";

	@Test
	void ca11c_19_continuacao_que_comeca_com_aspas_e_mascarada() {
		String entrada = "http-outgoing-0 << \"\",\"descricao\":\"" + MARCADOR + "\",\"valor\":10.5}\"";
		assertThat(TokenNoLog.mascarar(entrada)).isEqualTo("http-outgoing-0 << \"[corpo]\"");
		String ida = "http-outgoing-0 >> \"\",\"obs\":\"" + MARCADOR + "\"}\"";
		assertThat(TokenNoLog.mascarar(ida)).doesNotContain(MARCADOR);
	}

	@Test
	void ca11c_19_linha_realmente_vazia_fica_intacta() {
		assertThat(TokenNoLog.mascarar("http-outgoing-0 << \"\"")).isEqualTo("http-outgoing-0 << \"\"");
		assertThat(TokenNoLog.mascarar("http-outgoing-0 >> \"\"")).isEqualTo("http-outgoing-0 >> \"\"");
	}

	@Test
	void ca11c_19_ponta_a_ponta_resposta_maior_que_o_buffer_nao_deixa_o_corpo_nem_o_token_no_log() throws Exception {
		var itens = new ArrayList<Map<String, Object>>();
		for (int i = 0; i < 400; i++) {
			var item = new LinkedHashMap<String, Object>();
			item.put("id", i);
			item.put("obs", MARCADOR + "-obs-" + i);
			item.put("valor", "12.34");
			item.put("descricao", MARCADOR + "-desc-" + i + " " + "x".repeat(20));
			itens.add(item);
		}
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("texto", "Resumo grande ok");
		corpo.put("itens", itens);
		central.roteiro(Resp.json(200, corpo));

		assertThat(exec("central_resumo")).isEqualTo("Resumo grande ok");

		String fio = logCompleto.tudo();
		assertThat(fio).as("o DEBUG do fio foi capturado").contains("client5.http.wire");
		assertThat(fio).contains("<< \"[corpo]\"");
		assertThat(fio).doesNotContain(MARCADOR).doesNotContain(TOKEN);
		// o corpo tinha mais de 16 KB: o fio só o mostra em várias linhas, todas mascaradas
		long linhasDeCorpo = fio.lines().filter(l -> l.contains("<< \"[corpo]\"")).count();
		assertThat(linhasDeCorpo).as("a resposta de mais de 16 KB sai em varias linhas de corpo").isGreaterThan(1);
		// os cabeçalhos da resposta seguem legíveis
		assertThat(fio).contains("Content-Type");
	}
}
